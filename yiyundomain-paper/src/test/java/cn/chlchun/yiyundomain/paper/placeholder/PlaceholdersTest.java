package cn.chlchun.yiyundomain.paper.placeholder;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.CAROL;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.snapshot;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.paper.config.MainConfig.PlaceholderSection;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class PlaceholdersTest {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_INSTANT;
    private static final PlaceholderSection FORMAT = new PlaceholderSection("Wild", "None", "∞", "OK", "No", "yyyy-MM-dd");

    private DomainValues values(DomainSnapshot snapshot, UUID player) {
        return new DomainValues(snapshot, player, new PlaceholderView.Position(WORLD, "world", 5, 5, 5, Locale.US), FORMAT, DATE, UUID::toString);
    }

    private static String plain(Component value) {
        return PlainTextComponentSerializer.plainText().serialize(value);
    }

    @Test
    void registeredKeysAndWildernessKeepLegacyValues() {
        assertEquals(57, Placeholders.keys().size());
        assertEquals(57, Set.copyOf(Placeholders.keys()).size());
        assertEquals(7, Placeholders.GLOBAL.size());
        var suggestions = Placeholders.papiKeys(Fixtures.flags());
        assertTrue(suggestions.contains("%yiyundomain_can_raw_build.break%"));
        assertTrue(suggestions.contains("%yiyundomain_env_explosion.tnt%"));
        assertFalse(suggestions.contains("%yiyundomain_can_explosion.tnt%"));
        assertFalse(suggestions.contains("%yiyundomain_env_explosion%"));
        var wild = values(Fixtures.empty(), BOB);
        for (String key : List.of("owner", "domain", "role", "state", "members", "size", "domain_id", "rent_price")) {
            assertEquals(Component.empty(), wild.value(key), key);
        }
        assertEquals("Wild", plain(wild.value("domain_or_wilderness")));
        assertEquals("false", plain(wild.value("in_domain")));
        assertEquals("false", plain(wild.value("is_owner")));
        assertEquals("false", plain(wild.value("for_rent")));
    }

    @Test
    void hierarchySeparatesDirectMembershipFromInheritedRole() {
        var town = top("Town", ALICE, box(0, 0, 0, 30, 30, 30));
        var home = child("Home", town, box(1, 1, 1, 20, 20, 20));
        var room = child("Room", home, box(3, 3, 3, 6, 6, 6));
        var graph = snapshot(DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW)), DomainRecord.of(home), DomainRecord.of(room));
        var here = values(graph, BOB);
        DomainValues.KEYS.forEach(here::value);
        TradeValues.KEYS.forEach(here::value);
        assertEquals("Town / Home / Room", plain(here.value("domain_path")));
        assertEquals("Town", plain(here.value("domain_root")));
        assertEquals("Home", plain(here.value("domain_parent")));
        assertEquals("2", plain(here.value("domain_depth")));
        assertEquals("16", plain(here.value("domain_area")));
        assertEquals("64", plain(here.value("domain_volume")));
        assertEquals("MEMBER", plain(here.value("role_key")));
        assertEquals("false", plain(here.value("is_member")));
        assertEquals("OWNER", plain(values(graph, ALICE).value("role_key")));
        var flat = town.amend(editor -> editor.shape(DomainShape.flat(0, 0, 7, 7)));
        var surface = values(snapshot(flat), ALICE);
        assertEquals("FLAT", plain(surface.value("domain_mode_key")));
        assertEquals("None", plain(surface.value("domain_parent")));
        assertEquals("", plain(surface.value("domain_volume")));
        assertEquals("64", plain(surface.value("domain_area")));
    }

    @Test
    void flagsHaveSeparateKindsAndRawValues() {
        var graph = snapshot(top("Home", ALICE, box(0, 0, 0, 15, 15, 15)));
        var viewer = values(graph, BOB);
        assertEquals("can_raw", Placeholders.rulePrefix("can_raw_build.break"));
        assertEquals("env_raw", Placeholders.rulePrefix("env_raw_explosion.tnt"));
        assertEquals("false", plain(viewer.rule("can_raw", "build.break")));
        assertEquals("No", plain(viewer.rule("can", "build.break")));
        assertEquals("OK", plain(values(graph, ALICE).rule("can", "build.break")));
        assertEquals("false", plain(viewer.rule("env_raw", "explosion.tnt")));
        assertNull(viewer.rule("env", "build.break"));
        assertNull(viewer.rule("can", "explosion.tnt"));
        assertNull(viewer.rule("can", "missing"));
        assertNull(viewer.rule("can", "bad key"));
    }

    @Test
    void onlyVisibleLiveOffersArePricedAndOnlyPublicListingsCount() {
        var lot = top("Lot", ALICE, box(1, 1, 1, 7, 7, 7));
        var sale = DomainRecord.of(lot).withSale(new SaleListing(lot.id(), Money.of("30.50"), BOB, false, NOW, NOW.plusSeconds(10)));
        var market = new TradeValues();
        assertEquals(0, market.market(snapshot(sale), NOW).sales());
        assertEquals("30.5", plain(TradeValues.value("sale_price", sale, BOB, NOW, DATE)));
        assertEquals("", plain(TradeValues.value("sale_price", sale, CAROL, NOW, DATE)));
        assertEquals("false", plain(TradeValues.value("for_sale", sale, BOB, NOW.plusSeconds(10), DATE)));
        var listed = sale.withSale(new SaleListing(lot.id(), Money.of("9"), null, false, NOW, NOW.plusSeconds(5)));
        var graph = snapshot(listed);
        assertEquals(1, market.market(graph, NOW).sales());
        assertEquals(0, market.market(graph, NOW.plusSeconds(5)).sales());
    }

    @Test
    void leaseReplacesResidentsAndHidesDatesFromOthers() {
        var town = top("Town", ALICE, box(0, 0, 0, 30, 30, 30));
        var room = child("Room", town, box(1, 1, 1, 20, 20, 20)).withSettings(DomainSettings.INDEPENDENT, NOW);
        var rental = Rental.terms(room.id(), Money.of("50"), Duration.ofDays(1), 3, false, null, 2, false);
        var offer = DomainRecord.of(room).withMember(Member.of(room.id(), CAROL, NOW)).withRental(rental);
        var graph = snapshot(DomainRecord.of(town), offer);
        var market = new TradeValues();
        assertEquals(1, market.market(graph, NOW).rentals());
        assertEquals("50", plain(TradeValues.value("rent_price", offer, BOB, NOW, DATE)));
        var lease = Lease.starting(BOB, RuleSet.EMPTY, NOW, NOW.plusSeconds(72), false);
        var leased = offer.withRental(rental.with(lease));
        var after = graph.apply(ChangeSet.upsert(leased));
        assertEquals(1, graph.joinedCount(CAROL));
        assertEquals(0, after.joinedCount(CAROL));
        assertEquals(1, after.joinedCount(BOB));
        assertEquals(leased.residents().size(), leased.residentCount());
        assertEquals(0, market.market(after, NOW).rentals());
        assertEquals("", plain(TradeValues.value("rent_price", leased, BOB, NOW, DATE)));
        assertEquals("72", plain(TradeValues.value("lease_remaining_seconds", leased, BOB, NOW, DATE)));
        assertEquals("0", plain(TradeValues.value("lease_remaining_seconds", leased, BOB, NOW.plusSeconds(80), DATE)));
        assertEquals(lease.expiresAt().toString(), plain(TradeValues.value("lease_expire", leased, ALICE, NOW, DATE)));
        for (String key : List.of("lease_remaining", "lease_expire", "lease_remaining_seconds")) {
            assertEquals(Component.empty(), TradeValues.value(key, leased, CAROL, NOW, DATE));
        }
    }

    @Test
    void populationsTrackServerArchiveAndRemovalWithoutChangingOldSnapshots() {
        var local = top("Local", ALICE, box(0, 0, 0, 8, 8, 8));
        var remote = top("Remote", BOB, local.bounds()).amend(editor -> editor.place(new ServerId("other"), WORLD));
        var record = DomainRecord.of(local).withMember(Member.of(local.id(), BOB, NOW));
        var graph = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE, SERVER)
                .apply(ChangeSet.upsertAll(List.of(record, DomainRecord.of(remote))));
        assertEquals(1, graph.localInWorldCount());
        assertEquals(2, graph.networkInWorldCount());
        var archived = local.amend(editor -> editor.state(DomainState.ARCHIVED, Set.of(), NOW));
        var after = graph.apply(ChangeSet.upsert(record.withDomain(archived)));
        assertEquals(0, after.localInWorldCount());
        assertEquals(1, after.networkInWorldCount());
        assertEquals(0, after.joinedCount(BOB));
        assertEquals(1, graph.joinedCount(BOB));
        assertEquals(1, after.viewFrom(remote.server()).localInWorldCount());
        assertEquals(0, after.apply(ChangeSet.builder().remove(remote.id()).build()).networkInWorldCount());
    }

    @Test
    void usageIsSharedOnlyWithinTheSameSnapshotWorldAndCountingRules() {
        var view = new PlaceholderView();
        var home = top("Home", ALICE, box(0, 0, 0, 8, 8, 8));
        var graph = snapshot(home);
        var usage = view.usage(graph, ALICE, WORLD, LimitProfile.UNLIMITED);
        assertSame(usage, view.usage(graph, ALICE, WORLD, LimitProfile.UNLIMITED));
        assertEquals(0, view.usage(graph, ALICE, Fixtures.WORLD_2, LimitProfile.UNLIMITED).here());
        var after = graph.apply(ChangeSet.builder().remove(home.id()).build());
        assertEquals(0, view.usage(after, ALICE, WORLD, LimitProfile.UNLIMITED).area());
        assertEquals("∞", plain(QuotaValues.value("owned_remaining", LimitProfile.UNLIMITED, () -> usage, "∞")));
        assertEquals("0", plain(QuotaValues.value("area_percent", LimitProfile.UNLIMITED, () -> usage, "∞")));
        var limits = new LimitProfile(LimitProfile.Range.ANY, LimitProfile.Range.ANY, LimitProfile.Range.ANY,
                0, 100, 3, 5, 10, 2, LimitProfile.CountScope.SERVER, true, 300, 0, 2, 3);
        assertEquals("1", plain(QuotaValues.value("owned_remaining", limits, () -> usage, "∞")));
        assertEquals("27", plain(QuotaValues.value("area_percent", limits, () -> usage, "∞")));
        assertEquals("10", plain(QuotaValues.value("owned_limit", limits, () -> fail("unnecessary lookup"), "∞")));
        var over = new DomainRules.Usage(15, 5, 400, 15);
        assertEquals("133.3", plain(QuotaValues.value("area_percent", limits, () -> over, "∞")));
        assertEquals("0", plain(QuotaValues.value("owned_remaining", limits, () -> over, "∞")));
        var zero = new LimitProfile(LimitProfile.Range.ANY, LimitProfile.Range.ANY, LimitProfile.Range.ANY,
                0, 100, 3, 5, 0, 0, LimitProfile.CountScope.WORLD, false, 0, 0, 2, 3);
        assertEquals("100", plain(QuotaValues.value("area_percent", zero, () -> usage, "∞")));
        assertEquals("0", plain(QuotaValues.value("owned_remaining", zero, () -> usage, "∞")));
    }
}
