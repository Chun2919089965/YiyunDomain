/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.flag;

/// flag 的种类。
public enum FlagKind {
    /// 环境类：领地级，不针对玩家，例如爆炸、流体流入。
    ENVIRONMENT,
    /// 权限类：针对玩家，例如建造、打开箱子。
    PRIVILEGE
}
