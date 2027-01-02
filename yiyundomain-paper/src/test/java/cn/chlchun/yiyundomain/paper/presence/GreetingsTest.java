/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.presence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.SaleListing;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.paper.border.Paint;
import cn.chlchun.yiyundomain.paper.session.PlayerNames;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.text.Titles;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// 进出、靠近领地时写什么。
class GreetingsTest {

    private static final UUID WORLD = UUID.randomUUID();
    private static final UUID ALICE = UUID.randomUUID();
    private static final UUID BOB = UUID.randomUUID();
    private static final UUID CAROL = UUID.randomUUID();
    private static final PlayerNames NAMES = new PlayerNames(Map.of(ALICE, "Alice", BOB, "Bob_2", CAROL, "Carol"));
    @TempDir
    private static Path directory;
    private static Messages messages;

    @BeforeAll
    static void loadTexts() throws IOException {
        messages = new Messages(GreetingsTest.class.getClassLoader(), directory);
        messages.load(Locale.SIMPLIFIED_CHINESE);
    }

    @AfterAll
    static void unloadTexts() {
        messages.unload();
    }

    private final List<Domain> domains = new ArrayList<>();
    private final List<DomainRecord> records = new ArrayList<>();

    private Domain domain(String name, UUID owner, @Nullable Domain parent) {
        return add(plain(name, owner, parent));
    }

    /// 还没有放进快照的领地，可以接着改。
    private Domain plain(String name, UUID owner, @Nullable Domain parent) {
        return Domain.create(DomainId.of(UUID.randomUUID()), name, owner, new ServerId("test"), WORLD,
                parent == null ? Cuboid.ofCorners(100 * domains.size(), 0, 0, 100 * domains.size() + 50, 50, 50)
                        : new Cuboid(parent.bounds().minX() + 1, 1, 1, parent.bounds().maxX() - 1, parent.bounds().maxY() - 1, parent.bounds().maxZ() - 1),
                parent, Fixtures.NOW);
    }

    private Domain add(Domain domain) {
        domains.add(domain);
        records.add(DomainRecord.of(domain));
        return domain;
    }

    private Titles titles() {
        DomainSnapshot snapshot = DomainSnapshot.empty(Fixtures.flags(), WorldRules.NONE)
                .apply(ChangeSet.builder().all(ChangeSet.upsertAll(records)).build());
        return new Titles(snapshot, NAMES);
    }

    private Greetings greetings(UUID viewer, Locale locale) {
        return new Greetings(titles(), viewer, NAMES.name(viewer), text -> GlobalTranslator.render(text, locale));
    }

    private static String plain(Component text, Locale locale) {
        return PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(text, locale));
    }

    private Greetings.@Nullable Greeting moved(UUID viewer, @Nullable Domain from, @Nullable Domain to) {
        return greetings(viewer, Locale.SIMPLIFIED_CHINESE).moved(from, to, true);
    }

    private String line(UUID viewer, @Nullable Domain from, @Nullable Domain to) {
        Greetings.Greeting greeting = moved(viewer, from, to);
        assertNotNull(greeting);
        return plain(greeting.line(), Locale.SIMPLIFIED_CHINESE);
    }

    private String english(UUID viewer, @Nullable Domain from, @Nullable Domain to) {
        Greetings.Greeting greeting = greetings(viewer, Locale.US).moved(from, to, true);
        assertNotNull(greeting);
        return plain(greeting.line(), Locale.US);
    }

    private void join(Domain domain, UUID player, boolean manager) {
        records.replaceAll(record -> record.domain().equals(domain)
                ? record.withMember(Member.of(domain.id(), player, Fixtures.NOW).withManager(manager)) : record);
    }

    /// 没起过名字的写"谁的领地"，不写 `Alice_1`。
    @Test
    void anUnnamedDomainIsCalledByItsOwner() {
        Domain home = domain("Alice_1", ALICE, null);
        join(home, CAROL, false);
        assertEquals("◆ 你的领地 · 欢迎回来", line(ALICE, null, home));
        assertEquals("◆ Alice 的领地 · 欢迎来访", line(BOB, null, home));
        assertEquals("◆ Alice 的领地 · 你是成员", line(CAROL, null, home));
        assertEquals("◇ 荒野 · 离开了你的领地", line(ALICE, home, null));
        assertEquals("◇ 荒野 · 离开了 Alice 的领地", line(BOB, home, null));
        assertEquals("◆ Your domain · Welcome back", english(ALICE, null, home));
        assertEquals("◆ Alice's domain · Welcome", english(BOB, null, home));
        assertEquals("◆ Alice's domain · Your role: member", english(CAROL, null, home));
        assertEquals("◇ Wilderness · You left Alice's domain", english(BOB, home, null));
    }

    @Test
    void aNamedDomainShowsItsNameAndOwner() {
        Domain garden = domain("花园", ALICE, null);
        join(garden, CAROL, true);
        assertEquals("◆ 花园 · 欢迎回来", line(ALICE, null, garden));
        assertEquals("◆ 花园 · Alice 的领地", line(BOB, null, garden));
        assertEquals("◆ 花园 · Alice 的领地，你是领地管理员", line(CAROL, null, garden));
        assertEquals("◇ 荒野 · 离开了 花园", line(ALICE, garden, null));
    }

    /// 走进子领地只说到了哪里；回到上级不再欢迎一遍。
    @Test
    void movingInsideOneDomainIsNotANewVisit() {
        Domain home = domain("Alice_1", ALICE, null);
        Domain room = domain("Alice_1_1", ALICE, home);
        Domain store = domain("仓库", ALICE, home);
        assertEquals("◆ Alice 的领地 › 子领地", line(BOB, home, room));
        assertEquals("◆ Alice 的领地 › 仓库", line(BOB, home, store));
        assertEquals("◆ Alice 的领地 · 离开了子领地", line(BOB, room, home));
        assertEquals("◆ 你的领地 · 离开了 仓库", line(ALICE, store, home));
        assertEquals("◆ Alice 的领地 › 仓库", line(BOB, room, store));
        // 直接从外面走进子领地，主人写在前面了，不再写一遍。
        assertEquals("◆ Alice 的领地 › 仓库 · 欢迎来访", line(BOB, null, store));
        // 从子领地直接出去，离开的是整块领地。
        assertEquals("◇ 荒野 · 离开了 Alice 的领地", line(BOB, store, null));
        assertEquals("◆ Alice's domain › Subdomain", english(BOB, home, room));
        assertEquals("◆ Alice's domain · You left the subdomain", english(BOB, room, home));
    }

    @Test
    void theOwnerIsWrittenWhenNothingElseTellsIt() {
        Domain garden = domain("花园", ALICE, null);
        Domain room = domain("花园_1", ALICE, garden);
        Domain shop = domain("花园_2", CAROL, garden);
        assertEquals("◆ 花园 › 子领地 · Alice 的领地", line(BOB, null, room));
        assertEquals("◆ 花园 › Carol 的子领地 · 欢迎来访", line(BOB, garden, shop));
        assertEquals("◆ 花园 · 离开了 Carol 的子领地", line(BOB, shop, garden));
    }

    @Test
    void customMessagesReplaceOnlyTheSecondHalf() {
        Domain home = add(plain("Alice_1", ALICE, null).amend(edit -> edit.appearance(new Appearance(null, null, "你好 {player}，这是 {domain}", "再见"))));
        Domain room = domain("Alice_1_1", ALICE, home);
        assertEquals("◆ Alice 的领地 · 你好 Bob_2，这是 Alice 的领地", line(BOB, null, home));
        assertEquals("◇ 荒野 · 再见", line(BOB, home, null));
        // 从外面直接走进子领地，进的也是这块领地；从子领地回来不算重新进来。
        assertEquals("◆ Alice 的领地 › 子领地 · 你好 Bob_2，这是 Alice 的领地", line(BOB, null, room));
        assertEquals("◇ 荒野 · 再见", line(BOB, room, null));
        assertEquals("◆ Alice 的领地 · 离开了子领地", line(BOB, room, home));
        assertEquals("◆ Alice 的领地 › 子领地", line(BOB, home, room));
    }

    @Test
    void theDefaultFarewellCanBeSwitchedOff() {
        Domain quiet = domain("Alice_1", ALICE, null);
        assertNull(greetings(BOB, Locale.US).moved(quiet, null, false));
        assertNull(greetings(BOB, Locale.US).moved(null, null, true));
        assertNotNull(greetings(BOB, Locale.US).moved(null, quiet, false));
    }

    /// 大标题上只有名字，说明在下面；没有说明时写上级领地。
    @Test
    void bigTitlesHaveNoMarkOrPath() {
        Domain garden = domain("花园", ALICE, null);
        Domain room = domain("花园_1", ALICE, garden);
        Greetings.Greeting outside = moved(BOB, null, garden);
        assertNotNull(outside);
        assertEquals("花园", plain(outside.title(), Locale.SIMPLIFIED_CHINESE));
        assertEquals("Alice 的领地", plain(outside.subtitle(), Locale.SIMPLIFIED_CHINESE));
        Greetings.Greeting inside = moved(BOB, garden, room);
        assertNotNull(inside);
        assertEquals("子领地", plain(inside.title(), Locale.SIMPLIFIED_CHINESE));
        assertEquals("花园", plain(inside.subtitle(), Locale.SIMPLIFIED_CHINESE));
    }

    /// 颜色和光点一样；主人自己选的颜色不变。
    @Test
    void namesAreColouredByRelation() {
        Domain home = domain("Alice_1", ALICE, null);
        join(home, CAROL, false);
        assertEquals(List.of(TextColor.color(Paint.OWN.rgb())), firstColour(ALICE, home));
        assertEquals(List.of(TextColor.color(Paint.JOINED.rgb())), firstColour(CAROL, home));
        assertEquals(List.of(TextColor.color(Paint.OTHER.rgb())), firstColour(BOB, home));
        Greetings.Greeting greeting = moved(BOB, null, home);
        assertNotNull(greeting);
        assertTrue(colours(GlobalTranslator.render(greeting.title(), Locale.SIMPLIFIED_CHINESE), null).stream().distinct().count() > 4, "不是渐变");

        Domain red = add(plain("Alice_2", ALICE, null).amend(edit -> edit.displayName("<red>红房子")));
        Greetings.Greeting painted = moved(BOB, null, red);
        assertNotNull(painted);
        assertEquals(List.of(NamedTextColor.RED), colours(GlobalTranslator.render(painted.title(), Locale.SIMPLIFIED_CHINESE), null).stream().distinct().toList());
    }

    @Test
    void frozenDomainsKeepTheirNamesOnEntryReturnAndApproach() {
        Domain garden = add(plain("花园", ALICE, null).amend(edit -> edit.state(DomainState.FROZEN, Set.of(FreezeReason.ADMIN), null)));
        Domain store = domain("仓库", ALICE, garden);
        assertEquals("◆ 花园 · 欢迎回来", line(ALICE, null, garden));
        assertEquals("◆ 花园 · Alice's domain", english(BOB, null, garden));
        assertEquals("◆ 花园 · 离开了 仓库", line(ALICE, store, garden));
        assertEquals("◇ 荒野 · 离开了 花园", line(ALICE, garden, null));
        assertEquals("附近：花园 · Alice 的领地", plain(greetings(BOB, Locale.CHINA).near(garden), Locale.CHINA));
        assertEquals("Nearby: 花园 · Alice's domain", plain(greetings(BOB, Locale.US).near(garden), Locale.US));
        for (UUID viewer : List.of(ALICE, BOB)) {
            assertEquals(List.of(TextColor.color(Paint.FROZEN.rgb())), firstColour(viewer, garden));
        }
    }

    @Test
    void ownersSeeSubdomainColoursAndVisitorsSeePublicSaleColours() {
        Domain town = domain("小镇", ALICE, null);
        Domain shop = domain("商店", ALICE, town);
        var listing = new SaleListing(town.id(), Money.of("100"), null, false, Fixtures.NOW, null);
        records.replaceAll(record -> record.domain().equals(town) ? record.withSale(listing) : record);
        assertEquals("◆ 小镇 › 商店", line(ALICE, town, shop));
        assertEquals("◆ 小镇 · Alice's domain", english(BOB, null, town));
        assertEquals(List.of(TextColor.color(Paint.CHILD.rgb())), firstColour(ALICE, shop));
        assertEquals(List.of(TextColor.color(Paint.SALE.rgb())), firstColour(BOB, town));
        assertEquals(List.of(TextColor.color(Paint.OWN.rgb())), firstColour(ALICE, town));
    }

    @Test
    void missingColourTemplateKeepsTheOriginalNameAndMark() {
        Domain red = add(plain("Alice_1", ALICE, null).amend(edit -> edit.displayName("<red>红房子")));
        var greetings = new Greetings(titles(), ALICE, "Alice", component ->
                component instanceof TranslatableComponent translation && translation.key().startsWith("yiyundomain.greeting.paint.")
                        ? component : GlobalTranslator.render(component, Locale.CHINA));
        var greeting = greetings.moved(null, red, true);
        assertNotNull(greeting);
        assertEquals("红房子", PlainTextComponentSerializer.plainText().serialize(greeting.title()));
        assertEquals(List.of(NamedTextColor.RED), colours(greeting.title(), null));
        assertEquals("◆ 红房子 · 欢迎回来", plain(greeting.line(), Locale.CHINA));
    }

    private List<TextColor> firstColour(UUID viewer, Domain domain) {
        Greetings.Greeting greeting = moved(viewer, null, domain);
        assertNotNull(greeting);
        return colours(GlobalTranslator.render(greeting.title(), Locale.SIMPLIFIED_CHINESE), null).stream().limit(1).toList();
    }

    /// 每一段有字的文字是什么颜色。
    private static List<TextColor> colours(Component text, @Nullable TextColor inherited) {
        TextColor colour = text.color() == null ? inherited : text.color();
        List<TextColor> all = new ArrayList<>();
        if (text instanceof TextComponent part && !part.content().isEmpty() && colour != null) {
            all.add(colour);
        }
        text.children().forEach(child -> all.addAll(colours(child, colour)));
        return all;
    }

    @Test
    void nearbyDomainsAreCalledTheSameWay() {
        Domain home = domain("Alice_1", ALICE, null);
        Domain garden = domain("花园", ALICE, null);
        Domain store = domain("仓库", ALICE, garden);
        Greetings greetings = greetings(BOB, Locale.SIMPLIFIED_CHINESE);
        assertEquals("附近：Alice 的领地", plain(greetings.near(home), Locale.SIMPLIFIED_CHINESE));
        assertEquals("附近：花园 · Alice 的领地", plain(greetings.near(garden), Locale.SIMPLIFIED_CHINESE));
        assertEquals("附近：仓库", plain(greetings.near(store), Locale.SIMPLIFIED_CHINESE));
    }

    /// 转手以后名称里还是以前的主人；玩家的名字自己也可能以数字结尾。
    @Test
    void automaticNamesAreRecognised() {
        Domain sold = domain("Alice_3", BOB, null);
        Domain numbered = domain("Bob_2_1", BOB, null);
        Domain town = domain("town_1", ALICE, null);
        Domain room = domain("town_1_1", ALICE, town);
        Domain shown = add(plain("Alice_4", ALICE, null).amend(edit -> edit.displayName("新家")));
        Titles titles = titles();
        assertFalse(titles.isNamed(sold));
        assertFalse(titles.isNamed(numbered));
        assertTrue(titles.isNamed(town));
        assertFalse(titles.isNamed(room));
        assertTrue(titles.isNamed(shown));
        assertEquals("Bob_2 的领地", plain(titles.of(sold), Locale.SIMPLIFIED_CHINESE));
        assertEquals("Alice 的子领地", plain(titles.of(room), Locale.SIMPLIFIED_CHINESE));
        assertEquals("Alice_1", Titles.suggest(titles.snapshot(), "Alice"));
        assertEquals("town_2", Titles.suggest(titles.snapshot(), "town"));
    }

    @Test
    void denialsUseTheSameNames() {
        Domain home = domain("Alice_1", ALICE, null);
        Domain garden = domain("花园", ALICE, null);
        FlagKey enter = FlagKey.builtin("movement.enter");
        assertEquals("✘ Alice 的领地 不对外开放", denied(home, enter));
        assertEquals("✘ 花园 不对外开放 · 主人是 Alice", denied(garden, enter));
        assertEquals("✘ 你不能在 Alice 的领地 打开箱子", denied(home, FlagKey.builtin("container.chest")));
    }

    private String denied(Domain at, FlagKey flag) {
        Titles titles = titles();
        return plain(Texts.denied(titles, at, flag, titles.snapshot().explainPrivilege(at, BOB, flag)), Locale.SIMPLIFIED_CHINESE);
    }
}
