/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.flag;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import java.util.ArrayList;
import java.util.List;

/// 内置 flag 树（命名空间 `yiyundomain`）。
///
/// 顶层 flag 在基础页显示（[FlagVisibility#BASIC]），子 flag 展开后显示。
/// 权限类的默认值是"访客"在领地里的默认权限；环境类的默认值是领地内的默认行为。
/// 领地外（荒野）不使用这些默认值：没有世界规则明确拒绝时一律放行。
public final class BuiltinFlags {

    public static final FlagKey BUILD = FlagKey.builtin("build");
    public static final FlagKey BUILD_PLACE = FlagKey.builtin("build.place");
    public static final FlagKey BUILD_BREAK = FlagKey.builtin("build.break");
    public static final FlagKey CONTAINER = FlagKey.builtin("container");
    public static final FlagKey CONTAINER_CHEST = FlagKey.builtin("container.chest");
    public static final FlagKey INTERACT = FlagKey.builtin("interact");
    public static final FlagKey INTERACT_DOOR = FlagKey.builtin("interact.door");
    public static final FlagKey COMBAT_PVP = FlagKey.builtin("combat.pvp");
    public static final FlagKey MOVEMENT_ENTER = FlagKey.builtin("movement.enter");
    public static final FlagKey FLY = FlagKey.builtin("movement.fly");
    public static final FlagKey GRANT_FLIGHT = FlagKey.builtin("movement.grant_flight");
    public static final FlagKey MOVEMENT_TELEPORT = FlagKey.builtin("movement.teleport");
    public static final FlagKey EXPLOSION = FlagKey.builtin("explosion");
    public static final FlagKey EXPLOSION_TNT = FlagKey.builtin("explosion.tnt");
    public static final FlagKey FLUID_FLOW_IN = FlagKey.builtin("fluid.flow_in");
    public static final FlagKey CROSS_PISTON = FlagKey.builtin("cross.piston");

    private BuiltinFlags() {
    }

    public static void registerAll(FlagRegistry registry) {
        registry.registerAll(all());
    }

    public static List<FlagSpec> all() {
        Tree t = new Tree();

        // —— 权限类（针对玩家；默认值 = 访客的默认权限）——
        t.privilege("build", false, "minecraft:bricks",
                "place", "break", "decoration", "sign", "ignite");
        t.branch(FlagKind.PRIVILEGE, "build", "liquid", false, "place", "collect");
        t.privilege("container", false, "minecraft:chest",
                "chest", "barrel", "shulker_box", "furnace", "brewing_stand", "hopper", "dispenser",
                "crafter", "lectern", "chiseled_bookshelf", "decorated_pot", "shelf", "item_frame",
                "armor_stand", "jukebox");
        t.privilege("interact", false, "minecraft:oak_door",
                "door", "trapdoor", "fence_gate", "bed", "respawn_anchor", "anvil", "workstation",
                "enchanting_table", "beacon", "cake", "cauldron", "composter", "bell", "campfire", "item_frame");
        t.privilege("redstone", false, "minecraft:redstone",
                "button", "lever", "pressure_plate", "tripwire", "repeater", "comparator", "note_block",
                "daylight_detector", "other");
        t.privilege("combat", false, "minecraft:iron_sword",
                "pvp", "animal", "villager", "golem", "armor_stand", "raid");
        t.privilegeChild("combat", "monster", true);
        t.privilege("entity", false, "minecraft:lead",
                "ride", "leash", "shear", "feed", "breed", "name_tag", "trade", "milk", "bucket", "dye",
                "spawn_egg", "heal", "equip", "tame", "storage", "other");
        t.privilege("farming", false, "minecraft:wheat",
                "harvest", "plant", "bonemeal", "trample", "till", "plant_tree", "honey");
        t.privilege("vehicle", false, "minecraft:minecart",
                "place", "break", "ride");
        t.privilege("item", true, "minecraft:diamond",
                "pickup", "drop");
        t.privilege("movement", true, "minecraft:leather_boots",
                "enter", "fly", "elytra", "riptide", "portal");
        t.privilegeChild("movement", "frost_walker", false);
        t.privilege("projectile", true, "minecraft:bow",
                "arrow", "trident", "fireball", "wind_charge", "potion", "fishing_hook", "egg", "snowball", "firework", "other");
        t.privilegeChild("movement", "ender_pearl", false);
        t.privilegeChild("movement", "chorus_fruit", false);
        t.privilegeChild("movement", "teleport", false);
        t.out.add(FlagSpec.grant(GRANT_FLIGHT).icon("minecraft:phantom_membrane").visibility(FlagVisibility.ADMIN).build());

        // —— 环境类（不针对玩家；默认值 = 领地内的默认行为）——
        t.environment("explosion", false, "minecraft:tnt",
                "tnt", "creeper", "end_crystal", "wither", "fireball", "bed", "respawn_anchor", "firework", "wind_charge", "other");
        t.environment("explosion_damage", true, "minecraft:gunpowder",
                "block", "animal", "villager", "decoration", "vehicle", "player");
        t.environment("trigger", true, "minecraft:tripwire_hook", "mob", "projectile", "item", "wind_charge");
        t.environment("fire", false, "minecraft:flint_and_steel",
                "spread", "burn", "lightning", "entity_burn", "entity_lava", "other");
        t.environment("fluid", true, "minecraft:water_bucket");
        t.branch(FlagKind.ENVIRONMENT, "fluid", "flow", true, "water", "lava");
        t.branch(FlagKind.ENVIRONMENT, "fluid", "flow_in", false, "water", "lava");
        t.environment("growth", true, "minecraft:oak_sapling",
                "tree", "crop", "vine", "grass_spread", "sculk", "mushroom", "bamboo", "cactus", "sugar_cane", "other");
        t.environment("block", true, "minecraft:ice",
                "ice_form", "ice_melt", "snow_form", "snow_melt", "leaf_decay", "coral_decay", "copper_rust");
        t.environment("mob", true, "minecraft:zombie_head",
                "spawn_monster", "spawn_animal", "spawner", "monster_enter", "animal_enter", "animal_leave", "attack_player",
                "spawn_villager", "trial_spawner", "spawn_golem", "breed");
        t.environmentChild("mob", "spawn_wither", false);
        t.environmentChild("mob", "attack", false);
        t.environment("mob_griefing", false, "minecraft:ender_eye",
                "enderman", "ravager", "silverfish", "zombie_door", "wither", "ender_dragon", "trample", "other");
        t.environmentChild("mob_griefing", "animal", true);
        t.environmentChild("mob_griefing", "villager", true);
        t.environment("cross", false, "minecraft:piston",
                "piston", "hopper", "dispenser", "growth", "sponge", "falling_block", "item_transport", "projectile");
        t.environmentChild("cross", "vehicle", true);
        t.environment("portal", false, "minecraft:obsidian",
                "nether", "end_platform");
        t.privilegeChild("entity", "pull", false);
        t.privilegeChild("entity", "push", false);
        t.privilegeChild("entity", "board", false);
        t.privilegeChild("entity", "maintain", false);
        t.privilegeChild("entity", "transform", false);
        t.privilegeChild("movement", "lunge", true);
        t.environmentChild("mob", "pickup", true);
        t.environmentChild("mob", "board", true);
        t.environmentChild("mob", "lightning", false);
        t.environmentChild("mob", "effect_spawn", true);
        t.environmentChild("mob_griefing", "weaving", false);
        t.environmentChild("block", "copper_statue", true);
        t.environmentChild("block", "anvil_damage", true);
        return List.copyOf(t.out);
    }

    private static final class Tree {
        private final List<FlagSpec> out = new ArrayList<>();

        void privilege(String root, boolean defaultValue, String icon, String... children) {
            node(FlagKind.PRIVILEGE, root, defaultValue, icon, children);
        }

        void environment(String root, boolean defaultValue, String icon, String... children) {
            node(FlagKind.ENVIRONMENT, root, defaultValue, icon, children);
        }

        void privilegeChild(String root, String child, boolean defaultValue) {
            child(FlagKind.PRIVILEGE, root, child, defaultValue);
        }

        void environmentChild(String root, String child, boolean defaultValue) {
            child(FlagKind.ENVIRONMENT, root, child, defaultValue);
        }

        private void node(FlagKind kind, String root, boolean defaultValue, String icon, String... children) {
            out.add(builder(kind, FlagKey.builtin(root))
                    .defaultValue(defaultValue)
                    .visibility(FlagVisibility.BASIC)
                    .icon(icon)
                    .build());
            for (String child : children) {
                child(kind, root, child, defaultValue);
            }
        }

        void branch(FlagKind kind, String root, String name, boolean allowed, String... children) {
            child(kind, root, name, allowed);
            for (String leaf : children) {
                child(kind, root + "." + name, leaf, allowed);
            }
        }

        private void child(FlagKind kind, String root, String child, boolean defaultValue) {
            out.add(builder(kind, FlagKey.builtin(root + "." + child))
                    .parent(FlagKey.builtin(root))
                    .defaultValue(defaultValue)
                    .visibility(FlagVisibility.ADVANCED)
                    .build());
        }

        private static FlagSpec.Builder builder(FlagKind kind, FlagKey key) {
            return kind == FlagKind.PRIVILEGE ? FlagSpec.privilege(key) : FlagSpec.environment(key);
        }
    }
}
