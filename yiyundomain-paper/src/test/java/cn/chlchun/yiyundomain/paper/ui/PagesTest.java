/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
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
import cn.chlchun.yiyundomain.core.model.ClaimModes;
import cn.chlchun.yiyundomain.core.mail.MailPolicy;
import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.DomainStore;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.service.Services;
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
    private static final Map<String, Set<String>> UNSEEN = Map.of("offer", Set.of("decline"), "admin_domain", Set.of("unfreeze", "restore", "purge"));

    @TempDir
    private static Path directory;
    private static Messages messages;
    private static UiConfig menus;
    private static FakeView owner;
    private static DomainWriter writer;
    private static final Map<String, List<Screen>> SCREENS = new LinkedHashMap<>();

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
            List<Screen> screens = new ArrayList<>();
            for (UUID player : List.of(viewer, Samples.OWNER, Samples.FRIEND, Samples.TENANT, new UUID(7, 7))) {
                for (boolean admin : new boolean[] {false, true}) {
                    for (BigDecimal balance : new BigDecimal[] {null, BigDecimal.TEN}) {
                        for (EditSession session : new EditSession[] {null, samples.draft(entry.id())}) {
                            FakeView view = new FakeView(player, samples, admin, balance, services);
                            view.translations = menus.texts(true, entry.id(), Locale.US);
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
            if (entry.id().equals("regions")) {
                var navigation = new Navigation(false);
                navigation.work = new RegionDraft(Fixtures.WORLD, null, 0, DomainShape.of(samples.draft("create").draft()), null);
                screens.add(new RegionsPage(null).render(navigation));
            }
            SCREENS.put(entry.id(), screens);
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
        if (screen.empty() != null) {
            texts.add(screen.empty());
        }
        Stream.concat(screen.elements().stream(), screen.entries() == null ? Stream.empty() : screen.entries().stream()).forEach(element -> {
            texts.add(element.label());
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
        SCREENS.forEach((id, screens) -> screens.forEach(screen -> texts(screen).forEach(text -> {
            for (Locale locale : List.of(Locale.US, Locale.SIMPLIFIED_CHINESE)) {
                for (boolean chest : List.of(true, false)) {
                    String plain = PlainTextComponentSerializer.plainText().serialize(menus.texts(chest, id, locale).renderer().render(text, locale));
                    if (LEFTOVER.matcher(plain).find() && !plain.contains("<gold>")) {
                        broken.add(id + ": " + plain);
                    }
                }
            }
        })));
        assertEquals(Set.of(), broken);
    }

    private static final class Navigation extends FakeView {
        private final boolean dialog;
        private Page opened;
        private RegionDraft work;
        private boolean closed;
        private boolean returned;
        private int submissions;

        Navigation(boolean dialog) {
            super(owner.player, owner.samples, false, null, owner.services);
            translations = menus.texts(!dialog, "_default", Locale.US);
            this.dialog = dialog;
            config = owner.config;
        }

        @Override public boolean dialog() { return dialog; }
        @Override public void open(Page page) { opened = page; }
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
            assertEquals("Save changes", owner.plain(screen.find("confirm").label()));
            assertTrue(texts(screen).stream().noneMatch(line -> owner.plain(line).contains("draft")));
            press(screen, "confirm", Click.LEFT, navigation);
            assertEquals(1, navigation.submissions);
            assertTrue(navigation.opened == null);
            assertEquals(domain.shape(), navigation.work.shape());
            navigation.work.start(RegionDraft.Operation.CUT, 0);
            session.set(Fixtures.box(24, 40, -32, 31, 119, 31));
            var review = page.render(navigation);
            assertEquals("Subtract selection", owner.plain(review.find("apply").label()));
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
            assertTrue(screen.info().stream().anyMatch(line -> owner.plain(line.text()).contains("region draft")));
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
    void permissionsOfferBothRoutesInChestAndDialog() {
        var domain = owner.samples.subject("domain").domain();
        for (boolean dialog : List.of(false, true)) {
            Navigation navigation = new Navigation(dialog);
            Screen home = new cn.chlchun.yiyundomain.paper.ui.page.ManagePage(domain).render(navigation);
            assertEquals(dialog, home.find("environment") != null);
            press(home, "permissions", Click.LEFT, navigation);
            Screen guest = navigation.opened.render(navigation);
            assertEquals("Environment rules", owner.plain(guest.find("kind").label()));
            press(home, dialog ? "environment" : "permissions", dialog ? Click.LEFT : Click.RIGHT, navigation);
            Screen environment = navigation.opened.render(navigation);
            assertEquals("Guest permissions", owner.plain(environment.find("kind").label()));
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
            ChestRenderer renderer = new ChestRenderer(paint, config.chestTheme(), config.chest(page.id()), screen, page.form(), null, false, true);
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
        for (String page : index("chest")) {
            ChestLayout layout = ChestLayout.load(page, load("ui/chest/" + page + ".yml"), theme());
            if (!page.equals("_default")) {
                Set<String> known = new TreeSet<>(elements(page));
                known.addAll(UNSEEN.getOrDefault(page, Set.of()));
                Set<String> mentioned = layout.symbols().values().stream().flatMap(List::stream)
                        .collect(Collectors.toCollection(TreeSet::new));
                mentioned.addAll(layout.hidden());
                mentioned.removeAll(known);
                assertEquals(Set.of(), mentioned, "chest/" + page);
            }
        }
        for (String page : index("dialog")) {
            ConfigurationNode node = load("ui/dialog/" + page + ".yml");
            ConfigFiles.fill(node, load("ui/dialog/_default.yml"));
            DialogLayout layout = DialogLayout.load(page, node);
            if (!page.equals("_default")) {
                Set<String> hidden = new TreeSet<>(layout.hidden());
                hidden.removeAll(elements(page));
                assertEquals(Set.of(), hidden, "dialog/" + page);
            }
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
            ChestLayout layout = layouts.getOrDefault(id, layouts.get("_default"));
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
                char symbol = layout.rows().get(slot.getKey() / 9).charAt(slot.getKey() % 9);
                assertTrue(symbol != ChestLayout.BORDER && symbol != ChestLayout.CORNER || !(slot.getValue() instanceof ChestArrangement.Slot.Of),
                        id + " 的按钮占用了边框: " + shown);
            }
        }));
    }
}
