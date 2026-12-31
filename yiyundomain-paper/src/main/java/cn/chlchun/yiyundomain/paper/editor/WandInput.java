/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.button;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.ui.page.CreatePage;
import cn.chlchun.yiyundomain.paper.ui.page.EditPage;
import cn.chlchun.yiyundomain.paper.ui.page.ManagePage;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 处理圈地工具的选点、推拉、撤销和菜单导航：
///
/// - 左键第一个角，右键第二个角，随时可以重新点，另一个角不动；
/// - 潜行 + 滚轮推拉准星指着的面；开始圈地之后，潜行时快捷栏是锁住的，松开才能换物品；
/// - 潜行 + 右键：有草稿时确认，没有时打开脚下的、或者视线最先碰到的领地；
/// - 潜行 + Q 撤销，没有改动时回到刚才的页面，直接按 Q 照常丢弃。
public final class WandInput implements Listener {

    /// 一次点击可能产生多个事件（对方块使用、对空气使用、挥手），这段时间内只处理第一个。
    private static final long INPUT_DEBOUNCE_MILLIS = 120;
    /// 按住右键时客户端每 200 毫秒重复一次，只算一下。
    private static final long HELD_MILLIS = 300;
    /// 刚撤销完的这段时间里不回到页面。
    private static final long UNDO_MILLIS = 400;

    /// 指着的方块就在领地边上时，边界和方块的面重合，算作碰到了。
    private static final double SURFACE = 0.01;

    private final YiyunDomainPlatform platform;
    private final EditRules rules;

    WandInput(YiyunDomainPlatform platform, EditRules rules) {
        this.platform = platform;
        this.rules = rules;
    }

    private @Nullable PlayerSession wandHolder(Player player) {
        PlayerSession session = platform.sessions().of(player);
        return platform.wand().isHeldBy(player, session) ? session : null;
    }

    private static boolean debounce(EditorState state) {
        long now = System.currentTimeMillis();
        if (now - state.lastInput < INPUT_DEBOUNCE_MILLIS) {
            return false;
        }
        state.lastInput = now;
        return true;
    }

    private static boolean pressed(EditorState state) {
        long now = System.currentTimeMillis();
        boolean held = now - state.lastRight < HELD_MILLIS;
        state.lastRight = now;
        return !held && debounce(state);
    }

    /// 在保护检查之前处理：拿着它时不会与方块交互，也不会破坏方块。
    @EventHandler(priority = EventPriority.LOWEST)
    void onInteract(PlayerInteractEvent event) {
        PlayerSession session = wandHolder(event.getPlayer());
        if (session == null || event.getAction() == Action.PHYSICAL) {
            return;
        }
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (event.getAction().isLeftClick()) {
            if (debounce(session.editor())) {
                corner(event.getPlayer(), session.editor(), clicked, true);
            }
        } else if (pressed(session.editor())) {
            rightClick(event.getPlayer(), session.editor(), clicked);
        }
    }

    /// 26.1 起右键实体只触发子类事件，父类的监听器收不到。
    @EventHandler(priority = EventPriority.LOWEST)
    void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        onInteractEntity(event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onInteractEntity(PlayerInteractEntityEvent event) {
        PlayerSession session = wandHolder(event.getPlayer());
        if (session != null) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND && pressed(session.editor())) {
                rightClick(event.getPlayer(), session.editor(), null);
            }
        }
    }

    /// 潜行 + Q 退回上一步；直接按 Q 就是平常的丢弃。
    @EventHandler(priority = EventPriority.LOWEST)
    void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (!player.isSneaking() || !platform.wand().is(event.getItemDrop().getItemStack())) { return; }
        EditorState state = platform.sessions().of(player).editor();
        if (!player.hasPermission(Permissions.CREATE) && state.active() == null && state.visibleRegions() == null) { return; }
        event.setCancelled(true);
        // 丢弃时客户端还会挥一下手，不能当成左键。
        state.lastInput = System.currentTimeMillis();
        undo(player, state);
    }

    /// 潜行时滚轮推拉准星指着的面。点了角之后快捷栏一直锁着，滚轮、数字键都不会换成别的物品；
    /// 松开潜行时滚轮多半还没有停，再锁一小会儿。什么都没选时照常切换。
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    void onScroll(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        ItemStack previous = player.getInventory().getItem(event.getPreviousSlot());
        EditorState state = platform.sessions().of(player).editor();
        if (event.getPreviousSlot() == event.getNewSlot() || previous == null || !platform.wand().is(previous)
                || state.previewing() || !state.isBusy(player.getWorld().getUID())) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!player.isSneaking()) {
            event.setCancelled(state.wheel.isTurning(now));
            return;
        }
        event.setCancelled(true);
        EditSession active = state.active();
        // 要在记下这一次滚动之前看：隔了一阵再滚，就重新看准星指着哪里。
        Face face = active == null ? null : Pointer.gripped(player, state, active, now, state.flat(platform.service()));
        // 向上滚把面往外推。
        int blocks = state.wheel.turn(now, event.getPreviousSlot(), event.getNewSlot());
        if (blocks == 0 || active == null) {
            state.notice(text("wand.locked"));
        } else if (face == null) {
            state.notice(text("wand.no_face"));
        } else {
            Location eye = player.getEyeLocation();
            if (state.grip == null || state.grip.session() != active || state.grip.face() != face) {
                state.grip = new EditorState.Grip(active, face, eye.getYaw(), eye.getPitch());
            }
            platform.editor().modify(player, (session, limits) -> session.push(face, blocks, limits));
        }
    }

    private void undo(Player player, EditorState state) {
        boolean pressedAgain = state.lastInput - state.lastUndo > UNDO_MILLIS;
        state.lastUndo = state.lastInput;
        switch (state.undoAction()) {
            case STEP -> state.active().undo();
            case REGION_STEP -> {
                state.regions.undo();
                state.rendered = null;
            }
            case BACK -> {
                if (pressedAgain) { back(player, state); }
                return;
            }
            case CLEAR -> {
                state.clearSelection();
                state.notice(text("wand.cleared"));
                return;
            }
            case EMPTY -> {
                state.notice(text("edit.undo_empty"));
                return;
            }
        }
        state.notice(text(state.undoAction() == EditorState.UndoAction.BACK ? "edit.undo_back" : "edit.undo"));
    }

    private void back(Player player, EditorState state) {
        if (state.resumeKept()) { return; }
        if (state.floorParent != null || state.previewing()) {
            state.returnToPage();
        } else if (state.regions != null && state.regions.operation() == RegionDraft.Operation.RESIZE) {
            platform.editor().showRegions(player, state, state.regions);
        } else if (state.regions != null && state.edit == null && state.requested == null) {
            if (state.pending == null && state.selection == null) {
                platform.editor().acceptRegion(player, false);
            } else {
                platform.editor().showRegions(player, state, state.regions);
            }
        } else if (!state.goBack()) {
            platform.ui().open(player, state.edit != null ? new EditPage() : new CreatePage());
        }
    }

    private void rightClick(Player player, EditorState state, @Nullable Block clicked) {
        if (player.isSneaking() && state.resumeKept()) { return; }
        if (!player.isSneaking()) {
            corner(player, state, clicked, false);
        } else if (state.floorParent != null || state.previewing()
                || state.regions != null && state.regions.operation() == RegionDraft.Operation.RESIZE) {
            back(player, state);
        } else if (state.isRequested(state.selection) && state.edit == null) {
            if (!state.goBack()) { platform.editor().panel(player); }
        } else if (state.regions != null && state.edit == null) {
            platform.editor().acceptRegion(player, true);
        } else if (state.active() != null) {
            back(player, state);
        } else {
            Domain domain = lookedAt(player);
            if (domain != null) {
                platform.ui().open(player, new ManagePage(domain.id()));
            } else if (player.hasPermission(Permissions.CREATE)) {
                platform.ui().open(player, new CreatePage());
            } else {
                platform.messages().send(player, "info.wilderness");
            }
        }
    }

    /// 点一个角。两个角都有了就成为选区，之后再点只移动那一个角。
    ///
    /// @param clicked 客户端报告的方块；点的是空气或实体时为空，按准星计算
    private void corner(Player player, EditorState state, @Nullable Block clicked, boolean first) {
        if (state.floorParent != null) { return; }
        if (state.previewing()) {
            if (!state.previewCurrent(player.getWorld().getUID(), platform.snapshot())) {
                state.returnToPage();
                return;
            }
            int target = state.lockedRegion();
            if (target == 0) {
                target = Pointer.region(player, platform.settings().main().claim().tool().range(), state.visibleRegions().shape());
            }
            if (target == 0) { state.notice(text("wand.pick.aim")); }
            else { state.pickRegion(target, first); }
            return;
        }
        if (!rules.canSelect(state, player.getWorld().getUID())) {
            state.notice(text(state.regions != null && state.regions.operation() == null ? "wand.regions_resume" : "network.on_site"));
            return;
        }
        if (state.edit != null) {
            // 正在调整一块领地：点来点去不会改它。
            state.notice(text("wand.editing"));
            return;
        }
        // 点击可能比转动视角的数据包先到，能用客户端报告的方块就不自己算。
        Block block = clicked != null ? clicked : Pointer.block(player, platform.settings().main().claim().tool().range());
        if (block == null) {
            state.notice(text("wand.no_target"));
            return;
        }
        World world = block.getWorld();
        EditorState.Corner corner = new EditorState.Corner(world.getUID(), block.getX(), block.getY(), block.getZ());
        Cuboid at = corner.to(corner);
        EditSession selection = state.selection;
        if (selection != null && (!selection.world().equals(world.getUID())
                || selection.draft().horizontalGap(at) > platform.settings().main().claim().tool().range())) {
            if (state.isRequested(selection) || state.isFromPage(selection)
                    || state.regions != null && state.regions.operation() == RegionDraft.Operation.RESIZE) {
                state.notice(text("wand.far"));
                return;
            }
            // 走远后再点，是想在别处重新选一块地，不是把原来的选区拉过来。
            state.clearSelection();
            selection = null;
        }
        EditSession.Column column = clickedBox -> rules.column(player, world, clickedBox);
        if (selection != null) {
            selection.corner(first, corner.x(), corner.y(), corner.z(), column);
            state.notice(message(first, corner));
            state.touch();
            return;
        }
        EditorState.Pending other = state.pending;
        if (other == null || other.first() == first || !other.corner().world().equals(corner.world())) {
            state.pending = new EditorState.Pending(corner, first);
            state.aim = corner;
            state.notice(message(first, corner));
            return;
        }
        EditorState.Corner a = first ? corner : other.corner();
        EditorState.Corner b = first ? other.corner() : corner;
        state.clearSelection();
        state.selection = EditSession.corners(world.getUID(), a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), column);
        state.touch();
        if (state.regions != null) { platform.messages().send(player, "wand.regions_apply"); }
        else { platform.messages().send(player, text("wand.selected").append(Component.space()).append(button("button.create", "/yd create"))); }
    }

    private static Component message(boolean first, EditorState.Corner corner) {
        return text(first ? "wand.corner.first" : "wand.corner.second",
                arg("position", corner.x() + ", " + corner.y() + ", " + corner.z()));
    }

    /// 站在领地里就是脚下这块；站在外面时，是视线最先碰到的那块，不会隔着它指到后面的领地。
    private @Nullable Domain lookedAt(Player player) {
        DomainSnapshot snapshot = platform.snapshot();
        UUID world = player.getWorld().getUID();
        Location feet = player.getLocation();
        Domain here = snapshot.at(world, feet.getBlockX(), feet.getBlockY(), feet.getBlockZ());
        if (here != null) {
            return here;
        }
        Pointer.Sight sight = Pointer.sight(player, platform.settings().main().claim().tool().range());
        Domain first = null;
        double nearest = sight.length() + SURFACE;
        for (Domain domain : snapshot.intersecting(world, sight.reach())) {
            // 从外面看总是先碰到顶层领地，和它的边贴着的子领地不算。
            double distance = domain.isTopLevel() ? domain.shape().regions().stream()
                    .mapToDouble(part -> sight.ray().distance(part.bounds(), domain.isFlat())).min().orElseThrow() : Double.POSITIVE_INFINITY;
            if (distance <= nearest) {
                nearest = distance;
                first = domain;
            }
        }
        return first;
    }
}
