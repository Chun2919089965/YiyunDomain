/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.testing;

import cn.chlchun.yiyundomain.core.economy.Treasury;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/// 内存里的经济插件。
public final class TestTreasury implements Treasury {

    private final Map<UUID, BigDecimal> balances = new ConcurrentHashMap<>();
    private volatile boolean available = true;
    private boolean failAfterWithdrawal;

    public void failAfterWithdrawal() {
        failAfterWithdrawal = true;
    }

    public void set(UUID player, String balance) {
        balances.put(player, new BigDecimal(balance));
    }

    public void available(boolean available) {
        this.available = available;
    }

    @Override
    public boolean available() {
        return available;
    }

    @Override
    public BigDecimal balance(UUID player) {
        return balances.getOrDefault(player, BigDecimal.ZERO);
    }

    @Override
    public boolean withdraw(UUID player, BigDecimal amount) {
        if (balance(player).compareTo(amount) < 0) {
            return false;
        }
        balances.merge(player, amount.negate(), BigDecimal::add);
        if (failAfterWithdrawal) {
            throw new IllegalStateException("withdrawal response lost");
        }
        return true;
    }

    @Override
    public boolean deposit(UUID player, BigDecimal amount) {
        balances.merge(player, amount, BigDecimal::add);
        return true;
    }

    /// 所有人的余额总和，用来检查钱没有凭空产生或消失。
    public BigDecimal total() {
        return balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
