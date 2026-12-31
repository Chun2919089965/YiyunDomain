package cn.chlchun.yiyundomain.paper.border;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.LeasePlan;
import cn.chlchun.yiyundomain.core.model.MarketListing;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.paper.session.PlayerNames;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BorderSceneTest {
    @Test
    void onlyLivePublicSalesChangeGuestColors() {
        Domain town = top("town", ALICE, column(0, 0, 63, 63));
        Domain room = Fixtures.child("room", town, column(1, 1, 3, 3));
        var snapshot = Fixtures.snapshot(town, room);
        assertEquals(Paint.CHILD, Paint.of(snapshot, room, ALICE));
        assertEquals(Paint.OTHER, Paint.of(snapshot, room, BOB));
        var price = cn.chlchun.yiyundomain.core.model.Money.of("100");
        var record = DomainRecord.of(town);
        var open = record.withSale(new cn.chlchun.yiyundomain.core.model.SaleListing(town.id(), price, null, false, NOW, null));
        var direct = record.withSale(new cn.chlchun.yiyundomain.core.model.SaleListing(town.id(), price, BOB, false, NOW, null));
        var expired = record.withSale(new cn.chlchun.yiyundomain.core.model.SaleListing(town.id(), price, null, false,
                java.time.Instant.EPOCH, java.time.Instant.EPOCH.plusSeconds(1)));
        assertEquals(Paint.SALE, Paint.of(Fixtures.snapshot(open), town, BOB));
        assertEquals(Paint.OWN, Paint.of(Fixtures.snapshot(open), town, ALICE));
        assertEquals(Paint.OTHER, Paint.of(Fixtures.snapshot(direct), town, BOB));
        assertEquals(Paint.OTHER, Paint.of(Fixtures.snapshot(expired), town, BOB));
        assertEquals(price, BorderScene.offer(open, BOB, NOW).price());
        assertNull(BorderScene.offer(direct, BOB, NOW));
        assertNull(BorderScene.offer(expired, BOB, NOW));
    }

    @Test
    void publicRentalPriceStopsWhenTheMinimumTermNoLongerFits() {
        var town = top("town", ALICE, column(0, 0, 63, 63));
        var room = Fixtures.child("room", town, column(1, 1, 12, 12)).withSettings(DomainSettings.INDEPENDENT, NOW);
        var rental = Rental.terms(room.id(), Money.of("35"), Duration.ofDays(1), 8, true, null, 4, false);
        var plan = new LeasePlan(2, 8, NOW.plus(Duration.ofDays(3)), true, Duration.ZERO, Duration.ZERO, false);
        var record = DomainRecord.of(room).withRental(rental.offered(MarketListing.open(NOW, Duration.ZERO, null), plan));
        var offer = BorderScene.offer(record, BOB, NOW);
        assertEquals(rental.period(), offer.period());
        assertEquals(NOW.plus(Duration.ofDays(1)).toEpochMilli() + 1, offer.refreshAt());
        assertNull(BorderScene.offer(record, BOB, NOW.plus(Duration.ofDays(2))));
        var privateOffer = record.withRental(rental.offered(MarketListing.open(NOW, Duration.ZERO, BOB), plan));
        assertNull(BorderScene.offer(privateOffer, BOB, NOW));
    }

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
