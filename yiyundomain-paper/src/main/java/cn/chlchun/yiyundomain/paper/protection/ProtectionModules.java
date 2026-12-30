/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.event.Listener;

/// 全部保护模块，键是 `advanced/protection.yml` 里 `protection.modules` 的开关名。
public final class ProtectionModules {

    private ProtectionModules() {
    }

    public static Map<String, Listener> create(Guard guard) {
        Map<String, Listener> modules = new LinkedHashMap<>();
        Passage passage = new Passage(guard);
        modules.put("building", new BuildingModule(guard));
        modules.put("interaction", new InteractionModule(guard));
        modules.put("combat", new CombatModule(guard));
        modules.put("projectile", new ProjectileModule(guard));
        modules.put("entity", new EntityModule(guard));
        modules.put("explosion", new ExplosionModule(guard));
        modules.put("fluid-growth", new FluidGrowthModule(guard));
        modules.put("redstone", new RedstoneModule(guard));
        modules.put("movement", new MovementModule(guard, passage));
        modules.put("spawning", new SpawningModule(guard));
        modules.put("portal", new PortalModule(guard));
        modules.put("passage", new PassageModule(guard, passage));
        return modules;
    }
}
