/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.nms;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/// 图形变化时，把不再需要的长方体改成新的，而不是删掉再生成。
///
/// 客户端要等下一次刷新才画新生成的实体，删掉重来会空一下，看上去就是闪烁。
public final class Reuse {

    /// 比这更远的不滑过去，直接换到新位置，免得线在眼前乱飞。
    private static final double SMOOTH_DISTANCE = 24;
    /// 图形太多时不再两两比较。
    private static final int MAX_PAIRS = 40_000;

    private Reuse() {
    }

    public enum Anchor { KEEP, SWAP, REBUILD }

    public static Anchor anchor(boolean sameWorld, double distanceSquared) {
        if (!sameWorld || distanceSquared > 48.0 * 48.0) {
            return Anchor.REBUILD;
        }
        return distanceSquared > 24.0 * 24.0 ? Anchor.SWAP : Anchor.KEEP;
    }

    /// @param smooth 从原来的位置平滑地移过去；否则直接换过去
    public record Change(Overlay.Box from, Overlay.Box to, boolean smooth) {
    }

    /// 每个旧的、每个新的最多用一次，先配最接近的。剩下的由调用方删除或新建。
    public static List<Change> match(Collection<Overlay.Box> stale, Collection<Overlay.Box> fresh) {
        List<Overlay.Box> old = new ArrayList<>(stale);
        List<Overlay.Box> wanted = new ArrayList<>(fresh);
        List<Change> changes = new ArrayList<>(Math.min(old.size(), wanted.size()));
        if ((long) old.size() * wanted.size() > MAX_PAIRS) {
            for (int i = 0; i < Math.min(old.size(), wanted.size()); i++) {
                changes.add(new Change(old.get(i), wanted.get(i), false));
            }
            return changes;
        }
        record Pair(int old, int wanted, double cost) {
        }
        List<Pair> pairs = new ArrayList<>(old.size() * wanted.size());
        for (int i = 0; i < old.size(); i++) {
            for (int j = 0; j < wanted.size(); j++) {
                pairs.add(new Pair(i, j, cost(old.get(i), wanted.get(j))));
            }
        }
        pairs.sort(Comparator.comparingDouble(Pair::cost));
        boolean[] usedOld = new boolean[old.size()];
        boolean[] usedWanted = new boolean[wanted.size()];
        for (Pair pair : pairs) {
            if (!usedOld[pair.old] && !usedWanted[pair.wanted]) {
                usedOld[pair.old] = true;
                usedWanted[pair.wanted] = true;
                Overlay.Box a = old.get(pair.old);
                Overlay.Box b = wanted.get(pair.wanted);
                changes.add(new Change(a, b, looksLike(a, b) && axis(a) == axis(b) && distance(a, b) <= SMOOTH_DISTANCE));
            }
        }
        return changes;
    }

    private static double cost(Overlay.Box a, Overlay.Box b) {
        return distance(a, b) + (looksLike(a, b) ? 0 : 4) + (axis(a) == axis(b) ? 0 : 64);
    }

    private static boolean looksLike(Overlay.Box a, Overlay.Box b) {
        return a.material() == b.material() && a.color() == b.color();
    }

    /// 两端各移动了多远。
    private static double distance(Overlay.Box a, Overlay.Box b) {
        return Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z())
                + Math.abs(a.x() + a.sizeX() - b.x() - b.sizeX()) + Math.abs(a.y() + a.sizeY() - b.y() - b.sizeY())
                + Math.abs(a.z() + a.sizeZ() - b.z() - b.sizeZ());
    }

    /// 最长的方向。
    private static int axis(Overlay.Box box) {
        return box.sizeX() >= box.sizeY() && box.sizeX() >= box.sizeZ() ? 0 : box.sizeY() >= box.sizeZ() ? 1 : 2;
    }
}
