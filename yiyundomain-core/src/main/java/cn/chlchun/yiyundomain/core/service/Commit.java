/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.economy.Payment;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一次提交的全部内容，在同一个事务里写入。
///
/// @param effects  收件箱、申请、模板的变化
/// @param payments 这次修改的收支，记进历史
public record Commit(ChangeSet changes, SideEffects effects, List<Payment> payments, HistoryEntry history,
                     @Nullable UUID guardedOwner, Set<FlagKey> removedFlags) {

    public Commit {
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(effects, "effects");
        Objects.requireNonNull(history, "history");
        payments = List.copyOf(payments);
        removedFlags = Set.copyOf(removedFlags);
    }

    public Commit(ChangeSet changes, SideEffects effects, List<Payment> payments, HistoryEntry history, @Nullable UUID guardedOwner) {
        this(changes, effects, payments, history, guardedOwner, Set.of());
    }

    public Commit(ChangeSet changes, SideEffects effects, List<Payment> payments, HistoryEntry history) {
        this(changes, effects, payments, history, null);
    }

    public Commit(ChangeSet changes, HistoryEntry history) {
        this(changes, SideEffects.NONE, List.of(), history);
    }

    public Commit with(ChangeSet changes) {
        return new Commit(changes, effects, payments, history, guardedOwner, removedFlags);
    }

    public Commit with(SideEffects effects) {
        return new Commit(changes, effects, payments, history, guardedOwner, removedFlags);
    }

    public Commit with(List<Payment> payments) {
        return new Commit(changes, effects, payments, history, guardedOwner, removedFlags);
    }

    public boolean isEmpty() {
        return changes.isEmpty() && effects.isEmpty() && payments.isEmpty() && removedFlags.isEmpty();
    }
}
