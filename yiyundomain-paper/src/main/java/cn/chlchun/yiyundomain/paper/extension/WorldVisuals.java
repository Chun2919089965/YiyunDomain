/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.extension;

import cn.chlchun.yiyundomain.api.DomainVisuals;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.ItemSource;
import com.destroystokyo.paper.event.player.PlayerUseUnknownEntityEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.jspecify.annotations.Nullable;

/// [DomainVisuals] 的实现：每组图形对每个看得见的玩家各有一份 [Overlay]，只在玩家自己的线程上更新。
public final class WorldVisuals implements DomainVisuals, Listener {

    private static final double MAX_RADIUS = 128;

    private final YiyunDomainPlatform platform;
    private final Set<Handle> handles = ConcurrentHashMap.newKeySet();

    WorldVisuals(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    private final class Handle implements Visual {

        final UUID world;
        /// 只给这名玩家看；为空表示按距离。
        final @Nullable UUID viewer;
        final double x;
        final double y;
        final double z;
        final double radius;
        final BiConsumer<UUID, String> clicked;
        final Map<UUID, Overlay> overlays = new ConcurrentHashMap<>();
        volatile VisualGeometry geometry;
        volatile boolean closed;

        Handle(UUID world, @Nullable UUID viewer, double x, double y, double z, double radius, List<Shape> shapes,
               BiConsumer<UUID, String> clicked) {
            this.world = world;
            this.viewer = viewer;
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
            this.geometry = VisualGeometry.compile(shapes);
            this.clicked = clicked;
        }

        boolean isVisibleTo(Player player) {
            if (closed || !player.getWorld().getUID().equals(world)) {
                return false;
            }
            if (viewer != null) {
                return viewer.equals(player.getUniqueId());
            }
            Location at = player.getLocation();
            double dx = at.getX() - x;
            double dy = at.getY() - y;
            double dz = at.getZ() - z;
            return dx * dx + dy * dy + dz * dz <= radius * radius;
        }

        void refresh(Player player) {
            if (isVisibleTo(player)) {
                var session = platform.sessions().find(player.getUniqueId());
                if (session == null) { return; }
                Overlay overlay = overlays.computeIfAbsent(player.getUniqueId(), ignored -> {
                    Overlay created = platform.sessions().overlay(player);
                    created.monitor(platform.borders().stats());
                    return created;
                });
                platform.borders().showVisual(session, overlay, elements(player, geometry));
            } else {
                Overlay old = overlays.remove(player.getUniqueId());
                if (old != null) {
                    old.clear();
                }
            }
        }

        private void refreshSoon() {
            if (!platform.plugin().isEnabled()) { return; }
            if (viewer != null) {
                Player player = Bukkit.getPlayer(viewer);
                if (player != null) {
                    platform.schedulers().entity(player, () -> refresh(player));
                }
                return;
            }
            Bukkit.getOnlinePlayers().forEach(player -> platform.schedulers().entity(player, () -> refresh(player)));
        }

        @Override
        public synchronized void update(List<Shape> next) {
            if (closed) { throw new IllegalStateException("图形已经关闭"); }
            if (geometry.shapes().equals(next)) { return; }
            geometry = VisualGeometry.compile(next);
            refreshSoon();
        }

        @Override
        public synchronized void close() {
            if (closed) { return; }
            closed = true;
            handles.remove(this);
            if (platform.plugin().isEnabled()) {
                refreshSoon();
            } else {
                overlays.clear();
            }
        }
    }

    private Visual add(Handle handle) {
        handles.add(handle);
        handle.refreshSoon();
        return handle;
    }

    void stop() {
        handles.forEach(handle -> {
            handle.closed = true;
            handle.overlays.clear();
        });
        handles.clear();
    }

    @Override
    public Visual show(UUID player, UUID world, List<Shape> shapes, Consumer<String> clicked) {
        return add(new Handle(world, player, 0, 0, 0, 0, shapes, (_, id) -> clicked.accept(id)));
    }

    @Override
    public Visual showNear(UUID world, double x, double y, double z, double radius, List<Shape> shapes, BiConsumer<UUID, String> clicked) {
        if (!(radius > 0 && radius <= MAX_RADIUS)) {
            throw new IllegalArgumentException("可见距离必须在 0 到 " + MAX_RADIUS + " 之间: " + radius);
        }
        return add(new Handle(world, null, x, y, z, radius, shapes, clicked));
    }

    /// 每秒一次，处理走近、走远和换世界。在玩家线程上调用。
    public void refresh(Player player) {
        if (!handles.isEmpty()) {
            handles.forEach(handle -> handle.refresh(player));
        }
    }

    private List<Overlay.Element> elements(Player player, VisualGeometry geometry) {
        if (geometry.personalized().isEmpty()) { return geometry.fixed(); }
        List<Overlay.Element> out = new ArrayList<>(geometry.fixed());
        for (Shape shape : geometry.personalized()) {
            switch (shape) {
                case Shape.Label(double x, double y, double z, String text) ->
                        out.add(new Overlay.Label(x, y, z, platform.messages().render(player, Component.translatable(text))));
                case Shape.ItemModel(double x, double y, double z, String item, float scale) -> {
                    ItemSource source = ItemSource.parse(item);
                    if (source != null) {
                        out.add(new Overlay.Model(x, y, z, source.create(platform.craftEngine().items(player)), scale));
                    }
                }
                default -> throw new IllegalStateException("非个性化图形: " + shape);
            }
        }
        return out;
    }

    @EventHandler
    void onUse(PlayerUseUnknownEntityEvent event) {
        if (event.isAttack() || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        for (Handle handle : handles) {
            Overlay overlay = handle.overlays.get(player.getUniqueId());
            String tag = overlay == null ? null : overlay.tag(event.getEntityId());
            // 一次点击会产生两个事件（对实体、对实体上的点）。
            if (tag != null) {
                if (platform.sessions().of(player).tryUse("visual", 200)) {
                    try {
                        handle.clicked.accept(player.getUniqueId(), tag);
                    } catch (RuntimeException | LinkageError e) {
                        platform.plugin().getSLF4JLogger().error("附属插件的点击处理出错", e);
                    }
                }
                return;
            }
        }
    }

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        UUID player = event.getPlayer().getUniqueId();
        handles.removeIf(handle -> {
            handle.overlays.remove(player);
            if (!player.equals(handle.viewer)) { return false; }
            handle.closed = true;
            return true;
        });
    }
}
