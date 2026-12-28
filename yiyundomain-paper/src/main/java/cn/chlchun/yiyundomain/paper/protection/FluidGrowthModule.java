/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.TreeType;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.EntityBlockFormEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.block.SpongeAbsorbEvent;
import org.bukkit.event.world.StructureGrowEvent;

/// 流体、火、植物生长与蔓延、冰雪、树叶凋落。
final class FluidGrowthModule implements Listener {

    private final Guard guard;
    private final int water;
    private final int waterIn;
    private final int lava;
    private final int lavaIn;
    private final int sponge;
    private final int iceMelt;
    private final int snowMelt;
    private final int frost;
    private final int bamboo;
    private final int cactus;
    private final int cane;
    private final int other;
    private final int entityBurn;
    private final int entityLava;
    private final int fireSpread;
    private final int burn;
    private final int lightning;
    private final int fire;
    private final int tree;
    private final int crop;
    private final int vine;
    private final int grass;
    private final int sculk;
    private final int mushroom;
    private final int crossGrowth;
    private final int ice;
    private final int snow;
    private final int leaves;
    private final int coral;
    private final int copper;
    private final int place;

    FluidGrowthModule(Guard guard) {
        this.guard = guard;
        water = guard.id("fluid.flow.water");
        waterIn = guard.id("fluid.flow_in.water");
        lava = guard.id("fluid.flow.lava");
        lavaIn = guard.id("fluid.flow_in.lava");
        sponge = guard.id("cross.sponge");
        iceMelt = guard.id("block.ice_melt");
        snowMelt = guard.id("block.snow_melt");
        frost = guard.id("movement.frost_walker");
        bamboo = guard.id("growth.bamboo");
        cactus = guard.id("growth.cactus");
        cane = guard.id("growth.sugar_cane");
        other = guard.id("growth.other");
        entityBurn = guard.id("fire.entity_burn");
        entityLava = guard.id("fire.entity_lava");
        fireSpread = guard.id("fire.spread");
        burn = guard.id("fire.burn");
        lightning = guard.id("fire.lightning");
        fire = guard.id("fire.other");
        tree = guard.id("growth.tree");
        crop = guard.id("growth.crop");
        vine = guard.id("growth.vine");
        grass = guard.id("growth.grass_spread");
        sculk = guard.id("growth.sculk");
        mushroom = guard.id("growth.mushroom");
        crossGrowth = guard.id("cross.growth");
        ice = guard.id("block.ice_form");
        snow = guard.id("block.snow_form");
        leaves = guard.id("block.leaf_decay");
        coral = guard.id("block.coral_decay");
        copper = guard.id("block.copper_rust");
        place = guard.id("build.place");
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFlow(BlockFromToEvent event) {
        Block from = event.getBlock();
        Block to = event.getToBlock();
        Material type = from.getType();
        boolean isLava = type == Material.LAVA;
        if (!isLava && type != Material.WATER && type != Material.BUBBLE_COLUMN
                && !(from.getBlockData() instanceof Waterlogged data && data.isWaterlogged())) {
            return;
        }
        if (guard.crossing(from).flow(to, isLava ? lavaIn : waterIn, isLava ? lava : water)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSponge(SpongeAbsorbEvent event) {
        Guard.Boundary boundary = guard.crossing(event.getBlock());
        event.getBlocks().removeIf(state -> boundary.denies(state.getBlock(), sponge));
    }

    // ———————————————————————— 火 ————————————————————————

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onIgnite(BlockIgniteEvent event) {
        if (event.getPlayer() != null || Culprit.resolve(event.getIgnitingEntity()) != null) {
            return;
        }
        int flag = switch (event.getCause()) {
            case SPREAD, LAVA -> fireSpread;
            case LIGHTNING -> lightning;
            default -> fire;
        };
        if (guard.deniesEnvironment(event.getBlock(), flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFireDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player || event.getEntity() instanceof Enemy) {
            return;
        }
        int flag = switch (event.getCause()) {
            case LAVA, HOT_FLOOR -> entityLava;
            case FIRE, FIRE_TICK, CAMPFIRE -> entityBurn;
            default -> -1;
        };
        if (flag >= 0 && guard.deniesEnvironment(event.getEntity().getLocation(), flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBurn(BlockBurnEvent event) {
        if (guard.deniesEnvironment(event.getBlock(), burn)) {
            event.setCancelled(true);
        }
    }

    // ———————————————————————— 生长 ————————————————————————

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onStructureGrow(StructureGrowEvent event) {
        Block origin = event.getLocation().getBlock();
        boolean isMushroom = event.getSpecies() == TreeType.RED_MUSHROOM || event.getSpecies() == TreeType.BROWN_MUSHROOM;
        if (guard.deniesEnvironment(origin, isMushroom ? mushroom : tree)) {
            event.setCancelled(true);
            return;
        }
        Guard.Boundary boundary = guard.crossing(origin);
        event.getBlocks().removeIf(state -> boundary.denies(state.getBlock(), crossGrowth));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onGrow(BlockGrowEvent event) {
        if (guard.deniesEnvironment(event.getBlock(), spreadFlag(event.getNewState().getType()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSpread(BlockSpreadEvent event) {
        Block target = event.getBlock();
        BlockState result = event.getNewState();
        int flag = spreadFlag(result.getType());
        if (guard.deniesEnvironment(target, flag)
                || flag != fireSpread && guard.deniesCrossing(event.getSource(), target, crossGrowth)) {
            event.setCancelled(true);
        }
    }

    private int spreadFlag(Material type) {
        if (Tag.FIRE.isTagged(type)) {
            return fireSpread;
        }
        return switch (type) {
            case GRASS_BLOCK, MYCELIUM -> grass;
            case RED_MUSHROOM, BROWN_MUSHROOM -> mushroom;
            case SCULK, SCULK_VEIN, SCULK_CATALYST, SCULK_SENSOR, SCULK_SHRIEKER -> sculk;
            case VINE, CAVE_VINES, CAVE_VINES_PLANT, TWISTING_VINES, TWISTING_VINES_PLANT,
                    WEEPING_VINES, WEEPING_VINES_PLANT -> vine;
            case SUGAR_CANE -> cane;
            case CACTUS, CACTUS_FLOWER -> cactus;
            case BAMBOO, BAMBOO_SAPLING -> bamboo;
            case MELON, PUMPKIN, SWEET_BERRY_BUSH, COCOA, NETHER_WART -> crop;
            default -> Tag.CROPS.isTagged(type) ? crop : other;
        };
    }

    // ———————————————————————— 冰雪与凋落 ————————————————————————

    /// 各种铜制品生锈之后的样子。没有标签能一次列出来，它们的名字都用这三个词开头。
    private static final Set<Material> RUSTED = Arrays.stream(Material.values())
            .filter(type -> type.name().startsWith("EXPOSED_") || type.name().startsWith("WEATHERED_") || type.name().startsWith("OXIDIZED_"))
            .collect(Collectors.toCollection(() -> EnumSet.noneOf(Material.class)));

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onForm(BlockFormEvent event) {
        Block block = event.getBlock();
        if (event instanceof EntityBlockFormEvent byEntity) {
            UUID culprit = Culprit.resolve(byEntity.getEntity());
            if (culprit != null) {
                if (guard.denies(culprit, block, event.getNewState().getType() == Material.FROSTED_ICE ? frost : place)) {
                    event.setCancelled(true);
                }
                return;
            }
        }
        Material type = event.getNewState().getType();
        int flag = switch (type) {
            case ICE, FROSTED_ICE -> ice;
            case SNOW, POWDER_SNOW_CAULDRON -> snow;
            default -> RUSTED.contains(type) ? copper : -1;
        };
        if (flag >= 0 && guard.deniesEnvironment(block, flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFade(BlockFadeEvent event) {
        Material type = event.getBlock().getType();
        int flag = switch (type) {
            case ICE, FROSTED_ICE -> iceMelt;
            case SNOW, SNOW_BLOCK -> snowMelt;
            default -> isCoral(type) ? coral : -1;
        };
        if (flag >= 0 && guard.deniesEnvironment(event.getBlock(), flag)) {
            event.setCancelled(true);
        }
    }

    private static boolean isCoral(Material type) {
        return Tag.CORAL_BLOCKS.isTagged(type) || Tag.CORALS.isTagged(type) || Tag.WALL_CORALS.isTagged(type);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onDecay(LeavesDecayEvent event) {
        if (guard.deniesEnvironment(event.getBlock(), leaves)) {
            event.setCancelled(true);
        }
    }
}
