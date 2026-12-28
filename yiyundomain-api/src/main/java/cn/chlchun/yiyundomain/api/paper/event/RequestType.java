/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

/// 申请的种类。
public enum RequestType {
    /// 主人或管理者邀请玩家加入。
    INVITE,
    /// 玩家申请加入。
    JOIN,
    /// 玩家申请一项权限。
    PERMISSION
}
