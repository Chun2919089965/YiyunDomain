/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.economy;

import cn.chlchun.yiyundomain.core.economy.Treasury;
import cn.chlchun.yiyundomain.core.model.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.bukkit.Bukkit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/// 通过 Vault 或 VaultUnlocked 收付款。
///
/// 每次调用时才查找经济插件：它可能比本插件晚启用，也可能中途被重载。Vault 的类只在两个内部类里引用，
/// 没有安装 Vault 时不会加载它们。
public final class VaultTreasury implements Treasury {

    private static final String PLUGIN_NAME = "YiyunDomain";

    private interface Bridge {
        boolean enabled();

        BigDecimal balance(UUID player);

        boolean withdraw(UUID player, BigDecimal amount);

        boolean deposit(UUID player, BigDecimal amount);

        @Nullable String format(BigDecimal amount);

        String name();
    }

    private final Logger logger;
    private volatile @Nullable Bridge bridge;

    public VaultTreasury(Logger logger) {
        this.logger = logger;
    }

    /// 重新查找经济插件。服务注册变化时调用。
    public void refresh(boolean announce) {
        Bridge found = null;
        // 优先用新接口：金额是 BigDecimal，不会有浮点误差。
        if (exists("net.milkbowl.vault2.economy.Economy")) {
            found = Unlocked.find();
        }
        if (found == null && exists("net.milkbowl.vault.economy.Economy")) {
            found = Legacy.find();
        }
        Bridge previous = bridge;
        bridge = found;
        if (announce && !Objects.equals(found, previous)) {
            String name = provider();
            if (!name.isBlank()) { logger.info("已对接经济插件 {}", name); }
        }
    }

    public String provider() {
        Bridge current = bridge;
        try {
            return current != null && current.enabled() ? Objects.toString(current.name(), "") : "";
        } catch (RuntimeException | LinkageError failure) {
            logger.warn("无法读取经济插件名称：{}", failure.toString());
            return "";
        }
    }

    private static boolean exists(String type) {
        try {
            Class.forName(type, false, VaultTreasury.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException _) {
            return false;
        }
    }

    private <T> T call(Function<Bridge, T> action, T fallback) {
        Bridge current = bridge;
        if (current == null) {
            return fallback;
        }
        try {
            return action.apply(current);
        } catch (RuntimeException e) {
            logger.error("经济插件 {} 出错", current.name(), e);
            return fallback;
        }
    }

    @Override
    public boolean available() {
        return call(Bridge::enabled, false);
    }

    @Override
    public BigDecimal balance(UUID player) {
        return call(current -> current.balance(player), BigDecimal.ZERO);
    }

    @Override
    public boolean withdraw(UUID player, BigDecimal amount) {
        Bridge current = bridge;
        return current != null && current.balance(player).compareTo(amount) >= 0 && current.withdraw(player, amount);
    }

    @Override
    public boolean deposit(UUID player, BigDecimal amount) {
        return call(current -> current.deposit(player, amount), false);
    }

    /// 按经济插件的格式显示金额，例如 `$1,200.00`。
    public String format(BigDecimal amount) {
        String formatted = call(current -> {
            String text = current.format(amount);
            return text == null ? "" : text;
        }, "");
        return formatted.isBlank() ? amount.toPlainString() : formatted;
    }

    private record Unlocked(net.milkbowl.vault2.economy.Economy economy) implements Bridge {

        static @Nullable Bridge find() {
            var economy = Bukkit.getServicesManager().load(net.milkbowl.vault2.economy.Economy.class);
            return economy == null ? null : new Unlocked(economy);
        }

        @Override
        public boolean enabled() {
            return economy.isEnabled();
        }

        @Override
        public BigDecimal balance(UUID player) {
            return economy.balance(PLUGIN_NAME, player);
        }

        @Override
        public boolean withdraw(UUID player, BigDecimal amount) {
            return economy.withdraw(PLUGIN_NAME, player, amount).transactionSuccess();
        }

        @Override
        public boolean deposit(UUID player, BigDecimal amount) {
            return economy.deposit(PLUGIN_NAME, player, amount).transactionSuccess();
        }

        @Override
        public @Nullable String format(BigDecimal amount) {
            return economy.format(PLUGIN_NAME, amount);
        }

        @Override
        public String name() {
            return economy.getName();
        }
    }

    // 旧版 Vault 接口已标记为过时，但大多数经济插件仍然只提供它。
    @SuppressWarnings("deprecation")
    private record Legacy(net.milkbowl.vault.economy.Economy economy) implements Bridge {

        static @Nullable Bridge find() {
            var economy = Bukkit.getServicesManager().load(net.milkbowl.vault.economy.Economy.class);
            return economy == null ? null : new Legacy(economy);
        }

        @Override
        public boolean enabled() {
            return economy.isEnabled();
        }

        @Override
        public BigDecimal balance(UUID player) {
            double balance = economy.getBalance(Bukkit.getOfflinePlayer(player));
            // 向下取整：宁可少算一分，也不让余额变成负数。
            return Double.isFinite(balance) ? BigDecimal.valueOf(balance).setScale(Money.SCALE, RoundingMode.DOWN)
                    : BigDecimal.ZERO;
        }

        @Override
        public boolean withdraw(UUID player, BigDecimal amount) {
            return economy.withdrawPlayer(Bukkit.getOfflinePlayer(player), amount.doubleValue()).transactionSuccess();
        }

        @Override
        public boolean deposit(UUID player, BigDecimal amount) {
            return economy.depositPlayer(Bukkit.getOfflinePlayer(player), amount.doubleValue()).transactionSuccess();
        }

        @Override
        public @Nullable String format(BigDecimal amount) {
            return economy.format(amount.doubleValue());
        }

        @Override
        public String name() {
            return economy.getName();
        }
    }
}
