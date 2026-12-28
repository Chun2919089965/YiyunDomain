/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import cn.chlchun.yiyundomain.paper.config.Interactions;
import cn.chlchun.yiyundomain.paper.craftengine.CraftEngineRules.Need;
import cn.chlchun.yiyundomain.paper.protection.Culprit;
import cn.chlchun.yiyundomain.paper.protection.Guard;
import io.papermc.paper.event.entity.EntityInsideBlockEvent;
import java.util.List;
import java.util.UUID;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockAttemptPlaceEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockBreakEvent;
import net.momirealms.craftengine.bukkit.api.event.CustomBlockInteractEvent;
import net.momirealms.craftengine.bukkit.api.event.FurnitureAttemptPlaceEvent;
import net.momirealms.craftengine.bukkit.api.event.FurnitureHitEvent;
import net.momirealms.craftengine.bukkit.api.event.FurnitureInteractEvent;
import net.momirealms.craftengine.bukkit.block.behavior.PressurePlateBlockBehavior;
import net.momirealms.craftengine.bukkit.plugin.user.BukkitServerPlayer;
import net.momirealms.craftengine.bukkit.util.EventUtils;
import net.momirealms.craftengine.bukkit.util.InteractUtils;
import net.momirealms.craftengine.bukkit.util.DirectionUtils;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.util.Direction;
import net.momirealms.craftengine.core.world.BlockHitResult;
import net.momirealms.craftengine.core.world.BlockPos;
import net.momirealms.craftengine.core.world.Vec3d;
import net.momirealms.craftengine.libraries.antigrieflib.AntiGriefCompatibility;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

/// 保护 CraftEngine 的家具、自定义方块和自定义物品：在它的事件里拦截，并回答它的询问。需要什么权限由 [CraftEngineRules] 决定。
///
/// 自定义方块的放置、破坏、爆炸会触发原版事件，由其他保护模块处理。CraftEngine 不为 OP 询问 [#provider]，
/// 所以凡是它会问的，这里在事件里也检查一遍，否则没有开启绕过模式的 OP 不受限制，和其他保护模块不一致。
final class CraftEngineProtection implements Listener {

    private final Guard guard;
    private final CraftEngineRules rules;
    /// 刚刚检查过的能放东西的家具：接着打开它时 CraftEngine 只给出位置，看不出是哪个家具。
    /// 询问和点击在同一次调用里，所以按线程保存，只对同一刻的同一个玩家有效。
    private final ThreadLocal<@Nullable Click> opened = new ThreadLocal<>();

    private record Click(UUID player, int tick) {
    }

    CraftEngineProtection(Guard guard, CraftEngineRules rules) {
        this.guard = guard;
        this.rules = rules;
    }

    private boolean denies(Player player, List<Need> needs) {
        return needs.stream().anyMatch(need -> guard.denies(player, need.at(), need.flag()));
    }

    /// CraftEngine 不为这些玩家询问 provider。
    private static boolean isTrusted(Player player) {
        return player.isOp() || player.hasPermission("craftengine.antigrief.bypass");
    }

    // ———————————————————————— 点击方块和家具 ————————————————————————

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBlock(CustomBlockInteractEvent event) {
        Player player = event.getPlayer();
        BukkitServerPlayer user = BukkitAdaptor.adapt(player);
        if (user != null && denies(player, rules.click(user, event.blockState(), event.bukkitBlock(), event.hand(),
                event.action() == CustomBlockInteractEvent.Action.RIGHT_CLICK, isTrusted(player)))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onFurniture(FurnitureInteractEvent event) {
        Player player = event.getPlayer();
        BukkitServerPlayer user = BukkitAdaptor.adapt(player);
        if (user == null) {
            return;
        }
        if (denies(player, rules.click(user, event.furniture(), event.hand(), event.hitBox()))) {
            event.setCancelled(true);
        } else if (rules.holdsItems(event.furniture().config)) {
            opened.set(new Click(player.getUniqueId(), user.gameTicks()));
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onHit(FurnitureHitEvent event) {
        if (guard.denies(event.getPlayer(), event.furniture().location(), rules.asked(Flag.BREAK, (ImmutableBlockState) null))) {
            event.setCancelled(true);
        }
    }

    // ———————————————————————— 放置 ————————————————————————

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPlaceFurniture(FurnitureAttemptPlaceEvent event) {
        if (denies(event.getPlayer(), rules.place(event.variant(), event.location()))) {
            event.setCancelled(true);
        }
    }

    /// 门、多格高的方块：上面几格是放下之后才补上的，没有自己的事件。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPlaceBlock(CustomBlockAttemptPlaceEvent event) {
        if (denies(event.getPlayer(), rules.place(event.blockState(), event.location()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onBreakBlock(CustomBlockBreakEvent event) {
        if (rules.deniesOtherHalf(event.getPlayer(), event.blockState(), event.location())) {
            event.setCancelled(true);
        }
    }

    // ———————————————————————— 使用物品 ————————————————————————

    /// 对着空气点击的事件一开始就是取消状态，所以不能跳过取消的。
    @EventHandler(priority = EventPriority.LOW)
    void onUseItem(PlayerInteractEvent event) {
        Action action = event.getAction();
        EquipmentSlot slot = event.getHand();
        Block block = event.getClickedBlock();
        if (event.getItem() == null || slot == null || action == Action.PHYSICAL || block != null && event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        Player player = event.getPlayer();
        BukkitServerPlayer user = BukkitAdaptor.adapt(player);
        if (user == null) {
            return;
        }
        InteractionHand hand = hand(slot);
        if (denies(player, rules.use(user, hand, action.isRightClick(), block, null, block == null ? player.getLocation() : block.getLocation()))
                && !(action == Action.RIGHT_CLICK_BLOCK && opensBlock(event, user, block, hand))) {
            if (block == null) {
                // 对着空气使用时 CraftEngine 不看事件有没有取消；它会跳过这一刻已经点过实体的那只手。
                user.updateLastInteractEntityTick(hand);
            }
            event.setCancelled(true);
        }
    }

    /// 点的是能打开的原版方块（箱子、门……）：这时 CraftEngine 不执行物品的动作。
    private static boolean opensBlock(PlayerInteractEvent event, BukkitServerPlayer user, Block block, InteractionHand hand) {
        Location point = EventUtils.getInteractionPoint(event);
        if (point == null || user.isSecondaryUseActive()) {
            return false;
        }
        Direction face = DirectionUtils.toDirection(event.getBlockFace());
        BlockHitResult hit = new BlockHitResult(new Vec3d(point.getX(), point.getY(), point.getZ()), face,
                new BlockPos(block.getX(), block.getY(), block.getZ()), false);
        return InteractUtils.isInteractable(event.getPlayer(), block.getBlockData(), hit, user.getItemInHand(hand));
    }

    /// 26.1 起，右键实体只触发这个子类事件。它有自己的监听器列表，监听父类收不到。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onUseItemAt(PlayerInteractAtEntityEvent event) {
        onUseItem(event);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onUseItem(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        Entity entity = event.getRightClicked();
        BukkitServerPlayer user = BukkitAdaptor.adapt(player);
        InteractionHand hand = hand(event.getHand());
        // 物品本来就能对这个生物使用时，CraftEngine 不执行配置的动作。
        if (user != null && !user.getItemInHand(hand).isEmpty()
                && !InteractUtils.isEntityInteractable(player, entity, user.getItemInHand(hand))
                && denies(player, rules.use(user, hand, true, null, entity, entity.getLocation()))) {
            event.setCancelled(true);
        }
    }

    private static InteractionHand hand(EquipmentSlot slot) {
        return slot == EquipmentSlot.OFF_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    // ———————————————————————— 压力板 ————————————————————————

    /// 玩家自己、骑着的坐骑、扔的东西、射的箭都算在那个玩家头上。
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    void onPressurePlate(EntityInsideBlockEvent event) {
        UUID culprit = Culprit.trigger(event.getEntity());
        if (culprit != null) {
            ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(event.getBlock());
            if (state != null && CraftEngineRules.is(state.behavior(), PressurePlateBlockBehavior.class)
                    && rules.denies(culprit, event.getBlock(), rules.asked(Flag.USE_PRESSURE_PLATE, state))) {
                event.setCancelled(true);
            }
        }
    }

    // ———————————————————————— CraftEngine 的询问 ————————————————————————

    AntiGriefCompatibility provider() {
        return new AntiGriefCompatibility() {
            @Override
            public void init() {
            }

            @Override
            public Plugin plugin() {
                return guard.platform().plugin();
            }

            @Override
            public <T> boolean test(Player player, Flag<T> flag, T target) {
                return switch (target) {
                    case Location at -> allows(player, flag, at);
                    case Entity entity -> !guard.denies(player, entity.getLocation(), rules.asked(flag, entity));
                    case null, default -> true;
                };
            }
        };
    }

    private boolean allows(Player player, Flag<?> asked, Location at) {
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(at.getBlock());
        if (state == null && asked == Flag.OPEN_CONTAINER && hasJustOpened(player)) {
            return true;
        }
        int flag = rules.asked(asked, state);
        return flag == Interactions.NONE || !guard.denies(player, at, flag);
    }

    private boolean hasJustOpened(Player player) {
        Click last = opened.get();
        BukkitServerPlayer user = BukkitAdaptor.adapt(player);
        return last != null && user != null && last.player().equals(player.getUniqueId()) && last.tick() == user.gameTicks();
    }
}
