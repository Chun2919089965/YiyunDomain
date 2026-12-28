/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.nms.v26_1;

import cn.chlchun.yiyundomain.nms.NmsAccess;
import cn.chlchun.yiyundomain.nms.Overlay;
import java.util.Objects;
import net.minecraft.SharedConstants;

import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.entity.Player;

/// 对着 26.1.2 Paper 开发包编译的 NMS 实现，也用于之后与之兼容的小版本。
public final class NmsAccessV26_1 implements NmsAccess {

    @Override
    public String minecraftVersion() {
        return SharedConstants.getCurrentVersion().id();
    }

    @Override
    public int protocolVersion() {
        return SharedConstants.getCurrentVersion().protocolVersion();
    }

    @Override
    public Overlay overlay(Player player) {
        return new PacketOverlay(player);
    }

    @Override
    public void selfTest() {
        // 世界此时已经加载好：用主世界生成一遍全部数据包。
        new PacketOverlay(null).rehearse(((CraftWorld) Bukkit.getWorlds().getFirst()).getHandle());
        Objects.requireNonNull(minecraftVersion());
    }
}
