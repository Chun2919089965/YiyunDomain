/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.Domain;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/// 对许多领地执行同一个操作。同时只提交几个，前面的完成了才补上后面的：几个一起提交，写线程可以把它们写进同一个事务；
/// 又不会占满其他服务器的写队列。
///
/// 不同层级的领地不会同时提交：处理父领地时，子领地可能已经一起处理了，`action` 要能看到结果。
public final class Bulk {

    /// @param failures 失败的领地和原因
    public record Summary(int succeeded, Map<Domain, List<Failure>> failures) {
    }

    private final List<Domain> domains;
    private final int window;
    private final Function<Domain, CompletableFuture<? extends Result<?, List<Failure>>>> action;
    private final CompletableFuture<Summary> done = new CompletableFuture<>();
    /// 以下由 `this` 保护：转发到其他服务器的操作在不同的线程上完成。
    private final Map<Domain, List<Failure>> failures = new LinkedHashMap<>();
    private int next;
    private int running;
    /// 正在执行的这些领地的层级。
    private int depth;
    private int succeeded;
    private boolean advancing;

    private Bulk(List<Domain> domains, int window, Function<Domain, CompletableFuture<? extends Result<?, List<Failure>>>> action) {
        this.domains = List.copyOf(domains);
        this.window = window;
        this.action = action;
    }

    /// @param window 同时提交几个
    public static CompletableFuture<Summary> run(List<Domain> domains, int window,
                                                 Function<Domain, CompletableFuture<? extends Result<?, List<Failure>>>> action) {
        Bulk bulk = new Bulk(domains, window, action);
        bulk.advance();
        return bulk.done;
    }

    /// 已经有结果的直接循环处理，不会因为领地很多而让调用栈越来越深。
    private void advance() {
        synchronized (this) {
            if (advancing) {
                return;
            }
            advancing = true;
        }
        while (true) {
            Domain domain;
            synchronized (this) {
                if (next == domains.size() || running == window || (running > 0 && domains.get(next).depth() != depth)) {
                    advancing = false;
                    if (running > 0 || next < domains.size()) {
                        return;
                    }
                    break;
                }
                domain = domains.get(next++);
                depth = domain.depth();
                running++;
            }
            action.apply(domain).whenComplete((result, error) -> {
                finished(domain, result, error);
                advance();
            });
        }
        done.complete(new Summary(succeeded, failures));
    }

    private synchronized void finished(Domain domain, Result<?, List<Failure>> result, Throwable error) {
        running--;
        if (error != null) {
            failures.put(domain, List.of(new Failure.StorageError()));
        } else if (result.isOk()) {
            succeeded++;
        } else {
            failures.put(domain, result.error());
        }
    }
}
