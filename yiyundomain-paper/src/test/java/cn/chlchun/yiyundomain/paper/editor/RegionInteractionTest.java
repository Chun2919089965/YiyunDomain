package cn.chlchun.yiyundomain.paper.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.edit.Ray;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Preferences.Labels;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.paper.config.BorderConfig.LabelDistances;
import cn.chlchun.yiyundomain.paper.editor.RegionHints.Detail;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RegionInteractionTest {
    private static final Cuboid HOME = new Cuboid(0, 0, 0, 7, 7, 7);
    private static final DomainShape SHAPE = DomainShape.of(HOME).add("annex", new Cuboid(8, 0, 0, 15, 7, 7))
            .add("roof", new Cuboid(0, 8, 0, 7, 15, 7));

    @Test
    void sightCanLeaveTheCurrentRegionButNeverPassesAnObstruction() {
        Ray east = new Ray(4, 3, 2, 1, 0, 0);
        assertEquals(2, new Pointer.Sight(east, 20).region(SHAPE));
        assertEquals(1, new Pointer.Sight(east, 2).region(SHAPE));
        assertEquals(3, new Pointer.Sight(new Ray(4, 3, 2, 0, 1, 0), 7).region(SHAPE));
        var above = new Pointer.Sight(new Ray(-4, 100, 2, 1, 0, 0), 12);
        assertEquals(0, above.region(SHAPE));
        assertEquals(1, above.region(DomainShape.flat(HOME)));
        assertEquals(0, new Pointer.Sight(new Ray(-4, 3, 2, 1, 0, 0), 2).region(SHAPE));
    }

    @Test
    void returningFromThePickerPreservesTheDraftAndRejectsStaleVersions() {
        var state = new EditorState();
        var domain = Fixtures.top("home", Fixtures.ALICE, HOME);
        var work = RegionDraft.edit(domain);
        var snapshot = Fixtures.snapshot(domain);
        var chosen = new ArrayList<Integer>();
        state.previewRegions(work, chosen::add);
        state.leave(state::returned);
        assertTrue(state.previewCurrent(domain.world(), snapshot));
        assertFalse(state.previewCurrent(UUID.randomUUID(), snapshot));
        assertFalse(state.previewCurrent(domain.world(), Fixtures.snapshot(domain.withBounds(HOME.expand(2, 2), Fixtures.NOW))));
        state.pickRegion(1, true);
        assertEquals(1, state.lockedRegion());
        state.pickRegion(1, true);
        assertEquals(0, state.lockedRegion());
        state.pickRegion(1, false);
        assertEquals(List.of(1), chosen);
        assertFalse(state.previewing());
        assertTrue(state.drafts().isEmpty());
    }

    @Test
    void focusRespectsPersonalLimitsAndDistanceBreakpoints() {
        var ranges = new LabelDistances(12, 32, 64);
        assertEquals(Detail.FULL, RegionHints.detail(ranges, Labels.FULL, 12, false));
        assertEquals(Detail.NORMAL, RegionHints.detail(ranges, Labels.FULL, 32, false));
        assertEquals(Detail.SHORT, RegionHints.detail(ranges, Labels.FULL, 64, false));
        assertEquals(Detail.HIDDEN, RegionHints.detail(ranges, Labels.FULL, 65, false));
        assertEquals(Detail.FULL, RegionHints.detail(ranges, Labels.FULL, 65, true));
        assertEquals(Detail.SHORT, RegionHints.detail(ranges, Labels.COMPACT, 2, true));
        assertEquals(Detail.HIDDEN, RegionHints.detail(ranges, Labels.OFF, 2, true));
    }

    @Test
    void flatAndVolumeDeltasCountOnlyRealChanges() {
        var growth = ResizeFeedback.between(HOME, HOME.moveFace(Face.EAST, 4), true);
        assertEquals(Face.EAST, growth.face());
        assertEquals(4, growth.steps());
        assertEquals(32, growth.measure(growth.added()));
        assertTrue(growth.removed().isEmpty());
        assertNull(ResizeFeedback.between(HOME, HOME.moveFace(Face.UP, 2), true));
        var shrink = ResizeFeedback.between(HOME, HOME.moveFace(Face.DOWN, -2), false);
        assertEquals(-2, shrink.steps());
        assertEquals(128, shrink.measure(shrink.removed()));
        var move = ResizeFeedback.between(HOME, new Cuboid(2, 0, 0, 9, 7, 7), false);
        assertNull(move.face());
        assertEquals(128, move.measure(move.added()));
        assertEquals(128, move.measure(move.removed()));
    }
}
