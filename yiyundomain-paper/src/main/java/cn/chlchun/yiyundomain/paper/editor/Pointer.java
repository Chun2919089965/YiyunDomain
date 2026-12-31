/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.Ray;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;

/// 准星指着什么。
public final class Pointer {

    private static final int STEP = 8;

    private Pointer() {
    }

    /// 视线和它能看到多远。
    ///
    /// @param length 到指着的方块为止；没有指着方块时是能看的最远距离
    record Sight(Ray ray, double length) {
        int region(DomainShape shape) {
            int inside = 0;
            int nearest = 0;
            double limit = length + 0.01;
            for (RegionView part : shape.regions()) {
                double distance = ray.distance(part.bounds(), shape.flat());
                if (distance == 0) {
                    inside = part.id();
                } else if (distance < limit) {
                    nearest = part.id();
                    limit = distance;
                }
            }
            return nearest == 0 ? inside : nearest;
        }

        /// 视线经过的范围。
        Cuboid reach() {
            return Cuboid.ofCorners(floor(ray.x()), floor(ray.y()), floor(ray.z()), floor(ray.x() + ray.dx() * length),
                    floor(ray.y() + ray.dy() * length), floor(ray.z() + ray.dz() * length)).expand(1, 1);
        }

        private static int floor(double at) {
            return (int) Math.floor(at);
        }
    }

    static Sight sight(Player player, int range) {
        RayTraceResult hit = trace(player, range);
        Location eye = player.getEyeLocation();
        return new Sight(ray(eye), hit == null ? range : hit.getHitPosition().distance(eye.toVector()));
    }

    static int region(Player player, int range, DomainShape shape) {
        RayTraceResult hit = trace(player, range);
        Block block = hit == null ? null : hit.getHitBlock();
        if (block != null) {
            var pointed = shape.at(block.getX(), block.getY(), block.getZ());
            if (pointed.isPresent()) { return pointed.get().id(); }
        }
        Location eye = player.getEyeLocation();
        return new Sight(ray(eye), hit == null ? range : hit.getHitPosition().distance(eye.toVector())).region(shape);
    }

    /// 准星指着的方块；太远、指向天空时为空。
    static @Nullable Block block(Player player, int range) {
        RayTraceResult hit = trace(player, range);
        return hit == null ? null : hit.getHitBlock();
    }

    /// 只看已经加载的区块，每 2 tick 调用一次也不会触发加载。
    private static @Nullable RayTraceResult trace(Player player, int range) {
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection();
        World world = eye.getWorld();
        int reach = 0;
        while (reach < range) {
            int next = Math.min(range, reach + STEP);
            int x = (int) Math.floor(eye.getX() + direction.getX() * next) >> 4;
            int z = (int) Math.floor(eye.getZ() + direction.getZ() * next) >> 4;
            if (!world.isChunkLoaded(x, z)) {
                break;
            }
            reach = next;
        }
        return reach == 0 ? null : player.rayTraceBlocks(reach, FluidCollisionMode.NEVER);
    }

    /// 准星指着草稿的哪个面。
    public static @Nullable Face face(Player player, EditSession session, boolean flat) {
        if (!player.getWorld().getUID().equals(session.world())) {
            return null;
        }
        return ray(player.getEyeLocation()).face(session.draft(), flat);
    }

    /// 滚轮推的是哪个面：还在滚的时候是刚才那一个，准星滑出去了也不断。
    static @Nullable Face gripped(Player player, EditorState state, EditSession active, long now, boolean flat) {
        Face aimed = face(player, active, flat);
        EditorState.Grip grip = state.grip;
        if (grip == null || grip.session() != active || !state.wheel.isTurning(now)
                || flat && (grip.face() == Face.UP || grip.face() == Face.DOWN)) {
            return aimed;
        }
        Location eye = player.getEyeLocation();
        return aimed == null || grip.isSteady(eye.getYaw(), eye.getPitch()) ? grip.face() : aimed;
    }

    private static Ray ray(Location eye) {
        Vector direction = eye.getDirection();
        return new Ray(eye.getX(), eye.getY(), eye.getZ(), direction.getX(), direction.getY(), direction.getZ());
    }
}
