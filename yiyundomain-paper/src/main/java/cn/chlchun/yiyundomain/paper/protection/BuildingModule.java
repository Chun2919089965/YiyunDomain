/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.protection;

import io.papermc.paper.event.block.PlayerShearBlockEvent;
import io.papermc.paper.event.player.PlayerFlowerPotManipulateEvent;
import io.papermc.paper.event.player.PlayerOpenSignEvent;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Entity;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

/// 放置、破坏、液体、装饰物、告示牌、耕种。
final class BuildingModule implements Listener, NewerEvents {

    private final Guard guard;
    private final int pour;
    private final int collect;
    private final int ignite;
    private final int tree;
    private final int honey;
    private final int place;
    private final int breaking;
    private final int decoration;
    private final int sign;
    private final int harvest;
    private final int plant;
    private final int bonemeal;
    private final int trample;
    private final int vehiclePlace;
    private final int crossGrowth;
    private final int mobAttack;

    BuildingModule(Guard guard) {
        this.guard = guard;
        pour = guard.id("build.liquid.place");
        collect = guard.id("build.liquid.collect");
        ignite = guard.id("build.ignite");
        tree = guard.id("farming.plant_tree");
        honey = guard.id("farming.honey");
        place = guard.id("build.place");
        breaking = guard.id("build.break");
        decoration = guard.id("build.decoration");
        sign = guard.id("build.sign");
        harvest = guard.id("farming.harvest");
        plant = guard.id("farming.plant");
        bonemeal = guard.id("farming.bonemeal");
        trample = guard.id("farming.trample");
        vehiclePlace = guard.id("vehicle.place");
        crossGrowth = guard.id("cross.growth");
        mobAttack = guard.id("mob.attack");
    }

    private boolean isCrop(Block block) {
        return Tag.CROPS.isTagged(block.getType()) || guard.platform().craftEngine().isCrop(block);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPlace(BlockPlaceEvent event) {
        Block placed = event.getBlockPlaced();
        int flag = Tag.SAPLINGS.isTagged(placed.getType()) ? tree : isCrop(placed) ? plant : place;
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (BlockState state : multi.getReplacedBlockStates()) {
                if (guard.denies(event.getPlayer(), state.getBlock(), flag)) {
                    event.setCancelled(true);
                    return;
                }
            }
        } else if (guard.denies(event.getPlayer(), event.getBlockPlaced(), flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        boolean crop = isCrop(block);
        boolean immature = crop && guard.platform().settings().advanced().protection().harvestMatureOnly()
                && Tag.CROPS.isTagged(block.getType()) && block.getBlockData() instanceof Ageable age
                && age.getAge() < age.getMaximumAge();
        int flag = crop && !immature ? harvest : breaking;
        if (guard.denies(event.getPlayer(), block, flag) || deniesOtherHalf(event.getPlayer(), block)) {
            event.setCancelled(true);
        }
    }

    private boolean deniesOtherHalf(Player player, Block block) {
        if (!Tag.BEDS.isTagged(block.getType()) && !Tag.DOORS.isTagged(block.getType())) {
            return false;
        }
        BlockFace direction = switch (block.getBlockData()) {
            case Bed bed -> bed.getPart() == Bed.Part.HEAD ? bed.getFacing().getOppositeFace() : bed.getFacing();
            case Door door -> door.getHalf() == Bisected.Half.TOP ? BlockFace.DOWN : BlockFace.UP;
            default -> null;
        };
        return direction != null && guard.denies(player, block.getRelative(direction), breaking);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBucketEmpty(PlayerBucketEmptyEvent event) {
        bucket(event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBucketFill(PlayerBucketFillEvent event) {
        bucket(event);
    }

    private void bucket(PlayerBucketEvent event) {
        if (guard.denies(event.getPlayer(), event.getBlock(), event instanceof PlayerBucketEmptyEvent ? pour : collect)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHangingPlace(HangingPlaceEvent event) {
        if (event.getPlayer() != null && guard.denies(event.getPlayer(), event.getEntity().getLocation(), decoration)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHangingBreak(HangingBreakByEntityEvent event) {
        if (deniesBreak(event.getRemover(), event.getEntity(), decoration, event.getCause() == HangingBreakEvent.RemoveCause.EXPLOSION)) {
            event.setCancelled(true);
        }
    }

    /// 生物造成的爆炸由爆炸模块按爆炸的种类处理。
    private boolean deniesBreak(@Nullable Entity remover, Entity broken, int flag, boolean isExplosion) {
        UUID culprit = Culprit.resolve(remover);
        return culprit != null ? guard.denies(culprit, broken.getLocation(), flag)
                : !isExplosion && Culprit.isMob(remover) && guard.deniesEnvironment(broken.getLocation(), mobAttack);
    }

    @Override
    public void registerNewer(Plugin plugin) {
        NewerEvents.onEntityBreak(plugin, this, (broken, remover, isExplosion) -> deniesBreak(remover, broken, decoration, isExplosion));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onEntityPlace(EntityPlaceEvent event) {
        Player player = event.getPlayer();
        int flag = event.getEntity() instanceof Vehicle ? vehiclePlace : decoration;
        if (player != null && guard.denies(player, event.getEntity().getLocation(), flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onSignChange(SignChangeEvent event) {
        if (guard.denies(event.getPlayer(), event.getBlock(), sign)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onOpenSign(PlayerOpenSignEvent event) {
        // 刚放下告示牌时的编辑由放置检查负责。
        if (event.getCause() == PlayerOpenSignEvent.Cause.INTERACT
                && guard.denies(event.getPlayer(), event.getSign().getBlock(), sign)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onIgnite(BlockIgniteEvent event) {
        // 没有责任人的起火（蔓延、熔岩、闪电）由流体与生长模块处理。
        UUID culprit = event.getPlayer() != null ? event.getPlayer().getUniqueId() : Culprit.resolve(event.getIgnitingEntity());
        if (culprit != null && guard.denies(culprit, event.getBlock(), ignite)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTntPrime(TNTPrimeEvent event) {
        UUID culprit = Culprit.resolve(event.getPrimingEntity());
        if (culprit != null && guard.denies(culprit, event.getBlock(), breaking)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFertilize(BlockFertilizeEvent event) {
        Player player = event.getPlayer();
        if (player != null && guard.denies(player, event.getBlock(), bonemeal)) {
            event.setCancelled(true);
            return;
        }
        // 长出来的方块不能越过边界；发射器使用骨粉时没有玩家。
        Guard.Boundary boundary = guard.crossing(event.getBlock());
        event.getBlocks().removeIf(state -> boundary.denies(state.getBlock(), crossGrowth)
                || player != null && boundary.denies(state.getBlock(), player.getUniqueId(), place));
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHarvest(PlayerHarvestBlockEvent event) {
        if (guard.denies(event.getPlayer(), event.getHarvestedBlock(), harvest)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onShearBlock(PlayerShearBlockEvent event) {
        if (guard.denies(event.getPlayer(), event.getBlock(), Tag.BEEHIVES.isTagged(event.getBlock().getType()) ? honey : harvest)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFlowerPot(PlayerFlowerPotManipulateEvent event) {
        if (guard.denies(event.getPlayer(), event.getFlowerpot(), decoration)) {
            event.setCancelled(true);
        }
    }

    // ———————————————————————— 踩踏与实体改变方块 ————————————————————————

    private static boolean isFragile(Block block) {
        return block.getType() == Material.FARMLAND || block.getType() == Material.TURTLE_EGG;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onTrample(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() == Action.PHYSICAL && block != null && isFragile(block)
                && guard.denies(event.getPlayer(), block, trample)) {
            event.setCancelled(true);
        }
    }

    /// 玩家骑着的生物踩踏。没有骑手的生物由生成与破坏模块处理。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onMountTrample(EntityInteractEvent event) {
        UUID culprit = Culprit.resolve(event.getEntity());
        if (culprit != null && isFragile(event.getBlock()) && guard.denies(culprit, event.getBlock(), trample)) {
            event.setCancelled(true);
        }
    }

    /// 玩家或玩家的投射物、载具改变方块，例如箭射落紫颂花、船撞碎睡莲、用水瓶把泥土变成泥巴。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onChangeBlock(EntityChangeBlockEvent event) {
        Entity entity = event.getEntity();
        UUID culprit = Culprit.resolve(entity);
        if (culprit == null) { return; }
        Block block = event.getBlock();
        Material from = block.getType();
        Material to = event.getTo();
        boolean denied = switch (ActionPolicy.change(from.isAir(), to.isAir(), from == to,
                from == Material.FARMLAND && to == Material.DIRT)) {
            case TRAMPLE -> guard.denies(culprit, block, trample);
            case PLACE -> guard.denies(culprit, block, place);
            case BREAK, UPDATE -> guard.denies(culprit, block, breaking);
            case REPLACE -> guard.denies(culprit, block, breaking) || guard.denies(culprit, block, place);
        };
        if (denied) { event.setCancelled(true); }
    }
}
