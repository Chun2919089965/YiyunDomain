/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import static cn.chlchun.yiyundomain.paper.border.Outline.Frame.BOX;
import static cn.chlchun.yiyundomain.paper.border.Outline.Frame.LOOP;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

/// 两条线叠在一起时客户端会闪，所以同时画出来的线都不能重叠。
class OutlineTest {

    private static final GroundPath FLAT = new GroundPath((_, _) -> 64, 64);

    @Test
    void changedVolumesUseOneInsetDisplayPerPieceAndFlatChangesStayLevel() {
        List<Overlay.Element> elements = new ArrayList<>();
        var outline = new Outline(elements, FLAT, 2, 4, 64, 96);
        var piece = new Cuboid(2, 20, 4, 2, 80, 9);
        outline.change(piece, false, true);
        outline.change(piece, true, false);
        outline.change(new Cuboid(300, 20, 4, 310, 40, 6), false, true);
        assertEquals(2, elements.size());
        var growth = (Overlay.Box) elements.getFirst();
        assertEquals(org.bukkit.Material.LIME_STAINED_GLASS, growth.material());
        assertTrue(growth.x() > 2 && growth.x() + growth.sizeX() < 3 && growth.sizeY() > 60);
        var cut = (Overlay.Box) elements.getLast();
        assertEquals(org.bukkit.Material.ORANGE_STAINED_GLASS, cut.material());
        assertTrue(cut.y() > 64 && cut.y() + cut.sizeY() < 64.1);
    }

    @Test
    void labelsStayNearTheViewerAndYieldToEarlierCaptions() {
        List<Overlay.Element> elements = new ArrayList<>();
        var outline = new Outline(elements, FLAT, 2, 4, 64, 96);
        var plot = new Cuboid(-200, 0, -200, 900, 0, 900);
        var name = net.kyori.adventure.text.Component.text("orchard");
        assertTrue(outline.regionName(plot, true, name, true));
        Overlay.Label label = (Overlay.Label) elements.getFirst();
        assertTrue(label.x() < 20 && label.z() < 20 && label.y() > 64 && label.scale() > 1);
        for (int index = 0; index < 8; index++) { outline.regionName(plot, true, name, false); }
        assertTrue(elements.size() <= 3);
        assertEquals(elements.size(), elements.stream().map(element -> ((Overlay.Label) element).y()).distinct().count());
    }
    private static final BorderConfig.Divider DIVIDER = new BorderConfig.Divider(true, org.bukkit.Material.PURPLE_CONCRETE,
            "#C084FC", 0.04, new BorderConfig.ShowWhen(true, true, true, false), false, true, new BorderConfig.LabelDistances(12, 32, 64));

    @Test
    void disabledTerrainKeepsBoxRidgesOrLevelLoopAndEditingHints() {
        var bounds = new Cuboid(0, 60, 0, 15, 78, 15);
        for (var frame : Outline.Frame.values()) {
            List<Overlay.Element> elements = new ArrayList<>();
            Outline outline = new Outline(elements, null, 8, 8, 67, 96);
            outline.whole(bounds, Paint.DRAFT, frame);
            assertEquals(frame == BOX ? 12 : 8, elements.size());
            assertEquals(frame == BOX ? 0 : 64, length(elements, 67), 1);
            assertNoOverlaps(elements);
            outline.name(bounds, net.kyori.adventure.text.Component.text("plot"));
            outline.lengths(bounds, null, frame);
            assertEquals(frame == BOX ? 4 : 3, elements.stream().filter(Overlay.Label.class::isInstance).count());
            int before = elements.size();
            outline.limit(bounds, Face.EAST, 19);
            assertTrue(elements.size() > before);
        }
    }

    @Test
    void levelLoopsKeepTheirCornersEvenOutsideTheWorldHeight() {
        var bounds = new Cuboid(0, -64, 0, 15, 319, 15);
        for (int height : List.of(-90, 338)) {
            List<Overlay.Element> elements = new ArrayList<>();
            new Outline(elements, null, 8, 8, height, 96).domain(bounds, Paint.OWN, LOOP);
            assertEquals(8, elements.size());
            assertEquals(1, boxes(elements).stream().map(Overlay.Box::y).distinct().count());
            assertTrue(boxes(elements).stream().allMatch(box -> Math.abs(box.y() - height) < 0.1));
            assertNoOverlaps(elements);
        }
    }

    @Test
    void disabledTerrainPreservesOnlyTheAppropriateRegionDividers() {
        var shape = DomainShape.of(new Cuboid(0, 60, 0, 7, 70, 7)).add("wing", new Cuboid(8, 60, 0, 15, 70, 7));
        var boundary = new BoundaryCache().get(shape);
        for (var frame : Outline.Frame.values()) {
            for (boolean seams : List.of(false, true)) {
                List<Overlay.Element> elements = new ArrayList<>();
                new Outline(elements, null, 8, 4, 65, 96).composite(shape.envelope(), boundary, Paint.OWN, frame, seams ? DIVIDER : null);
                assertNoOverlaps(elements);
                var inner = boxes(elements).stream().filter(box -> box.color() == DIVIDER.rgb()).toList();
                assertEquals(frame == BOX ? 12 : 4, elements.size() - inner.size());
                assertEquals(seams ? frame == BOX ? 4 : 1 : 0, inner.size());
                assertTrue(boxes(elements).stream().allMatch(box -> (Math.abs(box.y() - 65) < 0.2) == (frame == LOOP)));
            }
        }
    }

    @Test
    void touchingRegionsShareOneFrameAndOptionalThinDivider() {
        var shape = DomainShape.of(new Cuboid(0, 60, 0, 7, 70, 7)).add("wing", new Cuboid(8, 60, 0, 15, 70, 7));
        var cache = new BoundaryCache();
        for (var frame : Outline.Frame.values()) {
            for (boolean seams : List.of(true, false)) {
                List<Overlay.Element> elements = new ArrayList<>();
                new Outline(elements, FLAT, 8, 4, 64, 96).composite(shape.envelope(), cache.get(shape), Paint.OWN, frame, seams ? DIVIDER : null);
                assertNoOverlaps(elements);
                var inner = boxes(elements).stream().filter(box -> box.color() == DIVIDER.rgb()).toList();
                assertEquals(seams ? frame == BOX ? 3 : 1 : 0, inner.stream().filter(box -> box.sizeZ() > 1).count());
                assertEquals(seams && frame == BOX ? 4 : 0, inner.stream().filter(box -> box.sizeY() > 1).count());
                assertTrue(inner.stream().allMatch(box -> box.material() == DIVIDER.material() && Math.abs(box.x() + box.sizeX() / 2 - 8) < 1e-6));
                assertEquals(frame == BOX ? 16 : 4, elements.size() - inner.size(), elements::toString);
            }
        }
    }

    @Test
    void nameIsAnchoredOnTheNearestExteriorRatherThanTheSharedSide() {
        var shape = DomainShape.of(new Cuboid(0, 60, 0, 7, 70, 7)).add("wing", new Cuboid(8, 60, 0, 15, 70, 7));
        List<Overlay.Element> elements = new ArrayList<>();
        new Outline(elements, FLAT, 8, 3, 64, 96).name(new BoundaryCache().get(shape), 64, net.kyori.adventure.text.Component.text("home"));
        assertEquals(1, elements.size());
        assertEquals(0, ((Overlay.Label) elements.getFirst()).z());
    }

    @Test
    void unevenSurfacesAndEditingOverlaysNeverDuplicateAPiece() {
        var first = new Cuboid(-8, 59, -8, -1, 73, 7);
        var shape = DomainShape.of(first).add("wing", new Cuboid(0, 58, -6, 8, 68, 5));
        var ground = new GroundPath((east, south) -> 62 + Math.floorMod(east + south, 5), 61);
        List<Overlay.Element> elements = new ArrayList<>();
        var outline = new Outline(elements, ground, 1, 2, 64, 96);
        outline.whole(first, Paint.DRAFT, BOX);
        outline.composite(shape.envelope(), new BoundaryCache().get(shape), Paint.OWN, BOX, DIVIDER);
        assertNoOverlaps(Outline.compact(elements));
    }

    @Test
    void compactOnlyJoinsIdenticalAbuttingThinSegments() {
        List<Overlay.Element> pieces = new ArrayList<>();
        for (int start : List.of(0, 1, 2, 4, 5, 6)) {
            pieces.add(new Overlay.Box(start, 0, 0, 1, 0.1, 0.1, Paint.OWN.material(), start == 5 ? 2 : 1));
        }
        pieces.add(new Overlay.Box(7, 0, 0, 1, 0.1, 0.12, Paint.OWN.material(), 1));
        pieces.add(new Overlay.Box(8, 0, 0, 1, 0.1, 0.12, Paint.OTHER.material(), 1));
        pieces.add(new Overlay.Box(9, 0, 0, 1, 0.1, 0.12, Paint.OTHER.material(), -1));
        assertEquals(7, Outline.compact(pieces).size());
        assertEquals(3, boxes(pieces).getFirst().sizeX());
        assertEquals(4, boxes(pieces).get(1).x());
    }

    private static List<Overlay.Box> boxes(List<Overlay.Element> elements) {
        return elements.stream().filter(Overlay.Box.class::isInstance).map(Overlay.Box.class::cast).toList();
    }

    private static boolean overlap(double a, double sizeA, double b, double sizeB) {
        return Math.min(a + sizeA, b + sizeB) - Math.max(a, b) > 1e-6;
    }

    private static void assertNoOverlaps(List<Overlay.Element> elements) {
        List<Overlay.Box> boxes = boxes(elements);
        for (int i = 0; i < boxes.size(); i++) {
            for (int j = i + 1; j < boxes.size(); j++) {
                Overlay.Box a = boxes.get(i);
                Overlay.Box b = boxes.get(j);
                assertTrue(!(overlap(a.x(), a.sizeX(), b.x(), b.sizeX()) && overlap(a.y(), a.sizeY(), b.y(), b.sizeY())
                        && overlap(a.z(), a.sizeZ(), b.z(), b.sizeZ())), a + "\n" + b);
            }
        }
    }

    /// 平面模式：正在圈的、已有的都只有贴着地面的一圈，转角上没有竖起来的柱子。站在哪里都一样。
    @Test
    void aFlatClaimIsOnlyALoopOnTheGround() {
        Cuboid column = new Cuboid(0, -64, 0, 15, 319, 15);
        for (int footing : new int[] {64, -60, 318}) {
            for (boolean draft : new boolean[] {true, false}) {
                List<Overlay.Element> out = new ArrayList<>();
                Outline outline = new Outline(out, FLAT, 8, 8, footing, 96);
                if (draft) {
                    outline.whole(column, Paint.DRAFT, LOOP);
                } else {
                    outline.domain(column, Paint.OWN, LOOP);
                }
                assertEquals(8, out.size(), "四条边，和接上它们的四个转角");
                assertTrue(boxes(out).stream().allMatch(box -> box.sizeY() < 0.2), out.toString());
                assertEquals(4 * 16, length(out, 64), 1, "贴着地面");
                assertNoOverlaps(out);
            }
        }
    }

    /// 三维模式：不管多高都是完整的长方体，正在圈的和已有的画法一样。
    @Test
    void aTallBoxIsStillWhole() {
        for (Cuboid tall : List.of(new Cuboid(0, -64, 0, 15, 319, 15), new Cuboid(0, 0, 0, 15, 160, 15))) {
            for (int footing : new int[] {64, -60, 318}) {
                for (boolean draft : new boolean[] {true, false}) {
                    List<Overlay.Element> out = new ArrayList<>();
                    Outline outline = new Outline(out, FLAT, 8, 8, footing, 96);
                    if (draft) {
                        outline.whole(tall, Paint.DRAFT, BOX);
                    } else {
                        outline.domain(tall, Paint.OTHER, BOX);
                    }
                    assertEquals(4 * 16, length(out, tall.maxY() + 1), 2, "顶面");
                    assertEquals(4 * 16, length(out, 64), 2, "地面");
                    assertEquals(4 * 16, length(out, tall.minY()), 2, "底面");
                    assertEquals(4, boxes(out).stream().filter(box -> box.sizeY() > tall.sizeY() - 0.1).count(), "立柱从底到顶");
                    assertEquals(16, out.size());
                    assertNoOverlaps(out);
                }
            }
        }
    }

    @Test
    void theFrameFollowsTheStoredShapeNotItsHeight() {
        Cuboid column = new Cuboid(0, -64, 0, 15, 319, 15);
        Cuboid floor = new Cuboid(0, 60, 0, 7, 70, 7);
        assertEquals(BOX, Outline.Frame.of(DomainShape.of(column)));
        assertEquals(BOX, Outline.Frame.of(DomainShape.of(floor)));
        assertEquals(LOOP, Outline.Frame.of(DomainShape.flat(column)));
        assertEquals(LOOP, Outline.Frame.of(DomainShape.flat(floor)));
    }

    /// 平面模式的领地里分了两层：两个框上下叠着，都看得出来。
    @Test
    void floorsInsideAFlatDomainAreSeparateBoxes() {
        List<Overlay.Element> out = new ArrayList<>();
        Outline outline = new Outline(out, FLAT, 20, 8, 64, 96);
        outline.domain(new Cuboid(0, 60, 0, 15, 69, 15), Paint.OWN, BOX);
        outline.domain(new Cuboid(0, 70, 0, 15, 79, 15), Paint.OWN, BOX);
        outline.domain(new Cuboid(0, -64, 0, 15, 319, 15), Paint.OWN, LOOP);
        assertEquals(8, boxes(out).stream().filter(box -> box.sizeY() > 9.9).count(), "每层四条竖线");
        assertEquals(4 * 16, length(out, 60), 2);
        assertEquals(4 * 16, length(out, 80), 2);
        assertNoOverlaps(out);
    }

    /// 二楼和上级领地共用边：二楼的线在上面，地面上仍然要有上级领地完整的一圈。
    @Test
    void anUpperFloorDoesNotInterruptTheLoopBelow() {
        for (int depth : new int[] {15, 7}) {
            List<Overlay.Element> out = new ArrayList<>();
            Outline outline = new Outline(out, FLAT, 20, 8, 64, 96);
            outline.domain(new Cuboid(0, 70, 0, 15, 79, depth), Paint.OWN, BOX);
            outline.domain(new Cuboid(0, -64, 0, 15, 319, 15), Paint.OWN, LOOP);
            assertEquals(4 * 16, length(out, 64), 2, "地面");
            assertNoOverlaps(out);
        }
    }

    private static double length(List<Overlay.Element> elements, double y) {
        return boxes(elements).stream().filter(box -> box.sizeY() < 0.2 && Math.abs(box.y() - y) < 0.2)
                .mapToDouble(box -> Math.max(box.sizeX(), box.sizeZ())).sum();
    }

    /// 三维模式圈出来的地：十二条棱都在，站在哪里都看得出有多高。
    @Test
    void aLowClaimIsAWholeBox() {
        for (int footing : new int[] {64, 100, 20}) {
            List<Overlay.Element> out = new ArrayList<>();
            new Outline(out, FLAT, 8, 8, footing, 96).whole(new Cuboid(0, 40, 0, 15, 119, 15), Paint.DRAFT, BOX);
            assertEquals(4 * 16, length(out, 120), 2, "顶面");
            assertEquals(4 * 16, length(out, 40), 2, "底面");
            assertEquals(4, boxes(out).stream().filter(box -> box.sizeY() > 79).count(), "立柱从底到顶");
            assertNoOverlaps(out);
        }
    }

    /// 和一块矮的领地冲突：冲突的部分先画，选区自己的顶边和立柱仍然是完整的。
    @Test
    void aLowConflictDoesNotHideTheDraft() {
        List<Overlay.Element> out = new ArrayList<>();
        Outline outline = new Outline(out, FLAT, 8, 8, 64, 96);
        outline.whole(new Cuboid(0, 63, 0, 7, 66, 7), Paint.BLOCKED, BOX);
        outline.whole(new Cuboid(0, 63, 0, 15, 90, 15), Paint.DRAFT, BOX);
        assertEquals(4 * 16, length(out, 91), 2, "顶面");
        assertEquals(4, boxes(out).stream().filter(box -> box.sizeY() > 20).count(), "四根立柱都到顶");
        assertNoOverlaps(out);
    }

    @Test
    void touchingDomainsDoNotOverlap() {
        List<Overlay.Element> out = new ArrayList<>();
        Outline outline = new Outline(out, FLAT, 16, 8, 64, 96);
        outline.whole(new Cuboid(0, -64, 0, 15, 319, 15), Paint.DRAFT, LOOP);
        outline.domain(new Cuboid(16, -64, 0, 31, 319, 15), Paint.OTHER, LOOP);
        outline.domain(new Cuboid(-20, -64, 16, 40, 319, 31), Paint.OTHER, LOOP);
        assertTrue(boxes(out).size() > 12);
        assertNoOverlaps(out);
    }

    @Test
    void parentAndChildShareTheirEdge() {
        List<Overlay.Element> out = new ArrayList<>();
        Outline outline = new Outline(out, FLAT, 8, 8, 64, 96);
        outline.whole(new Cuboid(0, 60, 0, 7, 80, 7), Paint.DRAFT, BOX);
        outline.domain(new Cuboid(0, -64, 0, 15, 319, 15), Paint.OWN, LOOP);
        assertNoOverlaps(out);
    }

    /// 子领地的线粗细不同，又顶在父领地的边上：后画的让开。
    @Test
    void childrenOnTheEdgeOfTheDraftDoNotOverlap() {
        List<Overlay.Element> out = new ArrayList<>();
        Outline outline = new Outline(out, FLAT, 8, 4, 64, 96);
        outline.whole(new Cuboid(0, -64, 0, 15, 319, 15), Paint.DRAFT, LOOP);
        outline.domain(new Cuboid(4, -64, 0, 7, 319, 7), Paint.OWN, LOOP);
        outline.domain(new Cuboid(8, -64, 0, 15, 319, 7), Paint.OWN, LOOP);
        assertTrue(boxes(out).size() >= 8 + 6, out.toString());
        assertNoOverlaps(out);
    }

    /// 不大的领地画完整一圈，远处的线更粗。
    @Test
    void distantDomainsAreWholeAndThicker() {
        List<Overlay.Element> out = new ArrayList<>();
        new Outline(out, FLAT, 0, 0, 64, 96).domain(new Cuboid(60, -64, 0, 91, 319, 31), Paint.OTHER, LOOP);
        List<Overlay.Box> boxes = boxes(out);
        assertEquals(8, boxes.size(), "四条边，和接上它们的四个转角");
        assertTrue(boxes.stream().allMatch(box -> Math.min(box.sizeX(), box.sizeZ()) > 3 * Paint.OTHER.width()));
        assertTrue(boxes.stream().allMatch(box -> box.sizeY() < 0.5), boxes.toString());
        assertNoOverlaps(out);

        out.clear();
        new Outline(out, FLAT, 0, 0, 64, 96).domain(new Cuboid(120, -64, 0, 151, 319, 31), Paint.OTHER, LOOP);
        assertEquals(List.of(), out, "太远了，不画");
    }

    /// 很大的领地只画附近一段；一条线上近处细、远处粗。
    @Test
    void hugeDomainsAreCutToTheVisiblePart() {
        List<Overlay.Element> out = new ArrayList<>();
        new Outline(out, FLAT, 8, 500, 64, 96).domain(new Cuboid(0, -64, 0, 999, 319, 999), Paint.OTHER, LOOP);
        List<Overlay.Box> boxes = boxes(out);
        assertEquals(192, boxes.stream().mapToDouble(Overlay.Box::sizeZ).sum(), 8);
        assertEquals(2, boxes.stream().map(Overlay.Box::sizeX).distinct().count(), boxes.toString());
        assertNoOverlaps(out);
    }

    /// 找不到地面、突然变高的地方也不断开。
    @Test
    void theLoopIsNeverInterrupted() {
        GroundPath broken = new GroundPath((x, _) -> x % 7 == 3 ? Double.NaN : x > 10 ? 80 : 64, 64);
        List<Overlay.Element> out = new ArrayList<>();
        new Outline(out, broken, 0, -4, 64, 96).domain(new Cuboid(0, -64, 0, 60, 319, 60), Paint.OTHER, LOOP);
        double north = boxes(out).stream().filter(box -> box.z() < 1 && box.sizeX() > box.sizeY()).mapToDouble(Overlay.Box::sizeX).sum();
        assertEquals(61, north, 0.7);
        assertNoOverlaps(out);
    }

    /// 高低不平的地面上，任意摆放、互不相交的领地。
    @Test
    void roughGroundNeverMakesLinesOverlap() {
        for (int seed = 0; seed < 60; seed++) {
            rough(new Random(seed));
        }
    }

    private static void rough(Random random) {
        int[] heights = random.ints(4096, 60, 70).toArray();
        GroundPath rough = new GroundPath((x, z) -> heights[Math.floorMod(x * 31 + z, heights.length)], 64);
        List<Overlay.Element> out = new ArrayList<>();
        Outline outline = new Outline(out, rough, random.nextDouble(40), random.nextDouble(40), 64, 96);
        int split = 4 + random.nextInt(30);
        Outline.Frame[] frames = random.ints(4, 0, 2).mapToObj(i -> Outline.Frame.values()[i]).toArray(Outline.Frame[]::new);
        int bottom = random.nextBoolean() ? -64 : 55 + random.nextInt(12);
        int top = random.nextBoolean() ? 319 : bottom + 3 + random.nextInt(30);
        outline.whole(new Cuboid(0, bottom, 0, split, top, 20), Paint.DRAFT, frames[0]);
        outline.domain(new Cuboid(0, bottom, 0, split / 2, top, random.nextInt(20)), Paint.OWN, frames[1]);
        outline.limit(new Cuboid(0, bottom, 0, split, top, 20), Face.EAST, split + 6);
        outline.domain(new Cuboid(split + 1, -64, 0, split + 20, 319, 12), Paint.OTHER, frames[2]);
        outline.domain(new Cuboid(-10, -64, 21, 40, 319, 30), Paint.JOINED, frames[3]);
        assertNoOverlaps(out);
    }

    /// 三维的领地画成完整的长方体，四个角从底到顶。
    @Test
    void aLowDomainIsAWholeBox() {
        List<Overlay.Element> out = new ArrayList<>();
        new Outline(out, FLAT, 20, 8, 64, 96).domain(new Cuboid(0, 60, 0, 15, 90, 15), Paint.OWN, BOX);
        assertEquals(4 * 16, length(out, 91), 3, "顶面");
        assertEquals(4 * 16, length(out, 60), 3, "底面");
        assertEquals(4, boxes(out).stream().filter(box -> box.sizeY() > 30).count(), "四个角");
        assertNoOverlaps(out);
    }

    private record Place(Object axis, double x, double y, double z) {
    }

    /// 线经过哪些地方，不管粗细。顶边的位置会让出线的粗细，所以取整。
    private static Set<Place> shape(List<Overlay.Element> elements) {
        Set<Place> places = new HashSet<>();
        for (Overlay.Box box : boxes(elements)) {
            boolean alongX = box.sizeX() > box.sizeZ();
            double from = alongX ? box.x() : box.z();
            double length = Math.max(box.sizeX(), box.sizeZ());
            // 台阶上的竖线和转角比一格窄得多。
            if (length > 0.6) {
                for (double at = Math.floor(from) + 0.5; at < from + length; at++) {
                    places.add(new Place(alongX, alongX ? at : Math.rint(box.x()), Math.rint(box.y()), alongX ? Math.rint(box.z()) : at));
                }
            }
        }
        return places;
    }

    private record Drawn(Cuboid bounds, Outline.Frame frame) {
    }

    /// 走近、走远、上坡、下坡，线的形状都不变，只有粗细跟着距离变。
    @Test
    void walkingDoesNotChangeTheShape() {
        for (Drawn drawn : List.of(new Drawn(new Cuboid(0, -64, 0, 39, 319, 39), LOOP), new Drawn(new Cuboid(0, -64, 0, 39, 319, 39), BOX),
                new Drawn(new Cuboid(0, 50, 0, 39, 90, 39), BOX))) {
            Set<Set<Place>> shapes = new HashSet<>();
            Set<Integer> counts = new HashSet<>();
            for (int step = 0; step < 40; step++) {
                List<Overlay.Element> out = new ArrayList<>();
                GroundPath hills = new GroundPath((x, z) -> 64 + Math.rint(6 * Math.sin(x / 5.0) + 4 * Math.cos(z / 7.0)), 64);
                new Outline(out, hills, -45 + step * 3, 10 + step, 58 + step % 12, 96).domain(drawn.bounds, Paint.OWN, drawn.frame);
                shapes.add(shape(out));
                counts.add(out.size());
            }
            Set<Place> first = shapes.iterator().next();
            assertEquals(1, shapes.size(), () -> drawn + " 画出了 " + shapes.size() + " 种样子，例如多了 "
                    + shapes.stream().flatMap(Set::stream).filter(place -> !first.contains(place)).limit(4).toList());
            assertEquals(1, counts.size(), "走动时线被切开又拼上: " + counts);
        }
    }

    /// 亮面不和方块的面在同一个平面上。
    @Test
    void theFaceIsMovedOffTheBlocks() {
        for (Face face : Face.values()) {
            List<Overlay.Element> out = new ArrayList<>();
            new Outline(out, FLAT, 8, 8, 64, 96).face(new Cuboid(0, 60, 0, 15, 90, 15), face);
            Overlay.Box sheet = boxes(out).getFirst();
            double at = switch (face.axis()) {
                case X -> sheet.x();
                case Y -> sheet.y();
                case Z -> sheet.z();
            };
            assertTrue(Math.abs(at - Math.rint(at)) > 0.02, face + ": " + at);
        }
    }

    /// 跳起来时脚下的地面不变，画出来的东西也就一模一样。
    @Test
    void aNewDrawingFromTheSamePlaceIsIdentical() {
        List<Overlay.Element> first = new ArrayList<>();
        List<Overlay.Element> second = new ArrayList<>();
        for (List<Overlay.Element> out : List.of(first, second)) {
            Outline outline = new Outline(out, FLAT, 8.2, 8.4, 64, 96);
            outline.whole(new Cuboid(0, -64, 0, 15, 319, 15), Paint.DRAFT, LOOP);
            outline.lengths(new Cuboid(0, -64, 0, 15, 319, 15), null, LOOP);
        }
        assertEquals(first, second);
    }
}
