/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.query;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cn.chlchun.yiyundomain.core.model.Domain;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class DomainSearchTest {

    private final DomainSearch.Directory directory = new DomainSearch.Directory() {
        @Override
        public String name(UUID player) {
            return player.equals(ALICE) ? "Alice" : "Bob";
        }

        @Override
        public String world(UUID world) {
            return "world";
        }

        @Override
        public Instant lastSeen(UUID player) {
            return player.equals(ALICE) ? NOW : NOW.minus(Duration.ofDays(40));
        }
    };
    private final Domain town = top("Town", ALICE, column(0, 0, 99, 99));
    private final Domain farm = top("农场", BOB, column(200, 0, 209, 9));

    private List<Domain> search(String text) throws DomainSearch.InvalidTermException {
        DomainSearch search = DomainSearch.parse(text, directory, NOW);
        return Stream.of(town, farm).filter(search::matches).toList();
    }

    @Test
    void termsAreCombined() throws DomainSearch.InvalidTermException {
        assertEquals(List.of(town, farm), search(""));
        assertEquals(List.of(farm), search("农"));
        assertEquals(List.of(town), search("alice"));
        assertEquals(List.of(town), search("owner:ALICE world:World server:survival"));
        assertEquals(List.of(town), search("area>100"));
        assertEquals(List.of(farm), search("area<101 state:active top:true"));
        assertEquals(List.of(farm), search("inactive>30"));
        assertEquals(List.of(), search("inactive>30 owner:alice"));
        assertEquals(List.of(), search("server:lobby"));
    }

    @Test
    void mistakesAreReportedInsteadOfMatchingEverything() {
        for (String text : List.of("state:gone", "area>x", "area>-1", "owner:", "top:maybe", "inactive>999999999")) {
            assertEquals(text, assertThrows(DomainSearch.InvalidTermException.class, () -> search(text)).term());
        }
    }
}
