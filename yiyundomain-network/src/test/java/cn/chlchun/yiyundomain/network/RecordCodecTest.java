/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.BOB;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.CAROL;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.SERVER;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.WORLD;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.newId;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.Quota;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.Authority;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.AdminScope;
import cn.chlchun.yiyundomain.core.service.DomainAction;
import cn.chlchun.yiyundomain.core.service.LeaseRef;
import cn.chlchun.yiyundomain.core.model.RenewalLimit;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/// 编解码必须无损：对账只比较版本号，内容有偏差不会被发现。
class RecordCodecTest {
    @Test
    void mapConsentIsOptionalForOlderMessages() {
        var look = new Appearance.MapLook("home", "", "", -1, false, false, false, false, ALICE);
        roundTrip(look, Appearance.MapLook.class);
        var legacy = RecordCodec.encode(look, Appearance.MapLook.class).getAsJsonObject();
        legacy.remove("publishedBy");
        assertEquals(new Appearance.MapLook("home", "", "", -1, false, false, false, false),
                RecordCodec.decode(legacy, Appearance.MapLook.class));
    }


    private static <T> void roundTrip(T value, Class<T> type) {
        String text = RecordCodec.encode(value, type).toString();
        assertEquals(value, RecordCodec.decode(JsonParser.parseString(text), type), text);
    }

    @Test
    void terrainPreferenceSurvivesBroadcast() {
        var preferences = Preferences.DEFAULT.withLabels(Preferences.Labels.OFF).withTerrain(Preferences.Terrain.OFF).withLanguage("ja_JP");
        roundTrip(new Message.PreferencesChanged(ALICE, preferences), Message.class);
    }

    private static DomainRecord full() {
        Domain town = top("城镇_Town", ALICE, column(-100, -100, 99, 99));
        Domain rich = town.update(NOW.plusMillis(7), e -> e
                .displayName("<gold>城镇 😀")
                .appearance(new Appearance("minecraft:chest", "描述 '引号' \\ \"", null, "",
                        new Appearance.MapLook("庭院", "#AABBCC", "", 20, true, false, true, false)))
                .teleport(new Position(1.1, 64.5, -3.7500001, 90.1f, -12.25f))
                .envRules(RuleSet.builder().allow(BuiltinFlags.EXPLOSION).build())
                .guestRules(RuleSet.builder().deny(BuiltinFlags.BUILD).allow(FlagKey.of("gone-addon", "spell")).build())
                .attachments(town.attachments().put("addon", "a", "1").put("other", "b", "二")));
        return DomainRecord.of(rich)
                .withMember(new Member(town.id(), BOB, new RoleId("builder"), true, RuleSet.EMPTY, NOW, NOW.plusSeconds(60)))
                .withMember(Member.of(town.id(), CAROL, NOW))
                .withSale(new SaleListing(town.id(), Money.of("12.50"), BOB, true, NOW, null))
                .withUpkeep(Upkeep.none(town.id()).owing(Money.of("0.01"), NOW));
    }

    @Test
    void recordsSurviveUnchanged() {
        roundTrip(Actor.plugin("magic").via(SERVER, Actor.Mode.REMOTE, true), Actor.class);
        roundTrip(full(), DomainRecord.class);
        var source = full();
        roundTrip(source.withDomain(source.domain().amend(edit -> edit.shape(source.domain().shape().asFlat(-64, 319)))), DomainRecord.class);
        SideEffects effects = SideEffects.builder()
                .send(InboxEntry.of(ALICE, Notice.of("yiyundomain.notice.x").text("a", "b"), NOW).forRequest(BOB))
                .request(new DomainRequest(BOB, DomainRequest.Kind.PERMISSION, newId(), BOB, null, BuiltinFlags.BUILD, "", DomainRequest.Status.PENDING,
                        NOW, NOW.plusSeconds(1), null, null))
                .template(new Template(TemplateId.random(), ALICE, "t", RuleSet.EMPTY)).quota(new Quota(ALICE, -1, 5)).build();
        DomainRecord record = full();
        roundTrip(new Message.Changed(List.of(record), Map.of(newId(), 3L), List.of(new RoleBook(ALICE, 2, RoleId.VISITOR,
                List.of(new MemberRole(RoleId.random(), "工人", "minecraft:brick", RuleSet.builder().allow(BuiltinFlags.CONTAINER).build())))), effects), Message.class);
    }

    @Test
    void groupAndIndividualGrantsSurviveBroadcast() {
        var record = full();
        var team = new Authority.Team(java.util.UUID.randomUUID(), "crew", Map.of(BOB, Long.MAX_VALUE));
        var group = new Authority.Estate(java.util.UUID.randomUUID(), "district", 2, Set.of(Authority.Plot.of(record.domain())));
        var authority = Authority.EMPTY.update(team, false);
        var first = new Authority.Estate(group.id(), "district", 1, Set.of());
        var grants = authority.update(first, false).update(group, false).grant(List.of(
                new Authority.Binding(null, 0, group.id(), team.key(), null, BuiltinFlags.BUILD_BREAK, Long.MAX_VALUE),
                Authority.Binding.at(record.domain(), "player:" + BOB, null, BuiltinFlags.BUILD_PLACE, 1234567890123L)));
        var book = new RoleBook(ALICE, 2, null, List.of(), grants);
        roundTrip(new Message.Changed(List.of(record), Map.of(), List.of(book), SideEffects.NONE), Message.class);
    }

    @Test
    void changeMessagesAcceptStoredProtocolOnePayloadsWithoutWorldNames() {
        var change = new Message.Changed(List.of(full()), Map.of(), List.of(), SideEffects.NONE, Map.of(WORLD, "主世界"));
        roundTrip(change, Message.class);
        var original = RecordCodec.encode(change, Message.class).getAsJsonObject();
        original.remove("worlds");
        var decoded = assertInstanceOf(Message.Changed.class, RecordCodec.decode(original, Message.class));
        assertTrue(decoded.worlds().isEmpty());
        assertEquals(change.changed(), decoded.changed());
    }

    @Test
    void everyActionAndFailureCanBeSent() {
        DomainId id = newId();
        Actor actor = Actor.player(ALICE, "Alice").withScope(new AdminScope(false, Set.of(SERVER)));
        var shape = DomainShape.of(box(0, 0, 0, 5, 9, 9)).add("west", box(6, 0, 0, 9, 9, 4));
        List<DomainAction> actions = List.of(
                new DomainAction.Reshape(id, shape.asFlat(-64, 319), 3, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD, null),
                new DomainAction.Reshape(id, shape, 3, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD, null),
                new DomainAction.MapAppearance(id, 3, new Appearance.MapLook("海岸", "", "#FF0011", -1, true, true, false, false)),
                new DomainAction.MergeDomains(id, 3, newId(), 2, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD),
                new DomainAction.SeparateDomain(id, 3, 2, "west", LimitProfile.UNLIMITED, WorldBounds.OVERWORLD),
                new DomainAction.DeliveryHold(id, BOB, "waiting"),
                new DomainAction.SetAttachments(id, "addon", Map.of("a", Optional.of("1")), 3),
                new DomainAction.Resize(id, box(0, 0, 0, 1, 1, 1), null, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD),
                new DomainAction.Resize(id, box(0, 0, 0, 1, 1, 1), 5L, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD),
                new DomainAction.SetTeleport(id, null),
                new DomainAction.WithdrawRental(id, ALICE),
                new DomainAction.DeclineRental(id, BOB),
                new DomainAction.WithdrawSale(id, BOB),
                new DomainAction.SetAttachments(id, "addon", Map.of("a", Optional.of("1"), "b", Optional.empty())),
                new DomainAction.SetRules(id, new RuleSubject.Guest(), List.of(BuiltinFlags.BUILD), TriState.INHERIT),
                new DomainAction.SetRules(id, new RuleSubject.OfMember(BOB), List.of(BuiltinFlags.BUILD), TriState.ALLOW),
                new DomainAction.SetFlight(id, new RuleSubject.OfMember(BOB), cn.chlchun.yiyundomain.api.DomainFlight.Policy.GRANT),
                new DomainAction.SetFlight(id, new RuleSubject.Guest(), null),
                new DomainAction.SetMemberRole(id, BOB, RoleId.VISITOR),
                new DomainAction.AddMember(id, BOB, null, null, LimitProfile.UNLIMITED),
                new DomainAction.RentOut(id, Rental.terms(id, Money.of("3"), Duration.ofDays(7), 4, true, TemplateId.random(), 2, true)),
                new DomainAction.Sell(id, Money.of("3"), BOB, false, Duration.ofHours(6)),
                new DomainAction.Buy(id, new SaleListing(id, Money.of("3"), BOB, false, NOW, NOW.plusSeconds(600)),
                        LimitProfile.UNLIMITED, Map.of(id, 5L, newId(), 6L)),
                new DomainAction.SetAutoRenew(id, true, new RenewalLimit(Money.of("80"), Money.of("10")), new LeaseRef(BOB, 3L)),
                new DomainAction.Renew(id, 2, new LeaseRef(ALICE, 4L)),
                new DomainAction.Relocate(id, List.of(id, newId()), SERVER, WORLD),
                new DomainAction.Delete(id));
        for (DomainAction action : actions) {
            roundTrip(new Message.ActionRequest(actor, action), Message.class);
        }
        roundTrip(new Message.ActionReply(ALICE, null, List.of(new Failure.NotFound(id), new Failure.ServerBusy(),
                new Failure.Overlap(List.of(id)), new Failure.InsufficientFunds(new BigDecimal("1.50"), BigDecimal.ZERO),
                new Failure.LimitExceeded(Failure.LimitExceeded.Limit.AREA_BUDGET, 1, 2))), Message.class);
        roundTrip(new Message.ActionReply(ALICE, new Message.Value.OfNumber(3), List.of()), Message.class);
    }

    /// 新增的记录类如果用了编解码不支持的类型，在这里就会发现，而不是等到有人用到它。
    @Test
    void everyComponentTypeIsSupported() {
        Set<Type> checked = new HashSet<>();
        ArrayDeque<Type> queue = new ArrayDeque<>(List.of(Message.class));
        Set<String> values = Set.of("String", "Long", "Integer", "Boolean", "BigDecimal", "UUID", "Instant", "Duration",
                "FlagKey", "RuleSet", "int", "long", "boolean", "float", "double");
        while (!queue.isEmpty()) {
            Type type = queue.poll();
            if (!checked.add(type)) {
                continue;
            }
            if (type instanceof ParameterizedType generic) {
                assertTrue(Set.of(List.class, Set.class, Map.class, Optional.class).contains(generic.getRawType()), type.toString());
                queue.addAll(List.of(generic.getActualTypeArguments()));
                continue;
            }
            Class<?> raw = assertInstanceOf(Class.class, type);
            if (raw.isSealed() && raw.isInterface()) {
                for (Class<?> subtype : raw.getPermittedSubclasses()) {
                    assertTrue(subtype.isRecord(), subtype.toString());
                    queue.add(subtype);
                }
            } else if (raw.isRecord() && !values.contains(raw.getSimpleName())) {
                for (RecordComponent component : raw.getRecordComponents()) {
                    queue.add(component.getGenericType());
                }
            } else {
                assertTrue(raw.isEnum() || values.contains(raw.getSimpleName()), type.toString());
            }
        }
        assertTrue(checked.size() > 100, "检查了 " + checked.size() + " 种类型");
    }

    @Test
    void invalidContentIsRejected() {
        for (String text : List.of("{}", "[]", "1", "{\"@\":\"java.lang.Runtime\"}", "{\"@\":\"Changed\",\"changed\":[{}]}",
                "{\"@\":\"ActionReply\"}")) {
            assertThrows(IllegalArgumentException.class, () -> {
                Message message = RecordCodec.decode(JsonParser.parseString(text), Message.class);
                if (message instanceof Message.ActionReply reply && reply.request() == null) {
                    throw new IllegalArgumentException("缺少内容");
                }
            }, text);
        }
        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decode(new JsonPrimitive("1e999999999"), Money.class));
        assertThrows(IllegalArgumentException.class, () -> RecordCodec.decode(new JsonPrimitive("-1"), Money.class));
    }
}
