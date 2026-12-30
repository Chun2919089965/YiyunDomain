/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.border;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BorderCuesTest {

    private static final DomainId TOWN = new DomainId(new UUID(0, 1));
    private static final DomainId FARM = new DomainId(new UUID(0, 2));

    private final BorderCues cues = new BorderCues();

    @Test
    void levelIsStableUntilANewViewStarts() {
        cues.position.setY(-59.5);
        var first = cues.plane(BorderConfig.Scene.HOLDING_TOOL);
        assertEquals(-60, first.footing());
        cues.position.setY(87);
        assertSame(first, cues.plane(BorderConfig.Scene.HOLDING_TOOL));
        cues.position.setX(18);
        var moved = cues.plane(BorderConfig.Scene.HOLDING_TOOL);
        assertEquals(18, moved.x());
        assertEquals(-60, moved.footing());
        assertSame(first.widths(), moved.widths());
        assertEquals(87, cues.plane(BorderConfig.Scene.MANUAL).footing());
        cues.position.setY(72);
        cues.show(List.of(TOWN), 8);
        assertEquals(72, cues.plane(BorderConfig.Scene.MANUAL).footing());
        cues.position.setY(55);
        cues.reset();
        assertEquals(55, cues.plane(BorderConfig.Scene.MANUAL).footing());
    }

    @Test
    void sleepWakesForSettingsPreferencesAndManualRequestsWithPeriodicCorrection() {
        BorderConfig config = new BorderConfig(BorderConfig.Profile.BALANCED, null, null, null, null, null, null, 0, null, null, null, java.util.Map.of());
        cues.sync(new UUID(0, 1), config);
        cues.automatic(true);
        for (int frame = 1; frame < 10; frame++) {
            assertTrue(cues.idle(config, true));
        }
        assertFalse(cues.idle(config, true));
        cues.sync(new UUID(0, 1), config);
        assertFalse(cues.idle(config, false));
        assertFalse(cues.idle(new BorderConfig(BorderConfig.Profile.LOW, null, null, null, null, null, null, 0, null, null, null, java.util.Map.of()), true));
        cues.show(List.of(TOWN), 8);
        assertFalse(cues.idle(config, true));
        cues.sync(new UUID(0, 2), config);
        assertTrue(cues.shown().isEmpty());
    }

    @Test
    void deniedFlashesWinOverOtherAnimationsAndAreNeverReplayed() {
        cues.play(List.of(spark(4), spark(0)), Paint.BLOCKED, BorderCues.Effect.DENIED);
        cues.play(List.of(spark(0)), Paint.OWN, BorderCues.Effect.CREATION);
        cues.play(List.of(spark(0)), Paint.OTHER, BorderCues.Effect.CROSSING);
        List<Paint> paints = new ArrayList<>();
        cues.due(true, next -> paints.add(next.paint()));
        assertTrue(paints.isEmpty());
        cues.due(false, next -> paints.add(next.paint()));
        assertEquals(List.of(Paint.BLOCKED), paints);
        cues.advance();
        cues.advance();
        cues.due(false, next -> paints.add(next.paint()));
        cues.due(false, next -> paints.add(next.paint()));
        assertEquals(List.of(Paint.BLOCKED, Paint.BLOCKED), paints);
    }

    @Test
    void idleFramesSleepAfterOneClearAndCanWakeAgain() {
        assertFalse(cues.begin(false));
        assertTrue(cues.begin(true));
        assertTrue(cues.begin(false));
        assertFalse(cues.begin(false));
        cues.show(List.of(TOWN), 1);
        assertTrue(cues.begin(false));
        assertEquals(20, cues.remaining(TOWN));
        pass(1);
        assertEquals(0, cues.remaining(TOWN));
        assertTrue(cues.begin(false));
        assertFalse(cues.begin(false));
    }

    @Test
    void visibleListIsReusedUntilMembershipChanges() {
        cues.steady(List.of(TOWN, FARM));
        cues.cross(FARM, 2);
        List<DomainId> initial = cues.cued();
        assertEquals(List.of(FARM, TOWN), initial);
        pass(0.5);
        assertSame(initial, cues.cued());
        cues.show(List.of(FARM), 1);
        assertEquals(List.of(TOWN), cues.cued());
        pass(1);
        assertEquals(initial, cues.cued());
        pass(0.5);
        assertEquals(List.of(TOWN, FARM), cues.cued());
        cues.steady(List.of(FARM));
        assertEquals(List.of(FARM), cues.cued());
        cues.silence();
        assertEquals(List.of(), cues.cued());
    }

    private void pass(double seconds) {
        for (int i = 0; i < Math.round(seconds * 20 / BorderCues.STEP_TICKS); i++) {
            cues.advance();
        }
    }

    @Test
    void disappearsAfterAFewSeconds() {
        assertTrue(cues.approach(TOWN, 3));
        pass(2.9);
        assertEquals(List.of(TOWN), cues.cued());
        pass(0.1);
        assertEquals(List.of(), cues.cued());
    }

    @Test
    void remindsAgainOnlyAfterGoingFarAway() {
        cues.approach(TOWN, 3);
        pass(5);
        cues.forget(id -> false);
        assertFalse(cues.approach(TOWN, 3), "一直在附近，不再提示");
        assertEquals(List.of(), cues.cued());
        cues.forget(TOWN::equals);
        assertTrue(cues.approach(TOWN, 3), "走远之后再回来");
    }

    /// 每次穿过都再流动几秒，也算提示过了。
    @Test
    void everyCrossingKeepsTheBorderFlowing() {
        cues.cross(TOWN, 3);
        assertFalse(cues.approach(TOWN, 3), "刚走出来，不用马上再提示一次");
        pass(2);
        assertTrue(cues.front(TOWN) > 10);
        double before = cues.front(TOWN);
        cues.cross(TOWN, 3);
        assertTrue(cues.front(TOWN) >= before, "已经在流动的不从头展开");
        pass(2.9);
        assertEquals(List.of(TOWN), cues.cued());
        pass(0.1);
        assertEquals(List.of(), cues.cued());
        cues.cross(TOWN, 3);
        assertEquals(List.of(TOWN), cues.cued());
    }

    /// 正在收回的时候又穿过一次：从收到的地方重新展开，不会先跳出去再跳回来。
    @Test
    void crossingWhileFoldingUnfoldsFromThere() {
        cues.cross(TOWN, 3);
        pass(2.5);
        double folded = cues.front(TOWN);
        cues.cross(TOWN, 3);
        assertEquals(folded, cues.front(TOWN), 3.3);
        pass(0.1);
        assertTrue(cues.front(TOWN) > folded);
    }

    /// 编辑时停止自动提示，玩家主动点开的留着；主动点开的不再重复画。
    @Test
    void shownBordersAreSeparateFromCues() {
        cues.approach(TOWN, 3);
        cues.approach(FARM, 3);
        cues.show(List.of(TOWN), 20);
        assertEquals(List.of(FARM), cues.cued());
        cues.silence();
        assertEquals(List.of(), cues.cued());
        assertEquals(List.of(TOWN), cues.shown());
        pass(20);
        assertEquals(List.of(), cues.shown());
    }

    /// 从最近的地方展开，结束前收回来。
    @Test
    void bordersUnfoldAndFold() {
        cues.approach(TOWN, 5);
        double first = cues.front(TOWN);
        pass(0.5);
        assertTrue(first < 5 && cues.front(TOWN) > first, first + " " + cues.front(TOWN));
        pass(1);
        assertTrue(cues.front(TOWN) > 32, "一秒多就展开到 32 格");
        pass(3);
        assertTrue(cues.front(TOWN) < 32, "快结束了，远处的先消失");
        pass(0.5);
        assertEquals(0, cues.front(TOWN));
        cues.show(List.of(FARM), 30);
        pass(3.5);
        assertTrue(cues.front(FARM) > 96);
    }

    /// 光点的高度跟着提示一起结束，下一次重新决定。
    @Test
    void heightsEndWithTheCue() {
        cues.cross(TOWN, 3);
        cues.level(TOWN, 90.0);
        pass(2.9);
        assertEquals(Map.of(TOWN, 90.0), cues.heights());
        cues.cross(TOWN, 3);
        cues.level(TOWN, null);
        assertEquals(Map.of(), cues.heights(), "从地面走出来");
        cues.level(TOWN, 80.0);
        pass(3);
        assertEquals(Map.of(), cues.heights());
        cues.cross(TOWN, 3);
        cues.level(TOWN, 80.0);
        cues.silence();
        assertEquals(Map.of(), cues.heights());
    }

    @Test
    void steadyBordersNeverEnd() {
        cues.steady(List.of(TOWN));
        pass(100);
        assertEquals(List.of(TOWN), cues.cued());
    }

    @Test
    void sparksAreSentOnceAtTheirTime() {
        List<Integer> sent = new ArrayList<>();
        cues.play(List.of(spark(0), spark(6), spark(40)), Paint.OWN, BorderCues.Effect.CROSSING);
        for (int i = 0; i < 4; i++) {
            cues.due(false, next -> sent.add(next.spark().delay()));
            cues.advance();
        }
        assertEquals(List.of(0, 6), sent);
        cues.play(List.of(), Paint.OWN, BorderCues.Effect.CROSSING);
        pass(5);
        cues.due(false, next -> sent.add(next.spark().delay()));
        assertEquals(List.of(0, 6), sent, "新的效果代替还没有放完的");
    }

    private static Flow.Spark spark(int delay) {
        return new Flow.Spark(delay, 0, 0, 0, 0, 0, 0, 10, 1);
    }
}
