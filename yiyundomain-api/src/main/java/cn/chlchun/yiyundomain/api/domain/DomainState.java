/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.domain;

/// 领地的生命周期状态，用于区分正常使用、冻结与归档。
public enum DomainState {
    /// 正常：全部操作可用。
    ACTIVE,
    /// 冻结：仍在空间索引中、保护照常生效，但不能修改，其他人也不能传送到这里。
    FROZEN,
    /// 归档：从世界中移除（不在空间索引中、不受保护），数据保留，可由管理员恢复。
    ARCHIVED;

    /// 是否出现在空间索引中，也就是是否在世界中生效。
    public boolean isInWorld() {
        return this != ARCHIVED;
    }
}
