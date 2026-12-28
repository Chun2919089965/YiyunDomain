package cn.chlchun.yiyundomain.paper.border;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.paper.session.PlayerNames;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BorderSceneTest {
    @Test
    void onlyVisibleChangesInvalidateGeometryAndRenameOnlyInvalidatesLabels() {
        Domain town = top("town", ALICE, column(0, 0, 63, 63));
        Domain other = top("other", BOB, column(256, 256, 300, 300));
        DomainSnapshot snapshot = Fixtures.snapshot(town);
        var players = new PlayerNames(Map.of(ALICE, "Alice"));
        BorderScene scene = new BorderScene();
        var visible = List.of(town.id());
        scene.update(snapshot, players, WORLD, BOB, visible, List.of(), true);
        var shapes = scene.frames;
        var titles = scene.titles;
        scene.update(snapshot, players, WORLD, BOB, visible, List.of(), true);
        assertSame(shapes, scene.frames);
        assertSame(titles, scene.titles);
        snapshot = snapshot.apply(ChangeSet.upsert(DomainRecord.of(other)));
        scene.update(snapshot, players, WORLD, BOB, visible, List.of(), true);
        assertSame(shapes, scene.frames);
        assertSame(titles, scene.titles);
        Domain renamed = town.update(NOW, editor -> editor.name("updated"));
        snapshot = snapshot.apply(ChangeSet.upsert(DomainRecord.of(renamed)));
        scene.update(snapshot, players, WORLD, BOB, visible, List.of(), true);
        assertEquals(shapes, scene.frames);
        assertNotEquals(titles, scene.titles);
        snapshot = snapshot.apply(ChangeSet.upsert(DomainRecord.of(renamed.withBounds(column(0, 0, 70, 70), NOW))));
        scene.update(snapshot, players, WORLD, BOB, visible, List.of(), false);
        assertNotEquals(shapes, scene.frames);
        assertTrue(scene.titles.isEmpty());
        snapshot = snapshot.apply(ChangeSet.builder().remove(town.id()).build());
        scene.update(snapshot, players, WORLD, BOB, visible, List.of(), true);
        assertTrue(scene.frames.isEmpty());
        assertTrue(scene.titles.isEmpty());
    }
}
