/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.transfer;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.child;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainStore;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/// JSON 导入：有问题的领地只影响自己和它的子领地，重复导入不会重复创建。
class RecordImportTest {

    private static final class MemoryStore implements DomainStore {
        @Override
        public List<DomainRecord> loadAll() {
            return List.of();
        }

        @Override
        public void commit(DomainSnapshot before, Commit commit) {
        }
    }

    private DomainWriter writer;

    private RecordImport start(DomainSnapshot initial) {
        writer = new DomainWriter(new MemoryStore(), initial, Clock.fixed(NOW, ZoneOffset.UTC), 64);
        writer.start();
        return new RecordImport(writer, SERVER, DomainRules.defaults());
    }

    @AfterEach
    void stop() throws InterruptedException {
        assertTrue(writer.stop(Duration.ofSeconds(10)));
    }

    private static List<DomainRecord> records(Domain... domains) {
        return Arrays.stream(domains).map(DomainRecord::of).toList();
    }

    @Test
    void importedChildrenCanCrossSeamsButNotHolesOrEqualTheirParent() {
        RecordImport imports = start(Fixtures.empty());
        Domain base = top("Town", ALICE, column(0, 0, 7, 15));
        Domain town = base.amend(edit -> edit.shape(base.shape().add("annex", column(8, 0, 15, 7))));
        Domain crossing = child("Crossing", town, column(4, 0, 11, 3));
        Domain outside = child("Outside", town, column(4, 8, 11, 11));
        Domain equal = child("Equal", town, town.bounds()).amend(edit -> edit.shape(town.shape()));
        var checked = imports.check(records(town, crossing, outside, equal));
        assertEquals(records(town, crossing), checked.accepted());
        assertEquals(List.of(RecordImport.Problem.PARENT, RecordImport.Problem.PARENT),
                checked.skipped().stream().map(RecordImport.Skipped::problem).toList());
    }

    @Test
    void activeLeaseCannotBeImportedWithoutItsLedger() {
        RecordImport imports = start(Fixtures.empty());
        Domain town = top("Town", ALICE, column(0, 0, 63, 63));
        Domain shop = child("Shop", town, ALICE, column(5, 5, 10, 10)).withSettings(DomainSettings.INDEPENDENT, NOW);
        Rental rental = Rental.terms(shop.id(), Money.of("10"), Duration.ofHours(1), 2, true, null, 0, false)
                .with(Lease.starting(BOB, RuleSet.EMPTY, NOW, NOW.plusSeconds(3600), true));
        var checked = imports.check(List.of(DomainRecord.of(town), DomainRecord.of(shop).withRental(rental)));
        assertEquals(RecordImport.Problem.ACTIVE_CONTRACT, checked.skipped().getFirst().problem());
        assertEquals(List.of(DomainRecord.of(town)), checked.accepted());
    }

    @Test
    void parentsAreImportedFirstAndASecondRunChangesNothing() throws Exception {
        RecordImport imports = start(Fixtures.empty());
        Domain town = top("Town", ALICE, column(0, 0, 63, 63));
        Domain shop = child("Shop", town, BOB, column(5, 5, 10, 10));
        // 文件里的顺序和层级无关。
        RecordImport.Checked done = imports.run(Actor.console("test"), records(shop, town), List.of(), SideEffects.NONE).get(10, TimeUnit.SECONDS).value();
        assertEquals(List.of("Town", "Shop"), done.accepted().stream().map(record -> record.domain().name()).toList());
        assertEquals(town.id(), writer.snapshot().byName("shop").orElseThrow().parentId());
        assertEquals(List.of(RecordImport.Problem.EXISTS, RecordImport.Problem.EXISTS),
                imports.check(records(town, shop)).skipped().stream().map(RecordImport.Skipped::problem).toList());
    }

    @Test
    void problemsOnlyAffectTheDomainAndItsChildren() {
        Domain existing = top("Existing", ALICE, column(0, 0, 9, 9));
        RecordImport imports = start(Fixtures.snapshot(existing));
        Domain overlapping = top("Overlapping", BOB, column(5, 5, 20, 20));
        Domain orphan = child("Orphan", overlapping, column(6, 6, 8, 8));
        Domain sameName = top("EXISTING", BOB, column(100, 100, 109, 109));
        Domain good = top("Good", BOB, column(200, 200, 209, 209));
        RecordImport.Checked checked = imports.check(records(overlapping, orphan, sameName, good));
        assertEquals(List.of("Good"), checked.accepted().stream().map(record -> record.domain().name()).toList());
        assertEquals(Map.of("Overlapping", RecordImport.Problem.OVERLAP, "Orphan", RecordImport.Problem.PARENT,
                "EXISTING", RecordImport.Problem.NAME_TAKEN),
                checked.skipped().stream().collect(Collectors.toMap(RecordImport.Skipped::name, RecordImport.Skipped::problem)));
    }

    @Test
    void domainsInsideTheSameFileMustNotOverlapEither() {
        RecordImport imports = start(Fixtures.empty());
        RecordImport.Checked checked = imports.check(records(top("A", ALICE, column(0, 0, 9, 9)), top("B", BOB, column(9, 9, 15, 15))));
        assertEquals(1, checked.accepted().size());
        assertEquals(RecordImport.Problem.OVERLAP, checked.skipped().getFirst().problem());
    }

    /// 身份先于领地导入；自己改过的身份不被覆盖，重名的加编号。
    @Test
    void rolesAreMergedIntoTheOwnersBook() throws Exception {
        RoleBook stock = Fixtures.empty().roles(ALICE);
        RoleBook own = stock.with(new MemberRole(new RoleId("mine"), "工人", "minecraft:brick", RuleSet.EMPTY)).withVersion(4);
        RecordImport imports = start(Fixtures.empty().apply(ChangeSet.builder().roles(own).build()));
        RoleBook saved = new RoleBook(ALICE, 9, null, List.of(stock.roles().getFirst().withName("别的名字"),
                new MemberRole(new RoleId("saved"), "工人", "minecraft:brick", RuleSet.EMPTY)));
        Domain town = top("Town", ALICE, column(0, 0, 9, 9));
        DomainRecord record = DomainRecord.of(town).withMember(Member.of(town.id(), BOB, NOW).withRole(new RoleId("saved")));
        assertEquals(1, imports.run(Actor.console("test"), List.of(record), List.of(saved, new RoleBook(BOB, 7, null, saved.roles())),
                SideEffects.NONE).get(10, TimeUnit.SECONDS).value().accepted().size());
        RoleBook merged = writer.snapshot().roles(ALICE);
        assertEquals(5, merged.version());
        assertEquals(stock.roles().getFirst(), merged.roles().getFirst());
        assertEquals("工人-2", writer.snapshot().role(writer.snapshot().member(town.id(), BOB)).name());
        assertEquals(saved.roles(), writer.snapshot().roles(BOB).roles());
    }
}
