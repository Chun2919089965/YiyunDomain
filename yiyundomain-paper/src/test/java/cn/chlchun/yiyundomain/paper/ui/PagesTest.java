/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.economy.InactivityPolicy;
import cn.chlchun.yiyundomain.core.economy.Policies;
import cn.chlchun.yiyundomain.core.economy.PricePolicy;
import cn.chlchun.yiyundomain.core.economy.TradePolicy;
import cn.chlchun.yiyundomain.core.economy.UpkeepPolicy;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.FaceLimits;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.permission.WorldRules;
import cn.chlchun.yiyundomain.core.model.ClaimModes;
import cn.chlchun.yiyundomain.core.mail.MailPolicy;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.DomainStore;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.Services;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.CustomItems;
import cn.chlchun.yiyundomain.paper.config.MainConfig;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.ui.page.DomainsPage;
import cn.chlchun.yiyundomain.paper.ui.page.CreatePage;
import cn.chlchun.yiyundomain.paper.ui.page.EditPage;
import cn.chlchun.yiyundomain.paper.ui.page.RegionsPage;
import cn.chlchun.yiyundomain.paper.ui.page.RulesPage;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.spongepowered.configurate.ConfigurationNode;

/// 用示例数据显示每一个页面：文案齐全、占位符都有值、元素 ID 不重复、布局里写的元素确实存在。
class PagesTest {

    private static final Pattern LEFTOVER = Pattern.compile("yiyundomain\\.|<[a-z_]+>");

    /// 示例数据里看不到的按钮：定向转让只有指定的买家能拒绝，归档的领地才能恢复和清除。
    private static final Map<String, Set<String>> UNSEEN = Map.ofEntries(
            Map.entry("offer", Set.of("decline")), Map.entry("admin_domain", Set.of("unfreeze", "restore", "purge")),
            Map.entry("child", Set.of("selection")), Map.entry("domain", Set.of("upkeep")),
            Map.entry("create", Set.of("bottom", "bounded", "clip", "extend", "top", "unbounded")),
            Map.entry("floors", Set.of("confirm", "edit", "world")),
            Map.entry("regions", Set.of("apply", "resume", "stop")),
            Map.entry("request", Set.of("accept", "approve_everyone", "approve_player")));

    @TempDir
    private static Path directory;
    private static Messages messages;
    private static UiConfig menus;
    private static FakeView owner;
    private static DomainWriter writer;
    private static final Map<String, List<Screen>> SCREENS = new LinkedHashMap<>();
    private static final Map<String, List<Screen>> DIALOG_SCREENS = new LinkedHashMap<>();

    @BeforeAll
    static void render() throws Exception {
        messages = new Messages(PagesTest.class.getClassLoader(), directory);
        messages.load(Locale.US);
        menus = UiConfig.load(new ConfigFiles(directory, PagesTest.class.getClassLoader()));
        writer = new DomainWriter(new NoStore(), Fixtures.empty(), Clock.systemUTC(), 4);
        writer.start();
        DomainService domains = new DomainService(writer, Fixtures.SERVER, DomainRules.defaults());
        UpkeepPolicy upkeep = new UpkeepPolicy(true, ClaimModes.FLAT, new BigDecimal("0.1"), Map.of(), ZoneOffset.UTC,
                LocalTime.of(4, 0), null, Duration.ofDays(7), Duration.ofDays(1), false);
        domains.policies(new Policies(PricePolicy.FREE, TradePolicy.DEFAULT, upkeep, InactivityPolicy.DISABLED, MailPolicy.DEFAULT,
                _ -> BigDecimal.ONE));
        Services services = Services.create(domains, Fixtures.NOW);
        UUID viewer = new UUID(9, 9);
        Samples samples = new Samples(viewer, "Viewer", Fixtures.WORLD, Fixtures.flags(), Fixtures.NOW);
        MainConfig config = ConfigFiles.map("config.yml", load("config.yml"), MainConfig.class);
        owner = new FakeView(viewer, samples, false, null, services);
        owner.translations = menus.texts(true, "_default", Locale.US);
        owner.config = config;
        for (Pages.Entry entry : Pages.all()) {
            SCREENS.put(entry.id(), renderSamples(entry, viewer, samples, services, config, false));
            DIALOG_SCREENS.put(entry.id(), renderSamples(entry, viewer, samples, services, config, true));
        }
    }

    private static List<Screen> renderSamples(Pages.Entry entry, UUID viewer, Samples samples, Services services,
                                              MainConfig config, boolean dialog) {
        List<Screen> screens = new ArrayList<>();
        for (UUID player : List.of(viewer, Samples.OWNER, Samples.FRIEND, Samples.TENANT, new UUID(7, 7))) {
            for (boolean admin : new boolean[] {false, true}) {
                for (BigDecimal balance : new BigDecimal[] {null, BigDecimal.TEN}) {
                    for (EditSession session : new EditSession[] {null, samples.draft(entry.id())}) {
                        FakeView view = new FakeView(player, samples, admin, balance, services) {
                            @Override public boolean dialog() { return dialog; }
                        };
                        view.translations = menus.texts(!dialog, entry.id(), Locale.US);
                        view.config = config;
                        view.draft = session == null ? null : new View.Draft(session, null, List.of(new Failure.HeightOutOfRange(0, 0, 0, 9)));
                        Page page = entry.factory().apply(samples.subject(entry.id()));
                        screens.add(page.render(view));
                        // 同一页在出售、出租、已租出的领地上内容不同。
                        Pages.Subject subject = samples.subject(entry.id());
                        for (DomainRecord record : samples.snapshot().records()) {
                            screens.add(entry.factory().apply(new Pages.Subject(record.domain().id(), subject.player(), subject.role(),
                                    subject.request())).render(view));
                        }
                        if (entry.id().equals("domains")) {
                            // 管理员的列表多出服务器和世界两个选项。
                            screens.add(new DomainsPage(DomainsPage.Filter.ALL).render(view));
                        }
                        page.form().set("query", "chest");
                        screens.add(page.render(view));
                    }
                }
            }
        }
        extraScreens(entry, screens, samples, dialog);
        return screens;
    }

    private static void extraScreens(Pages.Entry entry, List<Screen> screens, Samples samples, boolean dialog) {
        if (entry.id().equals("create")) {
            var navigation = new Navigation(dialog);
            navigation.work = new RegionDraft(Fixtures.WORLD, null, 0, DomainShape.of(samples.draft("create").draft()), null);
            navigation.work.start(RegionDraft.Operation.ADD, 0);
            var pending = Pages.of("create").render(navigation);
            for (String button : List.of("apply", "resume", "stop")) {
                assertNotNull(pending.find(button));
                assertFalse(navigation.plain(pending, pending.find(button).label()).contains("yiyundomain."));
            }
            screens.add(pending);
        }
        if (entry.id().equals("access")) {
            var navigation = new Navigation(dialog);
            press(Pages.of("main").render(navigation), "access", Click.LEFT, navigation);
            screens.add(navigation.opened.render(navigation));
        }
        if (entry.id().equals("grant")) {
            var navigation = new Navigation(dialog);
            var authority = navigation.snapshot().roles(navigation.player()).authority();
            var first = Pages.of("grant").render(navigation);
            press(first, "team_" + authority.teams().getFirst().id(), Click.LEFT, navigation);
            var where = navigation.opened.render(navigation);
            screens.add(where);
            press(where, "group_" + authority.groups().getFirst().id(), Click.LEFT, navigation);
            var what = navigation.opened.render(navigation);
            screens.add(what);
            press(what, "flag", Click.LEFT, navigation);
            var categories = navigation.opened.render(navigation);
            screens.add(categories);
            press(categories, "category_container", Click.LEFT, navigation);
            screens.add(navigation.opened.render(navigation));
            navigation.opened.form().set("query", "harvest");
            screens.add(navigation.opened.render(navigation));
            press(what, "role_builder", Click.LEFT, navigation);
            var when = navigation.opened.render(navigation);
            screens.add(when);
            press(when, "time_60", Click.LEFT, navigation);
            assertEquals("confirm", navigation.opened.id());
            assertEquals(0, navigation.submissions);
            press(navigation.opened.render(navigation), "confirm", Click.LEFT, navigation);
            assertEquals(1, navigation.submissions);
        }
        if (entry.id().equals("simulation")) {
            var navigation = new Navigation(dialog);
            var domain = samples.subject("domain").domain();
            press(Pages.of("grants").render(navigation), "grant_0", Click.LEFT, navigation);
            press(navigation.opened.render(navigation), "domain_" + domain, Click.LEFT, navigation);
            var players = navigation.opened.render(navigation);
            press(players, "player_" + navigation.player(), Click.LEFT, navigation);
            assertEquals("simulation", navigation.opened.id());
            var preview = navigation.opened.render(navigation);
            screens.add(preview);
            press(preview, "revoke", Click.LEFT, navigation);
            assertEquals(0, navigation.submissions);
            press(navigation.opened.render(navigation), "confirm", Click.LEFT, navigation);
            assertEquals(1, navigation.submissions);
            var stranger = new FakeView(Samples.FRIEND, samples, false, null, owner.services);
            assertTrue(Pages.of("simulation", domain).render(stranger).entries() == null);
            var visitor = new Navigation(dialog, new UUID(7, 7));
            press(Pages.of("domain", domain).render(visitor), "mine", Click.LEFT, visitor);
            screens.add(visitor.opened.render(visitor));
        }
        if (entry.id().equals("grants")) {
            var navigation = new Navigation(dialog);
            press(Pages.of("grants").render(navigation), "grant_0", Click.LEFT, navigation);
            var preview = navigation.opened.render(navigation);
            screens.add(preview);
            press(preview, "revoke", Click.LEFT, navigation);
            assertEquals("confirm", navigation.opened.id());
            assertEquals(0, navigation.submissions);
        }
        if (entry.id().equals("groups") || entry.id().equals("teams")) {
            var navigation = new Navigation(dialog);
            press(Pages.of("main").render(navigation), entry.id(), Click.LEFT, navigation);
            var overview = navigation.opened.render(navigation);
            assertNull(overview.find("name"));
            press(overview, "create", Click.LEFT, navigation);
            screens.add(navigation.opened.render(navigation));
            press(navigation.opened.render(navigation), "pick", Click.LEFT, navigation);
            screens.add(navigation.opened.render(navigation));
            screens.add(Pages.preview(entry, samples.subject(entry.id()), "detail", navigation).render(navigation));
            if (entry.id().equals("groups")) {
                press(Pages.of("domain", samples.subject("domain").domain()).render(navigation), "groups", Click.LEFT, navigation);
                screens.add(navigation.opened.render(navigation));
            }
        }
        if (entry.id().equals("groups")) {
            var navigation = new Navigation(dialog);
            var estate = navigation.snapshot().roles(navigation.player()).authority().groups().getFirst();
            press(Pages.of("groups").render(navigation), "group_" + estate.id(), Click.LEFT, navigation);
            screens.add(navigation.opened.render(navigation));
        }
        if (entry.id().equals("teams")) {
            var navigation = new Navigation(dialog);
            var main = Pages.of("teams").render(navigation);
            var team = navigation.snapshot().roles(navigation.player()).authority().teams().getFirst();
            press(main, "team_" + team.id(), Click.LEFT, navigation);
            var details = navigation.opened.render(navigation);
            screens.add(details);
            press(details, "profile", Click.RIGHT, navigation);
            screens.add(navigation.opened.render(navigation));
            press(details, dialog ? "bindings" : "grant", dialog ? Click.LEFT : Click.RIGHT, navigation);
            var bindings = navigation.opened.render(navigation);
            screens.add(bindings);
            press(bindings, "domain_" + samples.subject("domain").domain(), Click.LEFT, navigation);
            assertEquals("confirm", navigation.opened.id());
            assertEquals(0, navigation.submissions);
            press(navigation.opened.render(navigation), "confirm", Click.LEFT, navigation);
            assertEquals(1, navigation.submissions);
        }
        if (entry.id().equals("regions")) {
            var navigation = new Navigation(dialog);
            var saved = new RegionsPage(samples.subject("domain").domain());
            var list = saved.render(navigation);
            press(list, list.entries().getFirst().id(), Click.LEFT, navigation);
            screens.add(saved.render(navigation));
            navigation.work = new RegionDraft(Fixtures.WORLD, null, 0, DomainShape.of(samples.draft("create").draft()).rename(1, "Garden"), null);
            var draft = new RegionsPage(null);
            screens.add(draft.render(navigation));
            press(screens.getLast(), "part_1", Click.LEFT, navigation);
            screens.add(draft.render(navigation));
        }
    }

    @AfterAll
    static void close() throws InterruptedException {
        messages.unload();
        writer.stop(Duration.ofSeconds(1));
    }

    private static final class NoStore implements DomainStore {
        @Override
        public List<DomainRecord> loadAll() {
            return List.of();
        }

        @Override
        public void commit(DomainSnapshot before, Commit commit) {
        }
    }

    private static List<Component> texts(Screen screen) {
        List<Component> texts = new ArrayList<>(screen.info().stream().map(Screen.Line::text).toList());
        texts.add(screen.title());
        texts.addAll(screen.arguments().values());
        if (screen.empty() != null) {
            texts.add(screen.empty());
        }
        Stream.concat(screen.elements().stream(), screen.entries() == null ? Stream.empty() : screen.entries().stream()).forEach(element -> {
            texts.add(element.label());
            texts.addAll(element.arguments().values());
            texts.addAll(element.lines());
            if (element instanceof Element.Button button) {
                texts.addAll(button.hints());
                if (button.options() != null) { texts.addAll(button.options().labels()); }
                if (button.blocked() != null) { texts.add(button.blocked()); }
            } else if (element instanceof Element.Field field && field.input() instanceof Input.Choice(List<Input.Option> options)) {
                options.forEach(option -> texts.add(option.label()));
            }
        });
        return texts;
    }

    @Test
    void everyTextIsTranslatedAndFilledIn() {
        Set<String> broken = new TreeSet<>();
        for (boolean chest : List.of(true, false)) {
            (chest ? SCREENS : DIALOG_SCREENS).forEach((id, screens) -> screens.forEach(screen -> texts(screen).forEach(text -> {
                for (Locale locale : List.of(Locale.US, Locale.SIMPLIFIED_CHINESE)) {
                    String plain = PlainTextComponentSerializer.plainText().serialize(menus.texts(chest, id, locale).renderer().render(text, locale));
                    if (LEFTOVER.matcher(plain).find() && !plain.contains("<gold>")) {
                        broken.add((chest ? "chest/" : "dialog/") + id + ": " + plain);
                    }
                }
            })));
        }
        assertEquals(Set.of(), broken);
    }

    private static final class Navigation extends FakeView {
        private final boolean dialog;
        private Page opened;
        private RegionDraft work;
        private boolean closed;
        private boolean returned;
        private int submissions;
        private Component failure;
        private Component promptLabel;
        private String initial;
        private Consumer<String> answer;
        private cn.chlchun.yiyundomain.core.rules.AccessLimits quotas = cn.chlchun.yiyundomain.core.rules.AccessLimits.MAX;

        @Override public void fail(Component message) { failure = message; }
        @Override public cn.chlchun.yiyundomain.core.rules.AccessLimits accessLimits() { return quotas; }

        Navigation(boolean dialog) {
            this(dialog, owner.player);
        }

        Navigation(boolean dialog, UUID player) {
            super(player, owner.samples, false, null, owner.services);
            translations = menus.texts(!dialog, "_default", Locale.US);
            this.dialog = dialog;
            config = owner.config;
        }

        String plain(Screen screen, Component component) {
            translations = menus.texts(!dialog, screen.id(), Locale.US);
            return plain(component);
        }

        @Override public boolean dialog() { return dialog; }
        @Override public void prompt(Component label, String value, int maxLength, Consumer<String> callback) {
            promptLabel = label;
            initial = value;
            answer = callback;
        }
        @Override public void open(Page page) { opened = page; }
        @Override public void replace(Page page) { opened = page; }
        @Override public RegionDraft regions() { return work; }
        @Override public void close() { closed = true; }
        @Override public void back() { returned = true; }
        @Override public <T> void run(Supplier<CompletableFuture<Result<T, List<Failure>>>> change, Consumer<T> success) {
            submissions++;
        }
    }

    private static void press(Screen screen, String id, Click click, View view) {
        Element.Button button = (Element.Button) Objects.requireNonNull(screen.find(id));
        Objects.requireNonNull(button.action()).run(view, click);
    }

    @Test
    void adminActionsHaveTheirOwnPagesAndEnforceNetworkAndLocalPermissions() {
        for (boolean dialog : List.of(false, true)) {
            var admin = new FakeView(owner.player, owner.samples, true, null, owner.services) {
                Page opened;
                boolean network;
                boolean sqlite = true;
                @Override public boolean dialog() { return dialog; }
                @Override public void open(Page page) { opened = page; }
                @Override public boolean has(String permission) { return !permission.equals("yiyundomain.admin.network"); }
                @Override public AdminHealth adminHealth() {
                    return new AdminHealth("RUNNING", network, sqlite, false, 0, 0, 0, 0, List.of(), 0);
                }
            };
            var panel = Pages.of("admin");
            var screen = panel.render(admin);
            for (var action : Map.of("diagnose", "admin_health", "finance", "admin_finance", "verify", "admin_backups",
                    "reload", "confirm", "bypass", "bypass").entrySet()) {
                press(screen, action.getKey(), Click.LEFT, admin);
                assertEquals(action.getValue(), admin.opened.id());
            }
            admin.sqlite = false;
            assertNotNull(((Element.Button) panel.render(admin).find("verify")).blocked());
            assertTrue(Pages.of("admin_backups").render(admin).elements().isEmpty());
            admin.network = true;
            for (String id : List.of("diagnose", "finance", "verify")) {
                assertNotNull(((Element.Button) panel.render(admin).find(id)).blocked());
            }
            assertTrue(Pages.of("admin_health").render(admin).elements().isEmpty());
        }
    }

    @Test
    void bypassKeepsSelectionSeparateFromCurrentGrantAndConfirmsEffectiveScope() throws Exception {
        var policy = cn.chlchun.yiyundomain.paper.session.AccessSettings.load(new ConfigFiles(directory, PagesTest.class.getClassLoader()));
        for (boolean dialog : List.of(false, true)) {
            var admin = new FakeView(owner.player, owner.samples, true, null, owner.services) {
                Page opened;
                boolean restricted;
                @Override public boolean dialog() { return dialog; }
                @Override public void open(Page page) { opened = page; }
                @Override public boolean has(String permission) { return !restricted || permission.equals("yiyundomain.admin.bypass.build"); }
                @Override public cn.chlchun.yiyundomain.paper.session.AccessSettings accessSettings() { return policy; }
                @Override public cn.chlchun.yiyundomain.paper.session.BypassState.Grant bypassGrant() {
                    return new cn.chlchun.yiyundomain.paper.session.BypassState.Grant(Set.of("movement"), new UUID(9, 2), null,
                            now().plusSeconds(125).toEpochMilli(), "Patrol");
                }
            };
            var page = Pages.of("bypass");
            admin.translations = menus.texts(!dialog, "bypass", Locale.US);
            var presets = page.render(admin);
            assertEquals(6, presets.entries().size());
            assertTrue(presets.info().stream().anyMatch(line -> admin.plain(line.text()).contains("Outside")));
            page.form().set("minutes", "7");
            page.form().set("scope", "world");
            var preview = page.render(admin);
            assertTrue(preview.find("scope_warehouse").facts().stream().map(admin::plain).anyMatch(line -> line.contains("7 min")));
            press(preview, "scope_warehouse", Click.LEFT, admin);
            assertEquals("confirm", admin.opened.id());
            press(preview, "custom", Click.LEFT, admin);
            var custom = admin.opened;
            assertEquals("bypass_custom", custom.id());
            assertEquals("7", custom.form().text("minutes"));
            assertEquals(15, custom.render(admin).entries().size());
            press(custom.render(admin), "category_build", Click.LEFT, admin);
            press(custom.render(admin), "category_economy", Click.LEFT, admin);
            var selected = custom.render(admin);
            assertEquals("on", selected.find("category_build").state());
            assertEquals("on", selected.find("category_economy").state());
            if (!dialog) { assertNotNull(((Element.Button) selected.find("apply")).blocked()); }
            custom.form().set("scope", "server");
            press(custom.render(admin), "apply", Click.LEFT, admin);
            assertEquals("confirm", admin.opened.id());
            assertEquals(Set.of("movement"), admin.bypassGrant().categories());
            admin.restricted = true;
            var restricted = custom.render(admin);
            assertEquals("off", restricted.find("category_economy").state());
            assertNotNull(((Element.Button) restricted.find("category_economy")).blocked());
            press(restricted, "clear", Click.LEFT, admin);
            assertNotNull(((Element.Button) custom.render(admin).find("apply")).blocked());
        }
    }

    @Test
    void starterMenuCanExpandAndOlderLayoutsNeverLoseTheAccessEntry() {
        for (boolean supported : List.of(true, false)) {
            var newcomer = new FakeView(new UUID(7, 7), owner.samples, false, null, owner.services) {
                @Override public boolean hasButton(String page, String action) { return supported || !action.equals("expand"); }
            };
            newcomer.translations = menus.texts(true, "main", Locale.US);
            newcomer.config = owner.config;
            var page = Pages.of("main");
            var initial = page.render(newcomer);
            assertNotNull(initial.find("create"));
            if (supported) {
                assertNull(initial.find("access"));
                press(initial, "expand", Click.LEFT, newcomer);
            }
            var full = page.render(newcomer);
            assertNull(full.find("expand"));
            assertNotNull(full.find("access"));
            assertNotNull(full.find("teams"));
            assertNotNull(full.find("groups"));
        }
    }

    @Test
    void teamAndGroupFormsRejectEmptyAndDuplicateNamesBeforeWriting() {
        for (boolean dialog : List.of(false, true)) {
            for (String id : List.of("teams", "groups")) {
                var navigation = new Navigation(dialog);
                navigation.translations = menus.texts(!dialog, id, Locale.US);
                var main = Pages.of("main").render(navigation);
                assertNull(main.find("help"));
                assertEquals(Component.text(1), main.arguments().get(id.equals("teams") ? "team_count" : "group_count"));
                var access = Pages.of("access").render(navigation);
                assertNull(access.find("guide"));
                assertEquals(9, access.elements().size());
                press(access, id, Click.LEFT, navigation);
                var overview = navigation.opened;
                press(overview.render(navigation), "create", Click.LEFT, navigation);
                var form = navigation.opened;
                assertEquals("create", form.render(navigation).variant());
                press(form.render(navigation), "submit", Click.LEFT, navigation);
                assertEquals(Messages.text("ui." + id + ".blank"), navigation.failure);
                String duplicate = id.equals("teams") ? "gardeners" : "gardens";
                form.form().set("name", duplicate);
                press(form.render(navigation), "submit", Click.LEFT, navigation);
                assertEquals(navigation.plain(Messages.text("ui." + id + ".duplicate", Messages.arg("name", duplicate))),
                        navigation.plain(navigation.failure));
                assertTrue(navigation.plain(navigation.failure).contains(duplicate));
                assertEquals(0, navigation.submissions);
                form.form().set("name", "新建_1");
                press(form.render(navigation), "submit", Click.LEFT, navigation);
                assertEquals(1, navigation.submissions);
                navigation.quotas = new cn.chlchun.yiyundomain.core.rules.AccessLimits(1, 5, 1, 5, 5, 5, true, true, true, 60);
                assertNotNull(((Element.Button) overview.render(navigation).find("create")).blocked());
                assertNotNull(((Element.Button) form.render(navigation).find("submit")).blocked());
            }
        }
    }

    @Test
    void creationSavesTheDraftAndReturnsToDetailsOrContinuesQuickGrant() throws InterruptedException {
        for (boolean dialog : List.of(false, true)) {
            var storage = new DomainWriter(new NoStore(), owner.samples.snapshot(), Clock.systemUTC(), 4);
            storage.start();
            try {
                var services = Services.create(new DomainService(storage, Fixtures.SERVER, DomainRules.defaults()), Fixtures.NOW);
                var navigation = new FakeView(owner.player, owner.samples, false, null, services) {
                    Page current = Pages.of("main");
                    final java.util.Deque<Page> parents = new java.util.ArrayDeque<>();
                    @Override public boolean dialog() { return dialog; }
                    @Override public DomainSnapshot snapshot() { return storage.snapshot(); }
                    @Override public void open(Page page) { parents.push(current); current = page; }
                    @Override public void back() { current = parents.pop(); }
                    @Override public void backFrom(Page page) {
                        while (current != page) { back(); }
                        back();
                    }
                    @Override public void replace(Page page) { current = page; }
                    @Override public void fail(Component problem) { throw new AssertionError(problem); }
                    @Override public <T> void run(Supplier<CompletableFuture<Result<T, List<Failure>>>> change, Consumer<T> success) {
                        var result = change.get().join();
                        assertTrue(result.isOk(), result::toString);
                        success.accept(result.value());
                    }
                    void click(String id) { press(current.render(this), id, Click.LEFT, this); }
                };
                navigation.config = owner.config;
                navigation.click("teams");
                navigation.click("create");
                navigation.current.form().set("name", "建筑组");
                navigation.click("submit");
                assertEquals("members", navigation.current.render(navigation).variant());
                assertNotNull(storage.snapshot().roles(owner.player).authority().team("建筑组"));
                navigation.click("add");
                navigation.current.pageSize(28);
                navigation.click("select_page");
                navigation.click("apply_selection");
                assertEquals("confirm", navigation.current.id());
                assertTrue(storage.snapshot().roles(owner.player).authority().team("建筑组").members().isEmpty());
                navigation.click("confirm");
                assertEquals("members", navigation.current.render(navigation).variant());
                assertEquals(Set.copyOf(navigation.online()), storage.snapshot().roles(owner.player).authority().team("建筑组").members().keySet());
                navigation.current = Pages.of("grant");
                navigation.click("teams");
                navigation.current.form().set("name", "工程组");
                navigation.click("submit");
                assertEquals("where", navigation.current.render(navigation).variant());
                navigation.click("groups");
                var domain = owner.samples.subject("domain").domain();
                navigation.current.form().set("name", "主城分组");
                navigation.click("pick");
                navigation.click("domain_" + domain);
                navigation.click("apply_selection");
                assertEquals("主城分组", navigation.current.form().text("name"));
                navigation.click("submit");
                assertEquals("what", navigation.current.render(navigation).variant());
                var groups = storage.snapshot().roles(owner.player).authority().groups();
                assertEquals("主城分组", groups.getLast().name());
                assertEquals(domain, groups.getLast().plots().iterator().next().id());
            } finally { storage.stop(Duration.ofSeconds(1)); }
        }
    }

    @Test
    void adminOwnerCanEditGrantFlightFromMemberRulesWithoutEnablingBypass() throws InterruptedException {
        var domain = owner.samples.subject("domain").domain();
        var storage = new DomainWriter(new NoStore(), owner.snapshot(), Clock.systemUTC(), 4);
        storage.start();
        try {
            var services = Services.create(new DomainService(storage, Fixtures.SERVER, DomainRules.defaults()), Fixtures.NOW);
            var admin = new FakeView(owner.player, owner.samples, true, null, services) {
                boolean privileged = true;
                @Override public boolean administers(cn.chlchun.yiyundomain.core.model.Domain current) { return privileged; }
                @Override public boolean isAdmin() { return privileged; }
                @Override public DomainSnapshot snapshot() { return storage.snapshot(); }
                @Override public <T> void run(Supplier<CompletableFuture<Result<T, List<Failure>>>> change, Consumer<T> success) {
                    var result = change.get().join();
                    assertTrue(result.isOk(), result::toString);
                    success.accept(result.value());
                }
            };
            admin.translations = menus.texts(true, "rules", Locale.US);
            admin.config = owner.config;
            var page = new RulesPage(domain, new RuleSubject.OfMember(Samples.FRIEND));
            var overview = page.render(admin);
            var farming = overview.find("flag_farming");
            assertTrue(farming.facts().stream().map(admin::plain).anyMatch(line -> line.contains("✔") && line.contains("harvest")));
            var movement = overview.find("flag_movement");
            assertEquals(1, movement.facts().stream().map(admin::plain).filter(line -> line.contains("Flight ·")).count());
            assertNull(overview.find("flag_movement.grant_flight"));
            page.form().set("query", "grant_flight");
            assertTrue(page.render(owner).entries().isEmpty());
            var screen = page.render(admin);
            assertEquals(1, screen.entries().size());
            var flight = (Element.Button) screen.entries().getFirst();
            assertNull(flight.blocked());
            assertEquals("flag_movement.fly", flight.id());
            assertEquals("Flight", admin.plain(flight.label()));
            assertEquals("inherit", flight.state());
            assertTrue(flight.facts().stream().map(admin::plain).anyMatch(line -> line.contains("Existing ability only")));
            press(screen, flight.id(), Click.LEFT, admin);
            assertEquals(TriState.ALLOW, storage.snapshot().member(domain, Samples.FRIEND).overrides().get(BuiltinFlags.FLY));
            assertEquals(TriState.ALLOW, storage.snapshot().member(domain, Samples.FRIEND).overrides().get(BuiltinFlags.GRANT_FLIGHT));
            assertEquals("allow", page.render(admin).find(flight.id()).state());
            page.form().set("query", "flight");
            assertEquals(1, page.render(admin).entries().size());
            admin.privileged = false;
            press(page.render(admin), flight.id(), Click.LEFT, admin);
            assertEquals("deny", page.render(admin).find(flight.id()).state());
            assertEquals(TriState.ALLOW, storage.snapshot().member(domain, Samples.FRIEND).overrides().get(BuiltinFlags.GRANT_FLIGHT));
            press(page.render(admin), flight.id(), Click.SHIFT_LEFT, admin);
            var inherited = page.render(admin).find(flight.id());
            assertEquals("inherit", inherited.state());
            assertTrue(inherited.facts().stream().map(admin::plain).anyMatch(line -> line.contains("Grant flight")));
            assertEquals(TriState.INHERIT, storage.snapshot().member(domain, Samples.FRIEND).overrides().get(BuiltinFlags.FLY));
            assertEquals(TriState.ALLOW, storage.snapshot().member(domain, Samples.FRIEND).overrides().get(BuiltinFlags.GRANT_FLIGHT));
            admin.privileged = true;
            press(page.render(admin), flight.id(), Click.LEFT, admin);
            assertEquals("existing", page.render(admin).find(flight.id()).state());
            assertEquals(TriState.DENY, storage.snapshot().member(domain, Samples.FRIEND).overrides().get(BuiltinFlags.GRANT_FLIGHT));
            press(page.render(admin), flight.id(), Click.RIGHT, admin);
            assertEquals("allow", page.render(admin).find(flight.id()).state());
            press(page.render(admin), flight.id(), Click.SHIFT_LEFT, admin);
            assertEquals(TriState.INHERIT, storage.snapshot().member(domain, Samples.FRIEND).overrides().get(BuiltinFlags.GRANT_FLIGHT));
            assertEquals(TriState.INHERIT, storage.snapshot().member(domain, Samples.FRIEND).overrides().get(BuiltinFlags.FLY));
            assertTrue(!admin.actor().bypassChecks());
        } finally { storage.stop(Duration.ofSeconds(1)); }
    }

    @Test
    void flightRespectsRoleRestrictionsServerOverridesAndGuestInheritance() throws InterruptedException {
        var domain = owner.samples.subject("domain").domain();
        var storage = new DomainWriter(new NoStore(), owner.snapshot(), Clock.systemUTC(), 4);
        storage.start();
        try {
            var services = Services.create(new DomainService(storage, Fixtures.SERVER, DomainRules.defaults()), Fixtures.NOW);
            var editor = new FakeView(owner.player, owner.samples, false, null, services) {
                Page opened;
                @Override public boolean dialog() { return true; }
                @Override public DomainSnapshot snapshot() { return storage.snapshot(); }
                @Override public void open(Page page) { opened = page; }
                @Override public <T> void run(Supplier<CompletableFuture<Result<T, List<Failure>>>> change, Consumer<T> success) {
                    var result = change.get().join();
                    assertTrue(result.isOk(), result::toString);
                    success.accept(result.value());
                }
            };
            editor.config = owner.config;
            editor.translations = menus.texts(false, "rules", Locale.US);
            var guest = new RulesPage(domain, new RuleSubject.Guest());
            guest.form().set("query", "飞行");
            var flags = storage.snapshot().flags();
            var publicGrant = new FlagOverride(true, false, FlagVisibility.ADVANCED);
            var key = "flag_movement.fly";
            assertTrue(storage.reconfigure(snapshot -> snapshot.reconfigure(flags.withOverrides(Map.of(BuiltinFlags.GRANT_FLIGHT, publicGrant)),
                    WorldRules.NONE, Map.of())).join());
            press(guest.render(editor), key, Click.LEFT, editor);
            var friend = new RulesPage(domain, new RuleSubject.OfMember(Samples.FRIEND));
            friend.form().set("query", "movement.fly");
            var inherited = friend.render(editor).find(key);
            assertEquals("inherit", inherited.state());
            assertTrue(inherited.facts().stream().map(editor::plain).anyMatch(line -> line.contains("Grant flight")));
            var role = Pages.all().stream().filter(entry -> entry.id().equals("role")).findFirst().orElseThrow()
                    .factory().apply(owner.samples.subject("role"));
            press(role.render(editor), "flag_movement", Click.LEFT, editor);
            editor.translations = menus.texts(false, "category", Locale.US);
            for (var state : List.of("existing", "deny", "inherit")) {
                press(editor.opened.render(editor), key, Click.LEFT, editor);
                assertEquals(state, editor.opened.render(editor).find(key).state());
            }
            for (boolean permit : List.of(true, false)) {
                assertTrue(storage.reconfigure(snapshot -> snapshot.reconfigure(flags.withOverrides(Map.of(BuiltinFlags.GRANT_FLIGHT, publicGrant,
                        BuiltinFlags.FLY, new FlagOverride(true, true, null, permit))), WorldRules.NONE, Map.of())).join());
                var screen = friend.render(editor);
                var button = (Element.Button) screen.find(key);
                if (!permit) {
                    assertEquals("locked", button.state());
                    assertNotNull(button.blocked());
                    assertNull(button.action());
                } else {
                    press(screen, key, Click.LEFT, editor);
                    var rules = storage.snapshot().member(domain, Samples.FRIEND).overrides();
                    assertEquals(TriState.INHERIT, rules.get(BuiltinFlags.FLY));
                    assertEquals(TriState.ALLOW, rules.get(BuiltinFlags.GRANT_FLIGHT));
                }
            }
        } finally { storage.stop(Duration.ofSeconds(1)); }
    }

    @Test
    void grantAndRequestPickersSearchAcrossCategoriesButNeverExposeFlightGrants() {
        var domain = owner.samples.subject("domain").domain();
        for (boolean dialog : List.of(false, true)) {
            var navigation = new Navigation(dialog);
            var authority = navigation.snapshot().roles(navigation.player()).authority();
            press(Pages.of("grant").render(navigation), "team_" + authority.teams().getFirst().id(), Click.LEFT, navigation);
            press(navigation.opened.render(navigation), "group_" + authority.groups().getFirst().id(), Click.LEFT, navigation);
            press(navigation.opened.render(navigation), "flag", Click.LEFT, navigation);
            press(navigation.opened.render(navigation), "category_container", Click.LEFT, navigation);
            Page picker = navigation.opened;
            for (String query : List.of("收割作物", "HARVEST CROPS", "farming.harvest")) {
                picker.form().set("query", query);
                var result = picker.render(navigation);
                assertEquals(1, result.entries().size(), query);
                assertNotNull(result.entries().getFirst().icon().item());
                press(result, result.entries().getFirst().id(), Click.LEFT, navigation);
                assertEquals("when", navigation.opened.render(navigation).variant());
            }
            picker.form().set("query", "grant_flight");
            assertTrue(picker.render(navigation).entries().isEmpty());
            assertEquals(0, navigation.submissions);
            var visitor = new Navigation(dialog, new UUID(7, 7));
            var ask = Pages.of("ask", domain).render(visitor);
            press(ask, "category_container", Click.LEFT, visitor);
            assertEquals(0, visitor.submissions);
            visitor.opened.form().set("query", "container.chest");
            var result = visitor.opened.render(visitor);
            assertEquals(1, result.entries().size());
            press(result, result.entries().getFirst().id(), Click.LEFT, visitor);
            assertEquals(1, visitor.submissions);
        }
    }

    @Test
    void visitorsGetCenteredActionsAndCanOnlyInspectTheirOwnPermissions() {
        var domain = owner.samples.subject("domain").domain();
        var visitor = new Navigation(false, new UUID(7, 7));
        var screen = Pages.of("domain", domain).render(visitor);
        var arrangement = ChestArrangement.arrange(menus.chest(Locale.ROOT).layout("domain"), screen, 0);
        for (int slot : List.of(11, 13, 15, 21, 23)) { assertTrue(arrangement.slots().get(slot) instanceof ChestArrangement.Slot.Of); }
        press(screen, "mine", Click.LEFT, visitor);
        var check = visitor.opened.render(visitor);
        assertEquals(List.of("query"), check.elements().stream().map(Element::id).toList());
        assertTrue(check.entries().stream().allMatch(row -> row instanceof Element.Button button && button.action() == null && button.facts().size() == 1));
        visitor.opened.form().set("query", "grant_flight");
        assertTrue(visitor.opened.render(visitor).entries().isEmpty());
        var member = Pages.of("domain", domain).render(new Navigation(false, Samples.FRIEND));
        assertNotNull(member.find("leave"));
        assertNull(member.find("members"));
        assertNull(member.find("join"));
    }

    @Test
    void teamRecordsFilterAndShortcutsOnlyOpenReviewScreens() {
        var navigation = new Navigation(false);
        var team = owner.snapshot().roles(owner.player).authority().teams().getFirst();
        var teams = Pages.of("teams");
        teams.form().set("query", "garden");
        press(teams.render(navigation), "team_" + team.id(), Click.LEFT, navigation);
        var details = navigation.opened;
        details.form().set("query", "steve");
        var screen = details.render(navigation);
        assertEquals(1, screen.entries().size());
        for (var click : List.of(Click.LEFT, Click.RIGHT)) {
            press(screen, "player_" + Samples.FRIEND, click, navigation);
            assertEquals("confirm", navigation.opened.id());
        }
        press(screen, "records", Click.LEFT, navigation);
        var grants = navigation.opened;
        navigation.translations = menus.texts(true, "grants", Locale.US);
        for (String query : List.of("gardeners", "castle", "gardener")) {
            grants.form().set("query", query);
            assertEquals(1, grants.render(navigation).entries().size(), query);
        }
        grants.form().set("duration", "soon");
        assertTrue(grants.render(navigation).entries().isEmpty());
        grants.form().set("duration", "permanent");
        press(grants.render(navigation), "grant_0", Click.RIGHT, navigation);
        assertEquals("players", navigation.opened.id());
        assertEquals(0, navigation.submissions);
    }

    @Test
    void creationUsesSixRowsAndKeepsTheConfirmationInTheSameSlot() {
        for (var locale : List.of(Locale.ROOT, Locale.US)) {
            for (String id : List.of("teams", "groups", "create_role", "save_template")) {
                var navigation = new Navigation(false);
                var page = Pages.of(id);
                if (id.equals("teams") || id.equals("groups")) {
                    press(page.render(navigation), "create", Click.LEFT, navigation);
                    page = navigation.opened;
                }
                var screen = page.render(navigation);
                var layout = menus.chest(locale).layout(id).variant(screen.variant());
                assertEquals(54, layout.size());
                var initial = ChestArrangement.arrange(layout, screen, 0);
                assertTrue(initial.slots().get(46) instanceof ChestArrangement.Slot.Back);
                assertTrue(initial.slots().get(40) instanceof ChestArrangement.Slot.Info);
                var confirm = (Element.Button) ((ChestArrangement.Slot.Of) initial.slots().get(49)).element();
                assertNotNull(confirm.blocked());
                assertEquals(org.bukkit.Material.GRAY_DYE, ChestRenderer.look(layout, menus.chestTheme(), confirm, confirm.state()).material().material());
                page.form().set("name", "Builders");
                var ready = (Element.Button) page.render(navigation).find(confirm.id());
                assertNull(ready.blocked());
                assertEquals(org.bukkit.Material.EMERALD_BLOCK, ChestRenderer.look(layout, menus.chestTheme(), ready, ready.state()).material().material());
            }
        }
    }

    @Test
    void rosterPickerCommitsOnlyOnApplyAndPreservesFieldsAcrossFiltersAndDetails() {
        for (boolean dialog : List.of(false, true)) {
            for (String id : List.of("teams", "groups")) {
                var navigation = new Navigation(dialog);
                press(Pages.of(id).render(navigation), "create", Click.LEFT, navigation);
                var draft = navigation.opened;
                draft.form().set("name", "Builders");
                if (id.equals("teams")) { draft.form().set("minutes", "120"); }
                press(draft.render(navigation), "pick", Click.LEFT, navigation);
                var picker = navigation.opened;
                var list = picker.render(navigation);
                var row = list.entries().stream().filter(entry -> ((Element.Button) entry).blocked() == null).findFirst().orElseThrow();
                press(list, row.id(), Click.RIGHT, navigation);
                assertEquals("detail", navigation.opened.render(navigation).variant());
                assertEquals("", picker.render(navigation).find(row.id()).state());
                press(list, row.id(), Click.LEFT, navigation);
                picker.form().set("query", "missing_xyz");
                assertTrue(picker.render(navigation).entries().isEmpty());
                picker.clearSearch(navigation);
                picker.form().set("selection", "inside");
                assertEquals("selected", picker.render(navigation).find(row.id()).state());
                press(picker.render(navigation), "apply_selection", Click.LEFT, navigation);
                assertTrue(navigation.returned);
                assertEquals("Builders", draft.form().text("name"));
                if (id.equals("teams")) { assertEquals(120, draft.form().number("minutes")); }
                press(draft.render(navigation), "pick", Click.LEFT, navigation);
                var cancelled = navigation.opened;
                press(cancelled.render(navigation), row.id(), Click.LEFT, navigation);
                navigation.back();
                press(draft.render(navigation), "pick", Click.LEFT, navigation);
                assertEquals("selected", navigation.opened.render(navigation).find(row.id()).state());
                assertEquals(0, navigation.submissions);
            }
        }
    }

    @Test
    void teamDurationCyclesParsesUnitsAndRejectsInvalidOrDisallowedValues() {
        var navigation = new Navigation(false);
        press(Pages.of("teams").render(navigation), "create", Click.LEFT, navigation);
        var draft = navigation.opened;
        var field = (Element.Field) draft.render(navigation).find("minutes");
        var form = draft.form();
        assertEquals(0, form.number("minutes"));
        form.adjust(field, Click.LEFT);
        assertEquals(30, form.number("minutes"));
        form.adjust(field, Click.RIGHT);
        assertEquals(0, form.number("minutes"));
        assertNull(form.accept(field, "2h"));
        assertEquals(120, form.number("minutes"));
        assertNull(form.accept(field, "7d"));
        assertEquals(10080, form.number("minutes"));
        for (String invalid : List.of("31d", "-1", "1s", "", "999999999999999w")) {
            assertNotNull(form.accept(field, invalid));
            assertEquals(10080, form.number("minutes"));
        }
        navigation.quotas = new cn.chlchun.yiyundomain.core.rules.AccessLimits(3, 5, 3, 5, 5, 5, true, true, false, 60);
        field = (Element.Field) draft.render(navigation).find("minutes");
        assertEquals(List.of(30, 60), ((Input.Number) field.input()).durations());
        assertNotNull(form.accept(field, "0"));
        assertNotNull(form.accept(field, "2h"));
        assertNull(form.accept(field, "30m"));
    }

    @Test
    void groupPageSelectionFollowsTheRenderedPageAndRetainsFilteredChoices() {
        for (boolean dialog : List.of(false, true)) {
            var navigation = new Navigation(dialog);
            press(Pages.of("groups").render(navigation), "create", Click.LEFT, navigation);
            press(navigation.opened.render(navigation), "pick", Click.LEFT, navigation);
            var page = navigation.opened;
            page.pageSize(1);
            var list = page.render(navigation);
            var available = list.entries().stream().filter(row -> ((Element.Button) row).blocked() == null).toList();
            assertTrue(available.size() >= 2);
            page.index(list.entries().indexOf(available.getLast()));
            press(list, "select_page", Click.LEFT, navigation);
            page.form().set("selection", "inside");
            page.changed(navigation, "selection");
            assertEquals(0, page.index());
            assertEquals(List.of(available.getLast().id()), page.render(navigation).entries().stream().map(Element::id).toList());
            page.form().set("query", "not-a-domain");
            assertTrue(page.render(navigation).entries().isEmpty());
            page.clearSearch(navigation);
            press(page.render(navigation), "clear_page", Click.LEFT, navigation);
            assertTrue(page.render(navigation).entries().isEmpty());
            assertEquals(0, navigation.submissions);
        }
    }

    @Test
    void groupMembershipIsOwnerOnlyAndChangesWaitForConfirmation() {
        var domain = owner.samples.subject("domain").domain();
        for (boolean dialog : List.of(false, true)) {
            var navigation = new Navigation(dialog);
            var other = new FakeView(Samples.FRIEND, owner.samples, true, null, owner.services);
            other.config = owner.config;
            assertNull(Pages.of("domain", domain).render(other).find("groups"));
            press(Pages.of("domain", domain).render(navigation), "groups", Click.LEFT, navigation);
            var membership = navigation.opened;
            var screen = membership.render(navigation);
            assertEquals("membership", screen.variant());
            var row = screen.entries().getFirst();
            assertEquals("selected", row.state());
            assertNotNull(((Element.Button) screen.find("apply")).blocked());
            press(screen, row.id(), Click.LEFT, navigation);
            var changed = membership.render(navigation);
            assertEquals("", changed.find(row.id()).state());
            assertNull(((Element.Button) changed.find("apply")).blocked());
            press(changed, "apply", Click.LEFT, navigation);
            assertEquals("confirm", navigation.opened.id());
            assertEquals(0, navigation.submissions);
            press(navigation.opened.render(navigation), "confirm", Click.LEFT, navigation);
            assertEquals(1, navigation.submissions);
        }
    }

    @Test
    void existingRegionsOfferDirectSaveWithoutASecondDraftToolbar() {
        var domain = owner.snapshot().domain(owner.samples.subject("domain").domain());
        for (boolean dialog : List.of(false, true)) {
            var navigation = new Navigation(dialog);
            var page = new RegionsPage(domain.id());
            var clean = page.render(navigation);
            for (String action : List.of("undo", "redo", "discard", "save")) {
                assertTrue(clean.find(action) == null, action);
            }
            assertTrue(((Element.Button) clean.find("preview")).blocked() == null);
            assertTrue(!page.interceptBack(navigation, true));
            navigation.work = RegionDraft.edit(domain);
            navigation.work.start(RegionDraft.Operation.RESIZE, 1);
            var session = EditSession.selection(domain.world(), domain.bounds());
            session.set(domain.bounds().moveFace(Face.EAST, -1));
            navigation.draft = new View.Draft(session, null, List.of(), true);
            var screen = new EditPage().render(navigation);
            assertEquals("Save changes", navigation.plain(screen, screen.find("confirm").label()));
            assertTrue(texts(screen).stream().noneMatch(line -> navigation.plain(screen, line).contains("draft")));
            press(screen, "confirm", Click.LEFT, navigation);
            assertEquals(1, navigation.submissions);
            assertTrue(navigation.opened == null);
            assertEquals(domain.shape(), navigation.work.shape());
            navigation.work.start(RegionDraft.Operation.CUT, 0);
            session.set(Fixtures.box(24, 40, -32, 31, 119, 31));
            var review = page.render(navigation);
            assertEquals("Subtract selection", navigation.plain(review, review.find("apply").label()));
            assertTrue(review.find("stop") != null && review.find("save") == null);
            press(review, "apply", Click.LEFT, navigation);
            assertEquals(2, navigation.submissions);
            session.set(Fixtures.box(23, 40, -32, 31, 119, 31));
            press(review, "apply", Click.LEFT, navigation);
            assertEquals(2, navigation.submissions);
            assertEquals(domain.shape(), navigation.work.shape());
        }
    }

    @Test
    void regionNamesHaveIndependentInputsAndNeverShowAreaFeedback() {
        var domain = owner.snapshot().domain(owner.samples.subject("domain").domain());
        for (boolean dialog : List.of(false, true)) {
            var navigation = new Navigation(dialog);
            var saved = new RegionsPage(domain.id());
            var list = saved.render(navigation);
            press(list, list.entries().getFirst().id(), Click.LEFT, navigation);
            var details = saved.render(navigation);
            assertNull(details.find("name"));
            press(details, "separate", Click.LEFT, navigation);
            assertEquals("", navigation.initial);
            assertTrue(navigation.plain(details, navigation.promptLabel).contains("New domain name"));
            navigation.answer.accept("");
            assertEquals("Enter a name for the new domain", navigation.plain(details, navigation.failure));
            var draft = new RegionsPage(null);
            var shape = domain.shape().rename(1, "Garden");
            navigation.work = new RegionDraft(domain.world(), null, 0, shape, null);
            press(draft.render(navigation), "part_1", Click.LEFT, navigation);
            var named = draft.render(navigation);
            assertEquals(dialog, named.find("clear_name") != null);
            assertNull(named.find("separate"));
            press(named, "rename", Click.LEFT, navigation);
            assertEquals("Garden", navigation.initial);
            assertEquals("Name for region #1", navigation.plain(named, navigation.promptLabel));
            navigation.answer.accept("Garden");
            assertEquals("The region name has not changed", navigation.plain(named, navigation.failure));
            assertFalse(navigation.work.canUndo());
            press(named, "rename", Click.LEFT, navigation);
            navigation.work.stage(shape.rename(1, "Storage"));
            navigation.answer.accept("Stale");
            assertEquals("Storage", navigation.work.shape().region(1).name());
            assertEquals("Domain changed. Reload before editing", navigation.plain(named, navigation.failure));
            if (!dialog) {
                navigation.work.stage(shape.rename(1, ""));
                press(draft.render(navigation), "rename", Click.RIGHT, navigation);
                assertEquals("This region has no name to clear", navigation.plain(named, navigation.failure));
            }
            assertEquals(0, navigation.submissions);
        }
    }

    @Test
    void creationToolbarStaysVisibleAndExitRequiresAnExplicitChoice() throws ConfigException {
        var domain = owner.snapshot().domain(owner.samples.subject("domain").domain());
        var layout = ChestLayout.load("regions", load("ui/chest/regions.yml"), theme());
        for (boolean dialog : List.of(false, true)) {
            var navigation = new Navigation(dialog);
            var page = new RegionsPage(null);
            navigation.work = new RegionDraft(domain.world(), null, 0, domain.shape(), null);
            var clean = page.render(navigation);
            navigation.work.stage(domain.shape().rename(1, "changed"));
            var dirty = page.render(navigation);
            var before = ChestArrangement.arrange(layout, clean, 0);
            var after = ChestArrangement.arrange(layout, dirty, 0);
            for (int slot : List.of(47, 48, 49, 51, 52)) {
                var first = (ChestArrangement.Slot.Of) before.slots().get(slot);
                var second = (ChestArrangement.Slot.Of) after.slots().get(slot);
                assertEquals(first.element().id(), second.element().id());
            }
            assertTrue(((Element.Button) dirty.find("save")).blocked() == null);
            press(dirty, "undo", Click.LEFT, navigation);
            assertEquals(domain.shape(), navigation.work.shape());
            press(page.render(navigation), "redo", Click.LEFT, navigation);
            var saved = navigation.work.save();
            press(page.render(navigation), "discard", Click.LEFT, navigation);
            assertEquals("confirm", navigation.opened.id());
            assertEquals(saved, navigation.work.save());
            assertTrue(page.interceptBack(navigation, !dialog));
            assertEquals("draft_exit", navigation.opened.id());
            var options = navigation.opened.render(navigation);
            assertEquals(Set.of("save", "keep", "discard", "continue"), options.elements().stream().map(Element::id).collect(Collectors.toSet()));
            press(options, "keep", Click.LEFT, navigation);
            assertTrue(navigation.closed);
            assertEquals(saved, navigation.work.save());
        }
    }

    @Test
    void flatAdjustmentHasNoHeightOrStandalonePriceAndCreationDoesNotSubmitOnExit() {
        for (boolean dialog : List.of(false, true)) {
            var navigation = new Navigation(dialog);
            var area = Fixtures.box(100, -64, 100, 115, 319, 115);
            navigation.work = new RegionDraft(Fixtures.WORLD, null, 0, DomainShape.flat(area), null);
            var create = new CreatePage();
            assertTrue(create.render(navigation).find("adjust") != null);
            assertTrue(create.interceptBack(navigation, !dialog));
            press(navigation.opened.render(navigation), "save", Click.LEFT, navigation);
            assertTrue(navigation.returned);
            navigation.work.start(RegionDraft.Operation.RESIZE, 1);
            var session = EditSession.selection(Fixtures.WORLD, area);
            var limits = new FaceLimits(navigation.snapshot(), Fixtures.WORLD, navigation.player(), null, null,
                    navigation.limits(), navigation.height(), true, List.of());
            navigation.draft = new View.Draft(session, limits, List.of(), true);
            var edit = new EditPage();
            var screen = edit.render(navigation);
            for (String action : List.of("confirm", "cancel", "undo", "redo", "world", "max", "east", "push_north")) {
                assertTrue(screen.find(action) != null, action);
            }
            for (String action : List.of("height", "up", "down", "push_up", "push_down")) {
                assertTrue(screen.find(action) == null, action);
            }
            assertTrue(screen.info().stream().anyMatch(line -> navigation.plain(screen, line.text()).contains("region draft")));
            session.set(area.moveFace(Face.EAST, 2));
            edit.render(navigation);
            assertTrue(edit.interceptBack(navigation, !dialog));
            assertEquals("draft_exit", navigation.opened.id());
            assertEquals(area, navigation.work.shape().envelope());
            navigation.draft = new View.Draft(EditSession.selection(Fixtures.WORLD, area), limits, List.of());
            assertTrue(!edit.resume(navigation));
        }
    }

    @Test
    void chestShortcutsOpenTheIntendedPageWithoutSubmittingChanges() {
        var navigation = new Navigation(false);
        Screen main = Pages.of("main").render(navigation);
        for (String id : List.of("groups", "teams")) {
            press(main, id, Click.RIGHT, navigation);
            assertEquals("create", navigation.opened.render(navigation).variant());
        }
        press(main, "access", Click.RIGHT, navigation);
        assertEquals("grant", navigation.opened.id());
        press(main, "domains", Click.RIGHT, navigation);
        navigation.opened.render(navigation);
        assertEquals("MEMBER", navigation.opened.form().text("filter"));
        var id = owner.samples.subject("domain").domain();
        Screen domain = Pages.of("domain", id).render(navigation);
        assertTrue(domain.find("border") != null && domain.find("regions") != null && domain.find("subdomains") != null);
        press(domain, "members", Click.RIGHT, navigation);
        assertEquals("players", navigation.opened.id());
        press(domain, "members", Click.LEFT, navigation);
        Screen members = navigation.opened.render(navigation);
        assertEquals("members", members.id());
        press(members, members.entries().getFirst().id(), Click.RIGHT, navigation);
        assertEquals("rules", navigation.opened.id());
        assertEquals(0, navigation.submissions);
    }

    @Test
    void permissionsOfferBothRoutesInChestAndDialog() {
        var domain = owner.samples.subject("domain").domain();
        for (boolean dialog : List.of(false, true)) {
            Navigation navigation = new Navigation(dialog);
            Screen home = new cn.chlchun.yiyundomain.paper.ui.page.ManagePage(domain).render(navigation);
            assertEquals(dialog, home.find("environment") != null);
            press(home, "permissions", Click.LEFT, navigation);
            Screen guest = navigation.opened.render(navigation);
            assertEquals("Environment rules", navigation.plain(guest, guest.find("kind").label()));
            press(home, dialog ? "environment" : "permissions", dialog ? Click.LEFT : Click.RIGHT, navigation);
            Screen environment = navigation.opened.render(navigation);
            assertEquals("Guest permissions", navigation.plain(environment, environment.find("kind").label()));
            assertTrue(environment.entries().stream().noneMatch(entry -> entry.id().contains("container")));
        }
    }

    @Test
    void filtersUseVisibleOptionsAndSearchClearsOnlyTheQuery() {
        Page page = new DomainsPage(DomainsPage.Filter.ALL);
        Screen screen = page.render(owner);
        Element.Field field = (Element.Field) screen.find("filter");
        assertEquals(5, ((Input.Choice) field.input()).options().size());
        assertEquals("OWNED", page.form().text("filter"));
        page.form().adjust(field, Click.RIGHT);
        assertEquals("LET", page.form().text("filter"));
        page.form().adjust(field, Click.LEFT);
        assertEquals("OWNED", page.form().text("filter"));
        page.form().accept(field, "ALL");
        assertEquals("OWNED", page.form().text("filter"));
        page.form().set("sort", "AREA");
        page.form().set("query", "castle");
        page.index(4);
        Navigation dialog = new Navigation(true);
        press(page.render(dialog), "clear_query", Click.LEFT, dialog);
        assertEquals("", page.form().text("query"));
        assertEquals(0, page.index());
        assertEquals("AREA", page.form().text("sort"));
        assertTrue(page.render(dialog).find("clear_query") == null);
    }

    @Test
    void optionPickerHighlightsAndReturnsTheActualValueAcrossPages() {
        List<Input.Option> choices = java.util.stream.IntStream.range(0, 60)
                .mapToObj(value -> new Input.Option("id" + value, Component.text("Option " + value))).toList();
        List<String> picked = new ArrayList<>();
        Page picker = new OptionPicker(Component.text("Sort"), Icon.named("sort"), new Input.Choice(choices), "id39",
                (_, value) -> picked.add(value));
        Screen screen = picker.render(owner);
        assertEquals(60, screen.entries().size());
        assertEquals("selected", ((Element.Button) screen.entries().get(39)).state());
        assertEquals("", ((Element.Button) screen.entries().get(59)).state());
        press(screen, "option_59", Click.LEFT, owner);
        assertEquals(List.of("id59"), picked);
    }

    @Test
    void chestLoreUsesTheSelectedValueAndLimitsLargeLists() throws ConfigException {
        UiConfig config = UiConfig.load(new ConfigFiles(directory, PagesTest.class.getClassLoader()));
        Page page = new DomainsPage(DomainsPage.Filter.OWNED);
        var builder = Screen.of(page, Component.text("List"), Icon.named("home"));
        List<Input.Option> choices = java.util.stream.IntStream.range(0, 21)
                .mapToObj(value -> new Input.Option("id" + value, Component.text("Option " + value))).toList();
        builder.choice("sort", Icon.named("sort"), "id10", choices);
        builder.choice("world", Icon.named("map"), "id0", choices.subList(0, 1));
        builder.search(owner, Icon.named("search"), 32);
        builder.button("filter", Icon.named("filter")).blocked(Component.text("Locked")).hint(Component.text("Hidden hint")).on((_, _) -> {});
        Screen screen = builder.build();
        for (Locale locale : List.of(Locale.US, Locale.SIMPLIFIED_CHINESE)) {
            Paint paint = new Paint(config.theme(true), locale, CustomItems.NONE, config.texts(true, page.id(), locale), Map.of());
            ChestRenderer renderer = new ChestRenderer(paint, config.chestTheme(), config.chest(page.id()), screen, page.form(), null, false, true, false);
            var sort = renderer.presentation(screen.find("sort"));
            var plain = PlainTextComponentSerializer.plainText();
            String label = plain.serialize(paint.translate(sort.label()));
            assertTrue(label.endsWith("» Option 10"), label);
            List<String> lines = sort.lore().stream().map(plain::serialize).toList();
            assertEquals(8, lines.stream().filter(line -> line.contains("Option ")).count());
            assertEquals(1, lines.stream().filter(line -> line.contains("▸ Option 10")).count());
            assertTrue(lines.stream().anyMatch(line -> line.contains("↑")) && lines.stream().anyMatch(line -> line.contains("↓")));
            assertTrue(lines.stream().anyMatch(line -> line.contains("Shift+")));
            assertTrue(renderer.presentation(screen.find("world")).lore().isEmpty());
            assertTrue(renderer.presentation(screen.find("filter")).lore().stream().map(plain::serialize).noneMatch(line -> line.contains("Hidden hint")));
            page.form().set("query", "");
            int hints = renderer.presentation(screen.find("query")).lore().size();
            page.form().set("query", "castle");
            assertEquals(hints + 1, renderer.presentation(screen.find("query")).lore().size());
        }
    }

    @Test
    void elementsAreUniqueWithinAPage() {
        SCREENS.forEach((id, screens) -> screens.forEach(screen -> {
            List<String> ids = Stream.concat(screen.elements().stream(), screen.entries() == null ? Stream.empty() : screen.entries().stream())
                    .map(Element::id).toList();
            assertEquals(ids.size(), Set.copyOf(ids).size(), id + ": " + ids);
        }));
    }

    private static List<String> index(String kind) throws ConfigException {
        return new ConfigFiles(directory, PagesTest.class.getClassLoader()).bundled("ui/" + kind + "/index.txt");
    }

    private static ConfigurationNode load(String file) throws ConfigException {
        return new ConfigFiles(directory, PagesTest.class.getClassLoader()).load(file);
    }

    /// 边框和装饰的名称；材质要在服务器上才能读取。
    private static ChestTheme theme() throws ConfigException {
        Map<String, ChestTheme.Frame> frames = new HashMap<>();
        load("ui/chest/theme.yml").node("frames").childrenMap().keySet()
                .forEach(name -> frames.put(name.toString(), new ChestTheme.Frame(Look.NONE, Look.NONE, null, null)));
        return new ChestTheme(new Theme(Map.of(), Map.of(), 1, Map.of(), Map.of()), Look.NONE, frames, Map.of(), Map.of(), Map.of(),
                new ChestTheme.Lore(Component.empty(), Component.empty(), Component.empty(), Component.empty(), Component.empty(),
                        Component.empty(), Component.empty(), true, 38, 8));
    }

    private static Set<String> elements(String page) {
        return Objects.requireNonNull(SCREENS.get(page), page).stream().flatMap(screen -> screen.elements().stream()).map(Element::id)
                .collect(Collectors.toSet());
    }

    /// 防止布局文件里写错元素名。
    @Test
    void layoutsOnlyMentionElementsThatExist() throws ConfigException {
        var unknown = new java.util.TreeMap<String, Set<String>>();
        for (String page : index("chest")) {
            ChestLayout layout = ChestLayout.load(page, load("ui/chest/" + page + ".yml"), theme());
            if (!page.equals("_default")) {
                Set<String> known = new TreeSet<>(elements(page));
                known.addAll(UNSEEN.getOrDefault(page, Set.of()));
                Set<String> mentioned = java.util.stream.Stream.concat(java.util.stream.Stream.of(layout), layout.variants().values().stream())
                        .flatMap(variant -> variant.positions().values().stream()).flatMap(List::stream)
                        .filter(position -> position.type() == ChestLayout.Type.BUTTON).map(ChestLayout.Placement::source)
                        .collect(Collectors.toCollection(TreeSet::new));
                mentioned.addAll(layout.hidden());
                mentioned.removeAll(known);
                if (!mentioned.isEmpty()) { unknown.put(page, mentioned); }
            }
        }
        assertEquals(Map.of(), unknown);
    }

    @Test
    void variantPreviewsRenderTheRequestedStepWithSampleData() {
        var samples = owner.samples;
        for (String id : List.of("grant", "access", "groups", "teams", "grants", "templates")) {
            for (String variant : menus.variants(id, Locale.ROOT)) {
                var screen = Pages.preview(Pages.find(id), samples.subject(id), variant, owner).render(owner);
                assertEquals(variant, screen.variant(), id);
                if (variant.equals("when")) { assertTrue(screen.find("minutes") instanceof Element.Field); }
            }
        }
    }

    @Test
    void bothDialogLocalesCoverEveryPageAndAllRenderedFieldsAndButtons() throws ConfigException {
        assertEquals(SCREENS.keySet(), index("dialog").stream().filter(page -> !page.equals("_default")).collect(Collectors.toSet()));
        for (var locale : List.of(Locale.ROOT, Locale.US)) {
            DIALOG_SCREENS.forEach((id, screens) -> screens.forEach(screen -> {
                var layout = menus.dialog(locale).layout(id).variant(screen.variant());
                var arranged = DialogArrangement.arrange(layout, screen, 0, screen.arguments(), _ -> true);
                for (var element : screen.elements()) {
                    if (id.equals("edit") && element.id().startsWith("push_")) { continue; }
                    boolean shown = element instanceof Element.Field ? arranged.fields().contains(element) : arranged.contains(element);
                    assertTrue(shown, locale + "/" + id + ": " + element.id());
                }
                if (screen.entries() != null) { assertTrue(layout.list() != null, id); }
            }));
        }
    }

    /// 每个页面都有自己的箱子布局，不靠默认的凑合。
    @Test
    void everyPageHasItsOwnChestLayout() throws ConfigException {
        assertEquals(SCREENS.keySet(), index("chest").stream().filter(page -> !page.equals("_default")).collect(Collectors.toSet()));
    }

    /// 每个元素都能在箱子里找到。
    @Test
    void everyElementHasASlotInTheChest() throws ConfigException {
        Map<String, ChestLayout> layouts = new HashMap<>();
        for (String page : index("chest")) {
            layouts.put(page, ChestLayout.load(page, load("ui/chest/" + page + ".yml"), theme()));
        }
        SCREENS.forEach((id, screens) -> screens.forEach(screen -> {
            ChestLayout layout = layouts.getOrDefault(id, layouts.get("_default")).variant(screen.variant());
            ChestArrangement arrangement = ChestArrangement.arrange(layout, screen, 0);
            List<String> shown = arrangement.slots().values().stream()
                    .map(slot -> slot instanceof ChestArrangement.Slot.Of(Element element) ? element.id() : null)
                    .filter(Objects::nonNull).toList();
            assertEquals(shown.size(), Set.copyOf(shown).size(), id + " 有元素出现了两次");
            assertTrue(shown.containsAll(screen.elements().stream().map(Element::id)
                    .filter(element -> !layout.hidden().contains(element)).toList()), id + ": " + shown);
            assertEquals(ChestArrangement.SIZE, arrangement.slots().size(), id);
            // 自带的布局不能挤：按钮不占用边框。
            for (Map.Entry<Integer, ChestArrangement.Slot> slot : arrangement.slots().entrySet()) {
                var controls = layout.positions().getOrDefault(slot.getKey(), List.of());
                assertTrue(controls.stream().noneMatch(control -> control.type() == ChestLayout.Type.DECORATION) || !(slot.getValue() instanceof ChestArrangement.Slot.Of),
                        id + " 的按钮占用了边框: " + shown);
            }
        }));
    }
}
