/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.nms;

import org.bukkit.entity.Player;

/// NMS 能力的统一接口。业务代码只依赖这个接口，不直接引用任何版本实现。
///
public interface NmsAccess {

    /// 服务端的 Minecraft 版本号，例如 `26.1.2`。
    String minecraftVersion();

    /// 协议版本号。
    int protocolVersion();

    /// 为玩家创建一个发包显示的图形层。
    Overlay overlay(Player player);

    /// 启动自检：调用本实现依赖的所有 NMS 成员。版本不兼容时会抛出 [LinkageError]
    /// （例如 [NoSuchFieldError]、[NoSuchMethodError]），选择器据此降级。
    void selfTest();
}
