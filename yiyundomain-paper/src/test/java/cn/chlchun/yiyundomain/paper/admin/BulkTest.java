/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.admin;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Domain;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class BulkTest {

    private static List<Domain> tops(int count) {
        List<Domain> all = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            all.add(top("d" + i, ALICE, column(i * 10, 0, i * 10 + 5, 5)));
        }
        return all;
    }

    @Test
    void keepsTheWindowFullAndWaitsForParentsBeforeChildren() {
        List<Domain> domains = tops(3);
        domains.add(child("inner", domains.getFirst(), column(1, 1, 2, 2)));
        Map<String, CompletableFuture<Result<Domain, List<Failure>>>> started = new LinkedHashMap<>();
        var summary = Bulk.run(domains, 2, domain -> {
            CompletableFuture<Result<Domain, List<Failure>>> future = new CompletableFuture<>();
            started.put(domain.name(), future);
            return future;
        });
        assertEquals(List.of("d0", "d1"), List.copyOf(started.keySet()));
        started.get("d1").complete(Result.ok(domains.get(1)));
        assertEquals(List.of("d0", "d1", "d2"), List.copyOf(started.keySet()));
        started.get("d2").complete(Result.err(List.of(new Failure.ServerBusy())));
        assertEquals(3, started.size());
        started.get("d0").complete(Result.ok(domains.getFirst()));
        assertFalse(summary.isDone());
        started.get("inner").completeExceptionally(new IllegalStateException());
        assertEquals(2, summary.join().succeeded());
        assertEquals(List.of(domains.get(2), domains.get(3)), List.copyOf(summary.join().failures().keySet()));
    }

    @Test
    void handlesManyDomainsOnAnyThread() {
        List<Domain> domains = tops(5000);
        assertEquals(5000, Bulk.run(domains, 32, domain -> CompletableFuture.completedFuture(Result.ok(domain))).join().succeeded());
        assertEquals(0, Bulk.run(List.of(), 32, domain -> CompletableFuture.completedFuture(Result.ok(domain))).join().succeeded());
        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            var summary = Bulk.run(domains, 32, domain -> CompletableFuture.supplyAsync(() -> Result.ok(domain), threads))
                    .orTimeout(20, TimeUnit.SECONDS).join();
            assertEquals(5000, summary.succeeded());
            assertTrue(summary.failures().isEmpty());
        }
    }
}
