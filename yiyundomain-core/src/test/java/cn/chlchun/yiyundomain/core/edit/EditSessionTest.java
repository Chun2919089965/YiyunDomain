/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.edit;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.CreateProposal;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.util.List;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

/// 编辑会话、面的判定与限位。
class EditSessionTest {

    @Test
    void oneActionRestoresAllFacesAndCancellingRestoresBothHistoryStacks() {
        Cuboid start = box(1, 2, 3, 7, 8, 9);
        EditSession session = EditSession.selection(WORLD, start);
        session.set(start.withFace(Face.NORTH, 0));
        Cuboid entered = session.draft();
        session.step(() -> {
            session.set(entered.withFace(Face.DOWN, -32));
            session.set(session.draft().withFace(Face.UP, 100));
            return null;
        });
        Cuboid full = session.draft();
        assertTrue(session.undo());
        assertEquals(entered, session.draft());
        var checkpoint = session.checkpoint();
        assertTrue(session.redo());
        assertTrue(checkpoint.changed());
        assertEquals(full, session.draft());
        assertTrue(session.undo());
        session.set(start);
        assertFalse(session.canRedo());
        checkpoint.restore();
        assertFalse(checkpoint.changed());
        assertTrue(session.redo());
        assertEquals(full, session.draft());
        assertTrue(session.undo());
        assertTrue(session.undo());
        assertEquals(start, session.draft());
        assertFalse(session.canUndo());
    }

    @Test
    void historyKeepsOneHundredActionsAndNoOpDoesNotClearRedo() {
        var session = EditSession.selection(WORLD, box(0, 0, 0, 3, 3, 3));
        for (int index = 0; index < 105; index++) { session.set(session.draft().moveFace(Face.EAST, 1)); }
        for (int count = 0; count < 100; count++) { assertTrue(session.undo()); }
        assertFalse(session.undo());
        assertEquals(8, session.draft().maxX());
        session.step(() -> {
            session.set(session.draft().moveFace(Face.EAST, 2));
            session.set(session.draft().moveFace(Face.EAST, -2));
            return null;
        });
        assertFalse(session.canUndo());
        for (int count = 0; count < 100; count++) { assertTrue(session.redo()); }
        assertFalse(session.redo());
        assertEquals(108, session.draft().maxX());
    }

    @Test
    void redoAndCancelRestoreWhichCornerWasClickedFirst() {
        EditSession session = EditSession.corners(WORLD, 0, 0, 0, 4, 3, 4, clicked -> clicked);
        var checkpoint = session.checkpoint();
        session.corner(true, 7, 2, 7, clicked -> clicked);
        session.undo();
        session.redo();
        session.corner(true, 9, 1, 9, clicked -> clicked);
        assertEquals(box(4, 1, 4, 9, 3, 9), session.draft());
        checkpoint.restore();
        session.corner(false, 9, 1, 9, clicked -> clicked);
        assertEquals(box(0, 0, 0, 9, 1, 9), session.draft());
    }

    @Test
    void expandingAChildCanCrossASeamButStopsAtAHole() {
        Domain base = top("town", ALICE, column(0, 0, 7, 15));
        Domain town = base.amend(edit -> edit.shape(base.shape().add("wing", column(8, 0, 15, 7))));
        Domain room = child("room", town, column(1, 1, 5, 5));
        var faces = FaceLimits.of(Fixtures.snapshot(town, room), room, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD);
        assertEquals(14, faces.reach(room.bounds(), Face.EAST, 14).coordinate());
        var limited = faces.reach(column(1, 1, 5, 12), Face.EAST, 14);
        assertEquals(7, limited.coordinate());
        assertInstanceOf(FaceStop.Parent.class, limited.stop());
    }

    private static LimitProfile limits(int maxXZ, int distance, long area) {
        return new LimitProfile(new LimitProfile.Range(4, maxXZ), new LimitProfile.Range(4, 384),
                new LimitProfile.Range(4, maxXZ), -64, 319, 3, 16, 10, Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false, area,
                distance, 10, 10);
    }

    private static FaceLimits of(DomainSnapshot s, Domain d, LimitProfile limits) {
        return FaceLimits.of(s, d, limits, WorldBounds.OVERWORLD);
    }

    @Test
    void rayPicksEnteredFaceFromOutsideAndExitFaceFromInside() {
        Cuboid cube = box(0, 0, 0, 9, 9, 9);
        assertEquals(Face.WEST, new Ray(-10, 5, 5, 1, 0, 0).face(cube));
        assertEquals(Face.EAST, new Ray(5, 5, 5, 1, 0, 0).face(cube), "站在里面时是穿出的面");
        assertEquals(Face.DOWN, new Ray(5, 5, 5, 0, -1, 0).face(cube));
        assertNull(new Ray(-10, 5, 5, -1, 0, 0).face(cube), "背对");
        assertNull(new Ray(-10, 50, 5, 1, 0, 0).face(cube), "从上方掠过");
        assertEquals(Face.WEST, new Ray(-10, 900, 5, 1, 0, 0).face(cube, true));
        assertNull(new Ray(5, 5, 5, 0, 1, 0).face(cube, true));
    }

    @Test
    void outwardPushStopsAtNeighborParentSizeHeightAndBudget() {
        Domain mine = top("mine", ALICE, column(0, 0, 19, 19));
        Domain bob = top("bob", BOB, column(40, 0, 59, 19));
        Domain alices = top("other", ALICE, column(0, 40, 19, 59));
        DomainSnapshot s = Fixtures.snapshot(mine, bob, alices);

        EditSession edit = EditSession.of(mine);
        assertEquals(new FaceStop.Neighbor(bob.id(), 5), edit.push(Face.EAST, 100, of(s, mine, limits(256, 5, 1 << 20))));
        assertEquals(34, edit.draft().maxX(), "与别人的领地隔开 5 格");
        assertEquals(new FaceStop.Neighbor(alices.id(), 0),
                edit.push(Face.SOUTH, 100, of(s, mine, limits(256, 5, 1 << 20))));
        assertEquals(39, edit.draft().maxZ(), "自己的领地之间不要求间距");
        assertEquals(new FaceStop.MaxSize(Axis.X, 50), edit.push(Face.WEST, 100, of(s, mine, limits(50, 5, 1 << 20))));
        assertEquals(50, edit.draft().sizeX());
        assertEquals(new FaceStop.Height(319), edit.push(Face.UP, 5, of(s, mine, limits(256, 5, 1 << 20))));

        EditSession budget = EditSession.of(mine);
        // 另一块占 400，预算 1000，自己宽 20 → 最多 30 格长
        assertEquals(new FaceStop.AreaBudget(1000), budget.push(Face.WEST, 100, of(s, mine, limits(256, 5, 1000))));
        assertEquals(30, budget.draft().sizeX());

        Domain room = child("room", mine, box(5, 0, 5, 10, 10, 10));
        DomainSnapshot nested = Fixtures.snapshot(mine, room);
        EditSession sub = EditSession.of(room);
        assertEquals(new FaceStop.Parent(mine.id()), sub.push(Face.EAST, 100, of(nested, room, limits(256, 5, 1 << 20))));
        assertEquals(19, sub.draft().maxX());
    }

    @Test
    void inwardPushStopsAtChildrenAndMinimumSize() {
        Domain mine = top("mine", ALICE, column(0, 0, 19, 19));
        Domain room = child("room", mine, box(5, 0, 5, 10, 10, 10));
        DomainSnapshot s = Fixtures.snapshot(mine, room);
        EditSession edit = EditSession.of(mine);
        assertEquals(new FaceStop.Child(room.id()), edit.push(Face.EAST, -100, of(s, mine, limits(256, 0, 1 << 20))));
        assertEquals(10, edit.draft().maxX());
        EditSession sub = EditSession.of(room);
        assertInstanceOf(FaceStop.MinSize.class, sub.push(Face.EAST, -100, of(s, room, limits(256, 0, 1 << 20))));
        assertEquals(4, sub.draft().sizeX());
    }

    @Test
    void clickingACornerAgainMovesOnlyThatCorner() {
        EditSession.Column full = clicked -> new Cuboid(clicked.minX(), -64, clicked.minZ(), clicked.maxX(), 319, clicked.maxZ());
        EditSession edit = EditSession.corners(WORLD, 0, 64, 0, 20, 70, 30, full);
        edit.corner(true, -5, 60, 4, full);
        assertEquals(box(-5, -64, 4, 20, 319, 30), edit.draft());
        edit.corner(false, 10, 80, 40, full);
        assertEquals(box(-5, -64, 4, 10, 319, 40), edit.draft());
        assertTrue(edit.undo());
        assertTrue(edit.undo());
        assertEquals(box(0, -64, 0, 20, 319, 30), edit.draft());
        assertFalse(edit.undo());
    }

    /// 推拉过的面属于离它近的那个角：重新点一个角时，对面推好的位置不变。
    @Test
    void theOtherCornerKeepsWhatWasPushed() {
        DomainSnapshot s = Fixtures.empty();
        EditSession edit = EditSession.corners(WORLD, 0, 0, 0, 20, 100, 20, clicked -> clicked);
        FaceLimits free = new FaceLimits(s, WORLD, ALICE, null, null, limits(256, 0, 1 << 20), WorldBounds.OVERWORLD);
        edit.push(Face.EAST, 7, free);
        edit.push(Face.UP, 5, free);
        edit.corner(true, 3, 50, 3, clicked -> clicked);
        assertEquals(box(3, 0, 3, 27, 105, 20), edit.draft(), "自己调过高度，重新点角不改回去");
        edit.corner(false, 27, 110, 20, clicked -> clicked);
        assertEquals(box(3, 0, 3, 27, 110, 20), edit.draft(), "点到的方块总在里面");
    }

    /// 不是点出来的选区（以自己为中心、命令）：重新点角只换水平范围，已经定好的高度留着。
    @Test
    void clickingACornerKeepsAHeightThatWasNotClicked() {
        EditSession edit = EditSession.selection(WORLD, box(0, 55, 0, 20, 95, 20));
        edit.corner(true, 5, 64, 5, clicked -> clicked);
        assertEquals(box(5, 55, 5, 20, 95, 20), edit.draft());
    }

    /// 高度就是点到的两个高度，重新点哪个角就换哪个，撤销之后也接得上。
    @Test
    void theHeightFollowsTheClickedCorners() {
        EditSession.Column column = clicked -> clicked;
        EditSession edit = EditSession.corners(WORLD, 0, 64, 0, 20, 80, 20, column);
        assertEquals(box(0, 64, 0, 20, 80, 20), edit.draft());
        edit.corner(false, 20, 70, 20, column);
        assertEquals(box(0, 64, 0, 20, 70, 20), edit.draft());
        edit.corner(true, 0, 90, 0, column);
        assertEquals(box(0, 70, 0, 20, 90, 20), edit.draft());
        assertTrue(edit.undo());
        edit.corner(false, 20, 66, 20, column);
        assertEquals(box(0, 64, 0, 20, 66, 20), edit.draft());
    }

    /// 点来点去、越过对面、撤销之后，结果总是最后两次点的位置围成的范围。
    @Property
    void cornersMayCrossEachOther(@ForAll long seed) {
        Random random = new Random(seed);
        EditSession.Column column = clicked -> clicked;
        int[] first = {random.nextInt(40), random.nextInt(40), random.nextInt(40)};
        int[] second = {random.nextInt(40), random.nextInt(40), random.nextInt(40)};
        EditSession edit = EditSession.corners(WORLD, first[0], first[2], first[1], second[0], second[2], second[1], column);
        for (int i = 0; i < 12; i++) {
            boolean which = random.nextBoolean();
            int[] moved = which ? first : second;
            int[] before = moved.clone();
            Cuboid old = edit.draft();
            moved[0] = random.nextInt(40);
            moved[1] = random.nextInt(40);
            moved[2] = random.nextInt(40);
            edit.corner(which, moved[0], moved[2], moved[1], column);
            assertEquals(Cuboid.ofCorners(first[0], first[2], first[1], second[0], second[2], second[1]), edit.draft());
            if (random.nextInt(3) == 0 && !old.equals(edit.draft())) {
                assertTrue(edit.undo());
                moved[0] = before[0];
                moved[1] = before[1];
                moved[2] = before[2];
                assertEquals(old, edit.draft());
            }
        }
    }

    @Test
    void flatFacesRejectVerticalEditsAndStopAtHighChildrenAndNeighbors() {
        var base = top("plot", ALICE, column(0, 0, 19, 19));
        var plot = base.amend(edit -> edit.shape(base.shape().asFlat(-64, 319)));
        var room = child("room", plot, box(3, 800, 3, 9, 810, 9));
        var high = top("high", BOB, box(25, 800, 0, 35, 810, 19));
        var snapshot = Fixtures.snapshot(plot, room, high);
        var faces = of(snapshot, plot, LimitProfile.UNLIMITED);
        assertInstanceOf(FaceStop.Constraint.class, faces.reach(plot.bounds(), Face.UP, 200).stop());
        assertEquals(24, faces.reach(plot.bounds(), Face.EAST, 35).coordinate());
        assertEquals(9, faces.reach(plot.bounds(), Face.EAST, 5).coordinate());
        var bounded = FaceLimits.of(snapshot, room, LimitProfile.UNLIMITED, new WorldBounds(-64, 1023));
        assertEquals(900, bounded.reach(room.bounds(), Face.UP, 900).coordinate());
    }

    @Test
    void quickSelectionUsesFixedOffsetsAndStaysWithinTheWorldAndParent() {
        Cuboid feet = box(5, 64, 5, 20, 64, 20);
        var profile = limits(256, 0, 1 << 20);
        var free = new FaceLimits(Fixtures.empty(), WORLD, ALICE, null, null, profile, WorldBounds.OVERWORLD);
        assertEquals(feet.withHeight(56, 88), free.around(feet, 8, 24));
        assertEquals(feet.withHeight(64, 67), free.around(feet, 0, 0));
        assertEquals(feet.withHeight(-64, -36), free.around(feet.withHeight(-60, -60), 8, 24));
        assertEquals(feet.withHeight(316, 319), free.around(feet.withHeight(319, 319), 0, 0));
        Domain town = top("town", ALICE, box(0, 60, 0, 99, 72, 99));
        var child = new FaceLimits(Fixtures.snapshot(town), WORLD, ALICE, null, town, profile, WorldBounds.OVERWORLD);
        assertEquals(feet.withHeight(60, 72), child.around(feet, 8, 24));
    }

    @Test
    void quickSelectionLimitsHeightWithoutExcludingThePlayerAndIgnoresItForFlatPlots() {
        Cuboid feet = box(5, 64, 5, 20, 64, 20);
        var profile = new LimitProfile(LimitProfile.Range.ANY, new LimitProfile.Range(4, 6), LimitProfile.Range.ANY,
                55, 80, 3, 16, 10, Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false, 1 << 20, 0, 10, 10);
        var bounded = new FaceLimits(Fixtures.empty(), WORLD, ALICE, null, null, profile, WorldBounds.OVERWORLD);
        assertEquals(feet.withHeight(59, 64), bounded.around(feet, 8, 24));
        assertEquals(feet.withHeight(77, 80), bounded.around(feet.withHeight(80, 80), 0, 24));
        var flat = new FaceLimits(Fixtures.empty(), WORLD, ALICE, null, null, profile, WorldBounds.OVERWORLD, true, List.of());
        assertEquals(feet.withHeight(-64, 319), flat.around(feet, 0, 0));
    }

    @Test
    void flatClaimsIgnoreHeightLimitsButBoundedParentsStillUseClickedHeights() {
        Domain town = top("town", ALICE, box(0, 40, 0, 99, 120, 99));
        DomainSnapshot s = Fixtures.snapshot(town);
        LimitProfile limits = limits(256, 0, 1 << 20);
        Cuboid clicked = box(5, 64, 5, 20, 65, 20);
        assertEquals(box(5, -64, 5, 20, 319, 20),
                new FaceLimits(s, WORLD, ALICE, null, null, limits, WorldBounds.OVERWORLD).column(ClaimMode.FLAT, clicked, 4));
        assertEquals(box(5, 64, 5, 20, 67, 20),
                new FaceLimits(s, WORLD, ALICE, null, town, limits, WorldBounds.OVERWORLD).column(ClaimMode.FLAT, clicked, 4));
        LimitProfile low = new LimitProfile(limits.sizeX(), new LimitProfile.Range(4, 100), limits.sizeZ(), -64, 319, 3, 16, 10,
                Integer.MAX_VALUE, LimitProfile.CountScope.SERVER, false, 1 << 20, 0, 10, 10);
        assertEquals(box(5, -64, 5, 20, 319, 20),
                new FaceLimits(s, WORLD, ALICE, null, null, low, WorldBounds.OVERWORLD).column(ClaimMode.FLAT, clicked, 4));
        assertEquals(box(5, -64, 5, 20, 319, 20),
                new FaceLimits(s, WORLD, ALICE, null, null, low, WorldBounds.OVERWORLD).column(ClaimMode.FLAT, box(5, 315, 5, 20, 316, 20), 4));
    }

    /// 三维模式：高度就是点到的，太矮才补，先往上，到顶了再往下。
    @Test
    void cuboidClaimsKeepTheClickedHeight() {
        Domain town = top("town", ALICE, box(0, 40, 0, 99, 120, 99));
        DomainSnapshot s = Fixtures.snapshot(town);
        FaceLimits free = new FaceLimits(s, WORLD, ALICE, null, null, limits(256, 0, 1 << 20), WorldBounds.OVERWORLD);
        FaceLimits inTown = new FaceLimits(s, WORLD, ALICE, null, town, limits(256, 0, 1 << 20), WorldBounds.OVERWORLD);
        assertEquals(box(5, 60, 5, 20, 75, 20), free.column(ClaimMode.CUBOID, box(5, 60, 5, 20, 75, 20), 4));
        assertEquals(box(5, 64, 5, 20, 67, 20), free.column(ClaimMode.CUBOID, box(5, 64, 5, 20, 64, 20), 4));
        assertEquals(box(5, 316, 5, 20, 319, 20), free.column(ClaimMode.CUBOID, box(5, 318, 5, 20, 318, 20), 4));
        assertEquals(box(5, 117, 5, 20, 120, 20), inTown.column(ClaimMode.CUBOID, box(5, 119, 5, 20, 119, 20), 4));
    }

    /// 视线先碰到哪块领地就是哪块。
    @Test
    void aRayMeasuresHowFarABoxIs() {
        Cuboid near = box(10, 0, 0, 19, 9, 9);
        Cuboid behind = box(20, 0, 0, 29, 9, 9);
        Ray ray = new Ray(0, 5, 5, 1, 0, 0);
        assertEquals(10, ray.distance(near), 1e-9);
        assertEquals(20, ray.distance(behind), 1e-9);
        assertEquals(0, new Ray(12, 5, 5, 1, 0, 0).distance(near), "已经在里面");
        assertEquals(Double.POSITIVE_INFINITY, new Ray(0, 5, 5, -1, 0, 0).distance(near), "背对");
        assertEquals(Double.POSITIVE_INFINITY, new Ray(0, 50, 5, 1, 0, 0).distance(near), "从上方掠过");
    }

    @Test
    void staleDraftIsDetectedAndCanBeRebased() {
        Domain mine = top("mine", ALICE, box(0, 0, 0, 9, 9, 9));
        EditSession edit = EditSession.resume(mine, box(0, 0, 0, 20, 9, 9), mine.version());
        Domain changed = mine.withBounds(box(-5, 0, 0, 9, 9, 9), NOW);
        assertTrue(edit.isStale(changed));
        edit.rebase(changed);
        assertFalse(edit.isStale(changed));
        assertEquals(changed.bounds(), edit.original());
        assertEquals(20, edit.draft().maxX());
    }

    /// 任意推拉之后，草稿都满足提交时的校验：限位和 `DomainRules` 的判断必须一致。
    @Property(tries = 150)
    void clampedDraftsAlwaysPassTheRules(@ForAll long seed) {
        Random random = new Random(seed);
        LimitProfile limits = limits(120, random.nextInt(6), 4000);
        DomainRules rules = DomainRules.defaults();
        DomainSnapshot s = Fixtures.empty();
        for (int i = 0; i < 12; i++) {
            int x = random.nextInt(200) - 100;
            int z = random.nextInt(200) - 100;
            int y = random.nextInt(100);
            Cuboid b = box(x, y, z, x + 4 + random.nextInt(30), y + 4 + random.nextInt(60), z + 4 + random.nextInt(30));
            java.util.UUID owner = random.nextBoolean() ? ALICE : BOB;
            if (rules.checkCreate(s, new CreateProposal("d" + i, owner, WORLD, b, null), limits,
                    WorldBounds.OVERWORLD).isEmpty()) {
                s = s.apply(cn.chlchun.yiyundomain.core.snapshot.ChangeSet.upsert(
                        cn.chlchun.yiyundomain.core.snapshot.DomainRecord.of(top("d" + i, owner, b))));
            }
        }
        List<Domain> domains = s.records().stream().map(r -> r.domain()).toList();
        for (int round = 0; round < 20; round++) {
            Domain domain = domains.get(random.nextInt(domains.size()));
            FaceLimits faces = of(s, domain, limits);
            EditSession edit = EditSession.of(domain);
            for (int step = 0; step < 8; step++) {
                if (random.nextInt(3) > 0) {
                    edit.push(Face.values()[random.nextInt(6)], random.nextInt(120) - 40, faces);
                } else {
                    edit.fit(faces);
                }
                assertEquals(List.of(), rules.checkResize(s, domain.id(), edit.draft(), limits, WorldBounds.OVERWORLD));
            }
        }
    }
}
