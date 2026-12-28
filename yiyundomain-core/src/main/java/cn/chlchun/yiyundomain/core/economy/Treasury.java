/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.economy;

import java.math.BigDecimal;
import java.util.UUID;

/// 经济插件的端口：查询余额、扣款、付款。由平台层对接 Vault。
///
/// 只在写线程上扣款和付款；查询余额可以在任何线程上进行。
public interface Treasury {

    /// 没有安装经济插件：所有价格自动关闭。
    Treasury NONE = new Treasury() {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public BigDecimal balance(UUID player) {
            return BigDecimal.ZERO;
        }

        @Override
        public boolean withdraw(UUID player, BigDecimal amount) {
            return false;
        }

        @Override
        public boolean deposit(UUID player, BigDecimal amount) {
            return false;
        }
    };

    boolean available();

    BigDecimal balance(UUID player);

    /// @return 是否扣款成功；余额不足时返回 `false`，不会扣成负数
    boolean withdraw(UUID player, BigDecimal amount);

    boolean deposit(UUID player, BigDecimal amount);
}
