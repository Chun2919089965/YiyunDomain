/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSettings;
import cn.chlchun.yiyundomain.core.model.Lease;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Rental;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.model.Template;
import cn.chlchun.yiyundomain.core.model.TemplateId;
import cn.chlchun.yiyundomain.core.model.Upkeep;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/// 预览用的示例数据：一块有成员、身份、子领地、出租和出售的领地。
public final class Samples {

    public static final UUID OWNER = new UUID(0, 1);
    public static final UUID FRIEND = new UUID(0, 2);
    public static final UUID TENANT = new UUID(0, 3);

    private final Map<UUID, String> names;
    private final DomainSnapshot snapshot;
    private final Mailbox mailbox = new Mailbox();
    private final EditSession draft;
    private final EditSession selection;
    private final Domain castle;
    private final Domain shop;
    private final Domain leased;
    private final Domain gift;
    private final RoleId role = RoleId.random();
    private final UUID request = UUID.randomUUID();

    /// @param viewer 看预览的玩家，扮演主人
    public Samples(UUID viewer, String name, UUID world, FlagTable flags, Instant now) {
        names = Map.of(viewer, name, OWNER, "Alex", FRIEND, "Steve", TENANT, "Efe");
        ServerId server = new ServerId("preview");
        castle = Domain.create(DomainId.of(UUID.randomUUID()), "castle", viewer, server, world, Cuboid.ofCorners(-32, 40, -32, 31, 119, 31), null, now)
                .amend(edit -> edit.displayName("<gradient:gold:yellow>Castle</gradient>").appearance(new Appearance("minecraft:lantern",
                        "<gray>Preview", null, null)).guestRules(RuleSet.builder().allow(FlagKey.builtin("interact"))
                        .deny(FlagKey.builtin("container")).build()));
        shop = Domain.create(DomainId.of(UUID.randomUUID()), "shop", viewer, server, world, Cuboid.ofCorners(-20, 60, -20, -11, 69, -11), castle, now)
                .amend(edit -> edit.settings(DomainSettings.INDEPENDENT));
        leased = Domain.create(DomainId.of(UUID.randomUUID()), "flat", viewer, server, world, Cuboid.ofCorners(10, 60, 10, 19, 69, 19), castle, now)
                .amend(edit -> edit.settings(DomainSettings.INDEPENDENT));
        gift = Domain.create(DomainId.of(UUID.randomUUID()), "garden", OWNER, server, world, Cuboid.ofCorners(48, 50, 0, 95, 99, 40), null, now);
        Upkeep upkeep = Upkeep.none(castle.id()).scheduled(now.plus(Duration.ofHours(9)));
        snapshot = DomainSnapshot.empty(flags, WorldRules.NONE).apply(ChangeSet.builder().roles(roles(viewer, flags)).all(ChangeSet.upsertAll(List.of(
                DomainRecord.of(castle).withMember(Member.of(castle.id(), OWNER, now.minus(Duration.ofDays(12))).withManager(true))
                        .withMember(Member.of(castle.id(), FRIEND, now.minus(Duration.ofDays(3))).withRole(role)).withUpkeep(upkeep),
                DomainRecord.of(shop).withRental(Rental.terms(shop.id(), Money.of("500"), Duration.ofDays(7), 4, true, null, 2, true)),
                DomainRecord.of(leased).withRental(Rental.terms(leased.id(), Money.of("300"), Duration.ofDays(7), 4, true, null, 2, true)
                        .with(Lease.starting(TENANT, RuleSet.EMPTY, now, now.plus(Duration.ofDays(5)), true).withGuest(FRIEND))),
                DomainRecord.of(gift).withSale(new SaleListing(gift.id(), Money.of("12000"), null, false, now, null))))).build());
        DomainRequest join = new DomainRequest(request, DomainRequest.Kind.JOIN, castle.id(), TENANT, null, null, "Hi!",
                DomainRequest.Status.PENDING, now, now.plus(Duration.ofDays(7)), null, null);
        SideEffects.Builder effects = SideEffects.builder().request(join)
                .send(InboxEntry.of(viewer, Notice.of("yiyundomain.notice.join_message").domain(castle).player("player", TENANT)
                        .text("message", "Hi!"), now.minus(Duration.ofMinutes(20))).forRequest(request))
                .send(InboxEntry.of(viewer, Notice.of("yiyundomain.notice.rented_out").domain(leased).player("tenant", TENANT)
                        .money("price", Money.of("300")).time("until", now.plus(Duration.ofDays(5))), now.minus(Duration.ofHours(5))).asRead());
        for (Presets.Preset preset : List.of(Presets.TENANT)) {
            effects.template(new Template(TemplateId.random(), viewer, "my-template", preset.rules()));
        }
        mailbox.apply(effects.build());
        draft = EditSession.of(castle);
        draft.set(castle.bounds().moveFace(Face.EAST, 8));
        selection = EditSession.selection(world, Cuboid.ofCorners(100, 50, 100, 131, 99, 131));
    }

    private RoleBook roles(UUID owner, FlagTable flags) {
        var team = new cn.chlchun.yiyundomain.core.model.Authority.Team(UUID.randomUUID(), "Gardeners", Map.of(FRIEND, Long.MAX_VALUE));
        var group = new cn.chlchun.yiyundomain.core.model.Authority.Estate(UUID.randomUUID(), "Gardens", 1,
                java.util.Set.of(cn.chlchun.yiyundomain.core.model.Authority.Plot.of(castle)));
        var authority = cn.chlchun.yiyundomain.core.model.Authority.EMPTY.update(team, false).update(group, false).bind(castle, team.key(), role);
        return DomainSnapshot.empty(flags, WorldRules.NONE).roles(owner).withAuthority(authority).with(new MemberRole(role, "Gardener", "minecraft:poppy",
                RuleSet.builder().allow(FlagKey.builtin("farming.harvest")).deny(FlagKey.builtin("combat.pvp")).build())).withVersion(1);
    }

    /// 示例服务器。
    public static List<Peer> servers(Instant now) {
        return List.of(new Peer(new ServerId("preview"), "Survival 1", true, now, true, 1, 12, true),
                new Peer(new ServerId("creative"), "Creative", true, now, false, 1, 3, false),
                new Peer(new ServerId("skyblock"), "Skyblock", false, now.minus(Duration.ofHours(2)), true, 1, -1, false),
                new Peer(new ServerId("old"), "Old world", false, null, false, 1, -1, false));
    }

    public DomainSnapshot snapshot() {
        return snapshot;
    }

    public Mailbox mailbox() {
        return mailbox;
    }

    public String name(UUID player) {
        return names.getOrDefault(player, "?");
    }

    /// 预览某个页面时用哪块领地、哪名成员。
    public Pages.Subject subject(String page) {
        DomainId domain = switch (page) {
            case "rent_out" -> shop.id();
            case "lease" -> leased.id();
            case "offer" -> gift.id();
            default -> castle.id();
        };
        UUID player = page.equals("add_member") ? TENANT : FRIEND;
        return new Pages.Subject(domain, player, role, request);
    }

    /// 创建页显示选区，其他页面显示对领地的调整。
    public EditSession draft(String page) {
        return page.equals("create") ? selection : draft;
    }
}
