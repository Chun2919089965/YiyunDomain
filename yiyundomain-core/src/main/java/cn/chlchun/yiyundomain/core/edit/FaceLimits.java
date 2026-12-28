/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.edit;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 计算一个面最远能推到哪里。
///
/// 每次推拉时针对**当前草稿**计算：推动东面之后，北面能碰到的邻居也可能变化，进入编辑时算好的位置会过期。
/// 只查询这次要扫过的范围，成本是微秒级。
///
/// @param domain 正在编辑的领地；新建选区时为空
/// @param parent 父领地；顶层领地为空
/// @param owner  领地主人，同一主人的顶层领地之间不要求间距
public record FaceLimits(
        DomainSnapshot snapshot,
        UUID world,
        UUID owner,
        @Nullable Domain domain,
        @Nullable Domain parent,
        LimitProfile limits,
        WorldBounds height,
        boolean flat,
        List<EditLimit> extra) {

    public FaceLimits {
        extra = List.copyOf(extra);
    }

    public FaceLimits(DomainSnapshot snapshot, UUID world, UUID owner, @Nullable Domain domain, @Nullable Domain parent,
                      LimitProfile limits, WorldBounds height) {
        this(snapshot, world, owner, domain, parent, limits, height, domain != null && domain.isFlat(), List.of());
    }

    /// 加上附加限制，例如余额。
    public FaceLimits with(List<EditLimit> extra) {
        return new FaceLimits(snapshot, world, owner, domain, parent, limits, height, flat, extra);
    }

    /// 一次推动的结果。
    ///
    /// @param coordinate 面实际能到的坐标
    /// @param stop       没有到达目标时，是什么拦住了它
    public record Reach(int coordinate, @Nullable FaceStop stop) {
    }

    /// 编辑已有领地。
    public static FaceLimits of(DomainSnapshot snapshot, Domain domain, LimitProfile limits, WorldBounds height) {
        Domain parent = domain.parentId() == null ? null : snapshot.domain(domain.parentId());
        return new FaceLimits(snapshot, domain.world(), domain.owner(), domain, parent, limits, height);
    }

    public Cuboid around(Cuboid area, int below, int above) {
        if (flat) { return area.withHeight(height.minY(), height.maxY()); }
        int floor = Math.max(height.minY(), limits.minY());
        int ceiling = Math.min(height.maxY(), limits.maxY());
        if (parent != null && !parent.isFlat()) {
            floor = Math.max(floor, parent.bounds().minY());
            ceiling = Math.min(ceiling, parent.bounds().maxY());
        }
        if (floor > ceiling) { return area; }
        int anchor = Math.clamp(area.minY(), floor, ceiling);
        int bottom = Math.max(floor, anchor - Math.min(below, limits.sizeY().max() - 1));
        int top = Math.min(ceiling, anchor + above);
        int size = Math.clamp(top - bottom + 1, limits.sizeY().min(), limits.sizeY().max());
        top = (int) Math.min(ceiling, (long) bottom + size - 1);
        return area.withHeight((int) Math.max(floor, (long) top - size + 1), top);
    }

    /// 圈地时的高度。
    ///
    /// 三维模式就是点到的高度，太矮时先往上、再往下补到最低要求；
    ///
    /// @param area  点到的方块围成的范围
    /// @param least 三维模式下最少多高
    public Cuboid column(ClaimMode mode, Cuboid area, int least) {
        if (mode == ClaimMode.FLAT && (parent == null || parent.isFlat())) {
            return area.withHeight(height.minY(), height.maxY());
        }
        boolean bounded = parent != null && !parent.isFlat();
        int bottom = bounded ? parent.bounds().minY() : Math.max(height.minY(), limits.minY());
        int top = Math.max(bottom, bounded ? parent.bounds().maxY() : Math.min(height.maxY(), limits.maxY()));
        int maxY = Math.max(area.maxY(), Math.min(top, area.minY() + least - 1));
        int minY = Math.min(area.minY(), Math.max(bottom, maxY - least + 1));
        return area.withHeight(minY, maxY);
    }

    /// 把 `box` 的 `face` 推到 `target`，返回实际能到的位置。
    public Reach reach(Cuboid box, Face face, int target) {
        int current = box.coordinate(face);
        if (target == current) {
            return new Reach(current, null);
        }
        if (flat && face.axis() == Axis.Y) {
            return new Reach(current, new FaceStop.Constraint("yiyundomain", "yiyundomain.failure.claim_dimension"));
        }
        boolean outward = (target > current) == (face.direction() > 0);
        Reach reach = outward ? outward(box, face, current, target) : inward(box, face, target);
        for (EditLimit limit : extra) {
            reach = within(limit, box, face, current, reach, outward);
        }
        return reach;
    }

    /// 在附加限制允许的范围内停住。
    private static Reach within(EditLimit limit, Cuboid box, Face face, int current, Reach reach, boolean outward) {
        FaceStop stop = reach.coordinate() == current ? null : limit.check(box.withFace(face, reach.coordinate()));
        if (stop == null) {
            return reach;
        }
        if (limit.check(box) != null) {
            // 已经不满足（例如余额刚被花掉）：不能更远，但总能往回收。
            return outward ? new Reach(current, stop) : reach;
        }
        int good = current;
        int bad = reach.coordinate();
        while (Math.abs((long) bad - good) > 1) {
            int middle = (int) (((long) good + bad) / 2);
            FaceStop at = limit.check(box.withFace(face, middle));
            if (at == null) {
                good = middle;
            } else {
                bad = middle;
                stop = at;
            }
        }
        return new Reach(good, stop);
    }

    private Reach outward(Cuboid box, Face face, int current, int target) {
        int sign = face.direction();
        Reach reach = new Reach(target, null);
        // 几个限制在同一位置时，先检查的原因优先显示：高度和预算比尺寸上限更具体。
        if (face.axis() == Axis.Y) {
            int bound = sign > 0 ? Math.min(height.maxY(), limits.maxY()) : Math.max(height.minY(), limits.minY());
            reach = nearer(reach, sign, sign > 0 ? Math.max(bound, current) : Math.min(bound, current),
                    new FaceStop.Height(bound));
        } else if (parent == null && limits.areaBudget() != Long.MAX_VALUE) {
            // 面积预算：只统计顶层领地
            long used = DomainRules.usedArea(snapshot, owner, limits)
                    - (domain != null && domain.isTopLevel() ? domain.shape().footprintArea() : 0);
            int width = face.axis() == Axis.X ? box.sizeZ() : box.sizeX();
            long extra = Math.max(0, (limits.areaBudget() - used) / width - box.size(face.axis()));
            reach = nearer(reach, sign, current + sign * Math.min(extra, Integer.MAX_VALUE / 2),
                    new FaceStop.AreaBudget(limits.areaBudget()));
        }
        // 尺寸上限
        int maxSize = range(face.axis()).max();
        long bySize = (long) current + (long) sign * Math.max(0, (long) maxSize - box.size(face.axis()));
        reach = nearer(reach, sign, bySize, new FaceStop.MaxSize(face.axis(), maxSize));
        if (parent != null && (!parent.isFlat() || face.axis() != Axis.Y)) {
            reach = nearer(reach, sign, parent.bounds().coordinate(face), new FaceStop.Parent(parent.id()));
            if (parent.shape().regions().size() > 1) {
                reach = within(proposed -> parent.shape().covers(proposed) ? null : new FaceStop.Parent(parent.id()),
                        box, face, current, reach, true);
            }
        }
        return neighbors(box, face, current, reach);
    }

    private Reach neighbors(Cuboid box, Face face, int current, Reach reach) {
        int sign = face.direction();
        if (reach.coordinate() == current) {
            return reach;
        }
        int gap = parent == null && face.axis() != Axis.Y ? limits.minTopLevelDistance() : 0;
        Cuboid swept = box.withFace(face, reach.coordinate()).withFace(face.opposite(), current + sign);
        if (flat) { swept = swept.withHeight(Integer.MIN_VALUE, Integer.MAX_VALUE); }
        // 间距按水平方向的较大者计算，所以查询范围在水平方向上四周都要加宽，高度取全部。
        Cuboid search = gap == 0 ? swept : new Cuboid(swept.minX() - gap, Integer.MIN_VALUE, swept.minZ() - gap,
                swept.maxX() + gap, Integer.MAX_VALUE, swept.maxZ() + gap);
        @Nullable DomainId parentId = parent == null ? null : parent.id();
        for (Domain other : snapshot.intersecting(world, search)) {
            if ((domain != null && other.id().equals(domain.id())) || !Objects.equals(other.parentId(), parentId)) {
                continue;
            }
            for (var region : other.shape().regions()) {
                Cuboid b = DomainSnapshot.indexBounds(other.shape(), region.bounds());
                boolean spaced = gap > 0 && !other.owner().equals(owner);
                int distance = spaced ? gap : 0;
                if (spaced) {
                    // 进入间距之前就已经太近的邻居（例如服主后来调大了间距）只按重叠处理，否则面会完全推不动。
                    if (box.horizontalGap(b) < gap) {
                        distance = 0;
                    }
                }
                Cuboid blocked = distance == 0 ? b : new Cuboid(b.minX() - distance, Integer.MIN_VALUE, b.minZ() - distance,
                        b.maxX() + distance, Integer.MAX_VALUE, b.maxZ() + distance);
                if (blocked.intersects(swept)) {
                    int stopAt = blocked.coordinate(face.opposite()) - sign;
                    reach = nearer(reach, sign, sign > 0 ? Math.max(stopAt, current) : Math.min(stopAt, current),
                            new FaceStop.Neighbor(other.id(), distance));
                }
            }
        }
        return reach;
    }

    private Reach inward(Cuboid box, Face face, int target) {
        int sign = face.direction();
        Reach reach = new Reach(target, null);
        int minSize = Math.min(range(face.axis()).min(), box.size(face.axis()));
        // 对面固定不动，这个面最多收到只剩 minSize 格。
        long bySize = (long) box.coordinate(face.opposite()) + (long) sign * (minSize - 1);
        reach = nearer(reach, -sign, bySize, new FaceStop.MinSize(face.axis(), minSize));
        if (domain != null) {
            for (Domain child : snapshot.children(domain.id())) {
                if (child.state().isInWorld()) {
                    for (var part : child.shape().regions()) {
                        Cuboid overlap = box.intersection(flat ? part.bounds().withHeight(box.minY(), box.maxY()) : part.bounds());
                        if (overlap != null) {
                            reach = nearer(reach, -sign, overlap.coordinate(face), new FaceStop.Child(child.id()));
                        }
                    }
                }
            }
        }
        return reach;
    }

    /// `direction` 是面移动的方向；`limit` 比目前的结果更早到达时替换它。
    private static Reach nearer(Reach reach, int direction, long limit, FaceStop stop) {
        boolean earlier = direction > 0 ? limit < reach.coordinate() : limit > reach.coordinate();
        return earlier ? new Reach((int) limit, stop) : reach;
    }

    private LimitProfile.Range range(Axis axis) {
        return switch (axis) {
            case X -> limits.sizeX();
            case Y -> limits.sizeY();
            case Z -> limits.sizeZ();
        };
    }
}
