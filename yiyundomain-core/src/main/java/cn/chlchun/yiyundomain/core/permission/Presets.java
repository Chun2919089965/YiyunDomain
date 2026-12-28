/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import java.util.List;
import org.jspecify.annotations.Nullable;

/// 内置权限预设。只包含权限类规则。
///
/// 套用时整组替换对象原有的规则，没有写到的 flag 恢复为"继承"。
/// 访客、邻居、朋友、建筑工逐级放宽：后一级包含前一级的全部权限。
public final class Presets {

    /// @param id   翻译键的一部分
    /// @param area 是否是区域预设：用于子领地的访客，创建子领地时可以直接选择
    /// @param icon 界面图标（原版物品）
    public record Preset(String id, boolean area, String icon, RuleSet rules) {
    }

    /// 出租子领地时租户的默认权限。
    public static final Preset TENANT = role("tenant", "minecraft:name_tag", allow("build", "container", "interact",
            "redstone", "entity", "farming", "vehicle", "item", "movement"));

    private static final List<Preset> ALL = List.of(
            role("visitor", "minecraft:leather_boots", RuleSet.EMPTY),
            role("neighbor", "minecraft:oak_door", allow("interact", "redstone", "vehicle.ride", "entity.ride",
                    "entity.trade", "movement.ender_pearl", "movement.teleport")),
            role("friend", "minecraft:cookie", allow("interact", "redstone", "container", "farming", "entity",
                    "vehicle", "movement")),
            role("builder", "minecraft:bricks", allow("build", "interact", "redstone", "container", "farming", "entity",
                    "vehicle", "movement")),
            TENANT,
            area("farm", "minecraft:wheat", allow("farming.harvest", "farming.plant", "farming.bonemeal",
                    "interact.fence_gate", "interact.door", "interact.composter", "movement.teleport")),
            area("shop", "minecraft:emerald", allow("entity.trade", "interact.door", "interact.fence_gate",
                    "container.barrel", "container.shelf", "movement.teleport")),
            area("public", "minecraft:bell", allow("interact", "redstone", "vehicle.ride", "entity.ride",
                    "entity.trade", "movement")),
            area("storage", "minecraft:barrel", RuleSet.builder().deny(FlagKey.builtin("container"))
                    .deny(FlagKey.builtin("interact")).deny(FlagKey.builtin("redstone"))
                    .deny(FlagKey.builtin("movement.enter")).build()));

    /// 自带的身份，从低到高。
    public static final List<Preset> ROLES = ALL.stream().filter(preset -> !preset.area() && preset != TENANT).toList();

    /// 每名玩家一开始就有的身份，可以改名、修改和删除。访客不在里面，因为它就是没有身份。
    public static final List<MemberRole> STOCK = ROLES.stream().filter(preset -> !preset.rules().isEmpty())
            .map(preset -> new MemberRole(new RoleId(preset.id()), MemberRole.stockName(preset.id()), preset.icon(), preset.rules()))
            .toList();

    private Presets() {
    }

    public static List<Preset> all() {
        return ALL;
    }

    public static @Nullable Preset find(String id) {
        return ALL.stream().filter(preset -> preset.id().equals(id)).findFirst().orElse(null);
    }

    private static Preset role(String id, String icon, RuleSet rules) {
        return new Preset(id, false, icon, rules);
    }

    private static Preset area(String id, String icon, RuleSet rules) {
        return new Preset(id, true, icon, rules);
    }

    private static RuleSet allow(String... flags) {
        RuleSet.Builder rules = RuleSet.builder();
        for (String flag : flags) {
            rules.allow(FlagKey.builtin(flag));
        }
        return rules.build();
    }
}
