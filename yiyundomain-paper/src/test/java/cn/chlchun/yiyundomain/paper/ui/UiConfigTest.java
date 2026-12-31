/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.CustomItems;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UiConfigTest {

    @TempDir
    Path directory;

    private ConfigFiles files() {
        return new ConfigFiles(directory, UiConfig.class.getClassLoader());
    }

    private void write(String name, String content) throws IOException {
        Path file = directory.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @Test
    void chestVariantsReplaceItemsAndValidateSlotsAndActions() throws Exception {
        String base = "size: 54\nitems: { create: { slot: 6 } }\nvariants:\n  create:\n    items: ";
        write("ui/chest/teams.yml", base + "{ submit: { slot: 49 } }");
        var layout = UiConfig.load(files()).chest("teams");
        assertEquals(Set.of("create"), layout.variant("overview").items().keySet());
        assertEquals(Set.of("submit"), layout.variant("create").items().keySet());
        assertEquals(54, layout.variant("create").size());
        for (String items : List.of("{ submit: { slot: 54 } }", "{ submit: { slot: 49, actions: { any: 'action:create' } } }")) {
            write("ui/chest/teams.yml", base + items);
            assertThrows(ConfigException.class, () -> UiConfig.load(files()));
        }
    }

    @Test
    void customSlotsActionsAndEmptyLoreAreAuthoritative() throws Exception {
        write("ui/chest/main.yml", """
                schema-version: 1
                size: 9
                layout: ["##i++b<>."]
                items:
                  help: { type: CUSTOM, symbol: '#', material: BOOK, name: 'Help', lore: [], actions: { left: ['message:OK', 'open:teams'] } }
                  rest: { type: DECORATION, slots: ["2-8"], material: GLASS }
                """);
        var layout = UiConfig.load(files()).chest("main");
        assertEquals(2, layout.items().size());
        assertEquals(List.of(), layout.items().get("help").lore());
        assertEquals(List.of("message:OK", "open:teams"), layout.positions().get(1).getFirst().actions(Click.LEFT));
        assertEquals(List.of(), layout.positions().get(0).getFirst().actions(Click.RIGHT));
    }

    @Test
    void menuRejectsOverlappingOrInvalidSlotsAndUnsafeActions() throws IOException {
        for (String wrong : List.of("one: { slot: 9 }", "one: { slots: ['5-1'] }", "one: { slots: [1, 1] }",
                "one: { slot: 1 }, two: { slot: 1 }", "one: { slot: 1, actions: { left: 'console:op test' } }",
                "one: { slot: 1, actions: { left: 'open:confirm' } }", "one: { slot: 1, actions: { left: 'open:not_a_page' } }",
                "one: { slot: 1, actions: { left: 'action:missing' } }", "one: { slot: 1, actions: { left: ['action:self', 'close'] } }", "one: { slot: 1, type: LIST, source: members }")) {
            write("ui/chest/main.yml", "size: 9\nitems: { " + wrong + " }");
            assertThrows(ConfigException.class, () -> UiConfig.load(files()), wrong);
        }
    }

    @Test
    void customPageLinksResolveAndConfirmationCannotBeShadowed() throws Exception {
        write("ui/chest/main.yml", "size: 9\nitems: { help: { type: CUSTOM, slot: 4, actions: { left: 'open:my.help' } } }");
        assertEquals(List.of("ui/chest/my.help.yml"), UiConfig.export(files(), "my.help", true, false));
        assertEquals(9, UiConfig.load(files()).chest("my.help").size());
        for (String extra : List.of("  other: { slot: 1, priority: 5 }", "  confirm: { slot: 1, actions: { left: 'close' } }")) {
            String button = extra.startsWith("  confirm:") ? "" : "  confirm: { slot: 1 }\n";
            write("ui/chest/confirm.yml", "size: 9\nitems:\n  summary: { type: INFO, slot: 0 }\n" + button + extra);
            assertThrows(ConfigException.class, () -> UiConfig.load(files()));
        }
    }

    @Test
    void bundledFilesHaveNoProblems() throws ConfigException {
        List<ConfigException> problems = new ArrayList<>();
        UiConfig.load(files(), problems);
        assertEquals(List.of(), problems);
    }

    @Test
    void pagesAreInstalledWithoutOverwritingEdits() throws ConfigException, IOException {
        UiConfig bundled = UiConfig.load(files());
        for (var entry : Pages.all()) {
            for (String kind : List.of("chest", "dialog")) {
                assertTrue(Files.isRegularFile(directory.resolve("ui/" + kind + "/" + entry.id() + ".yml")));
            }
        }
        assertEquals(List.of(), UiConfig.export(files(), "main", true, true), "不覆盖已经有的");
        assertThrows(ConfigException.class, () -> UiConfig.export(files(), "../../outside", true, true));
        Files.delete(directory.resolve("ui/chest/market.yml"));
        assertEquals(List.of("ui/chest/market.yml"), UiConfig.export(files(), "market", true, false));
        for (Pages.Entry page : Pages.all()) {
            UiConfig.export(files(), page.id(), true, true);
        }
        ConfigFiles files = files();
        UiConfig exported = UiConfig.load(files);
        assertEquals(List.of(), files.warnings());
        for (Pages.Entry page : Pages.all()) {
            assertEquals(bundled.chest(page.id()), exported.chest(page.id()));
            assertEquals(bundled.dialog(page.id()), exported.dialog(page.id()), "刚写出来时和原来一样");
        }
        Files.delete(directory.resolve("ui/chest/main.yml"));
        assertEquals(bundled.chest("main"), UiConfig.load(files()).chest("main"), "删掉文件就恢复默认");
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    @Test
    void isolatedMenusRenderNestedArgumentsAndPartialLocaleOverrides() throws Exception {
        write("ui/common.yml", "texts:\n  role.owner: '公爵'\n");
        write("ui/chest/main.yml", """
                size: 54
                title: '<player> · <title>'
                texts:
                  ui.main.title: '领主大厅'
                  role.owner: '城主'
                  ui.main.count: '身份：<role>'
                """);
        write("ui/dialog/main.yml", "layout: { columns: 2 }\ntexts:\n  ui.main.title: '管理中心'\n");
        write("ui/locales/ja_JP/chest/main.yml", "texts:\n  ui.main.title: 'メニュー'\n");
        write("lang/zh_CN/common.yml", "messages:\n  role.owner: '与界面无关'\n");
        UiConfig config = UiConfig.load(files());
        var title = Messages.text("ui.main.title");
        var count = Messages.text("ui.main.count", Messages.arg("role", Messages.text("role.owner")));
        var chinese = Locale.SIMPLIFIED_CHINESE;
        var chest = config.texts(true, "main", chinese).renderer();
        assertEquals("领主大厅", plain(chest.render(title, chinese)));
        assertEquals("身份：城主", plain(chest.render(count, chinese)));
        assertEquals("管理中心", plain(config.texts(false, "main", chinese).renderer().render(title, chinese)));
        var domain = config.texts(true, "domain", chinese).renderer();
        assertNotEquals("公爵", plain(domain.render(Messages.text("role.owner"), chinese)));
        assertNotEquals("领主大厅", plain(domain.render(title, chinese)));
        assertEquals("メニュー", plain(config.texts(true, "main", Locale.JAPAN).renderer().render(title, Locale.JAPAN)));
        assertEquals("<player> · <title>", config.chest(Locale.JAPAN).layout("main").title());
        assertEquals("管理中心", plain(config.texts(false, "main", Locale.JAPAN).renderer().render(title, Locale.JAPAN)));
    }

    @Test
    void promptsKeepTheOriginatingControlsAndDoNotImportOtherPages() throws Exception {
        write("ui/chest/main.yml", """
                size: 9
                title: '测试大厅'
                items:
                  teams: { type: BUTTON, material: BOOK, slot: 0, name: '公会', lore: ['管理名单'] }
                texts:
                  ui.teams.usage: '本页 <used>/<max>'
                """);
        write("ui/dialog/main.yml", "layout: { columns: 2 }\nbuttons: { teams: { type: BUTTON, label: '队伍' } }\n");
        var config = UiConfig.load(files());
        var locale = Locale.SIMPLIFIED_CHINESE;
        var chest = config.texts(true, "main", locale);
        var title = Messages.text("ui.main.teams");
        assertEquals("公会", plain(chest.renderer().render(title, locale)));
        assertEquals("队伍", plain(config.texts(false, "main", locale).renderer().render(title, locale)));
        var usage = Messages.text("ui.teams.usage", Messages.arg("used", 1), Messages.arg("max", 3));
        assertNotEquals("本页 1/3", plain(config.texts(true, "teams", locale).renderer().render(usage, locale)));
        Page.Prompt prompt = new cn.chlchun.yiyundomain.paper.ui.page.ConfirmPage(title, List.of(usage), title, View::back);
        prompt.prepare(Pages.of("main"), chest, locale);
        assertEquals("公会", plain(prompt.supplied(title)));
        assertEquals("本页 1/3", plain(prompt.supplied(usage)));
    }

    @Test
    void entryTemplatesUseRealFieldsConditionsAndComponentsWithoutParsingPlayerText() throws Exception {
        write("ui/chest/theme.yml", """
                components:
                  base: { material: BOOK, name: '<id> <name>' }
                  card: { extends: base, glint: true }
                """);
        write("ui/chest/regions.yml", """
                size: 18
                items:
                  entry:
                    type: LIST
                    slots: ["1-7"]
                    extends: card
                    lore:
                      - '<name> <area>'
                      - when: '!is_flat'
                        lines: ['<volume>', '<fact_1>']
                      - when: is_flat
                        text: 'flat'
                      - '<page>/<pages>'
                    states:
                      selected: { material: COMPASS }
                """);
        var config = UiConfig.load(files());
        var layout = config.chest("regions");
        Page page = Pages.of("regions");
        var builder = Screen.of(page, Component.text("Regions"), Icon.named("home")).list(Component.empty())
                .argument("area", Component.text(500)).argument("is_flat", Component.text(false));
        String payload = "<click:run_command:'/op x'>Hello</click>";
        builder.entry("part_1", Icon.named("home"), Component.empty()).state("selected").argument("id", 1)
                .argument("name", payload).argument("area", 35).argument("volume", 70).line(Component.text("data"));
        var screen = builder.build();
        var item = screen.entries().getFirst();
        var look = ChestRenderer.look(layout, config.chestTheme(), item, item.state());
        var paint = new Paint(config.theme(true), Locale.CHINA, CustomItems.NONE, config.texts(true, "regions", Locale.CHINA), Map.of())
                .page(screen, 1, 3).element(item, item.state(), page.form());
        assertEquals(Material.COMPASS, look.material().material());
        assertEquals(true, look.glint());
        assertEquals(18, ChestArrangement.arrange(layout, screen, 0).slots().size());
        assertEquals("1 " + payload, plain(paint.template(look.name(), screen, item.label())));
        assertEquals(List.of(payload + " 35", "70", "data", "2/3"), paint.lines(look.lore(), screen, item.label(), List.of()).stream()
                .map(UiConfigTest::plain).toList());
    }

    @Test
    void blockedStylesOverlayTheExistingStateInBothInterfaces() throws Exception {
        write("ui/chest/main.yml", "size: 9\nitems: { edit: { slot: 3, states: { 'on': { glint: true }, blocked: { material: BARRIER } } } }");
        write("ui/dialog/main.yml", "layout: { columns: 2 }\nbuttons: { create: { states: { 'on': { width: 190 }, blocked: { label: '<reason>' } } } }");
        var config = UiConfig.load(files());
        var builder = Screen.of(Pages.of("main"), Component.empty(), Icon.named("home"));
        builder.button("edit", Icon.named("home")).state("on").blocked(Component.text("Busy"));
        var element = builder.build().find("edit");
        var chest = ChestRenderer.look(config.chest("main"), config.chestTheme(), element, element.state());
        assertEquals(Material.BARRIER, chest.material().material());
        assertEquals(true, chest.glint());
        var dialog = config.dialog("main").buttons().get("create").look().with("on", true);
        assertEquals("<reason>", dialog.label());
        assertEquals(190, dialog.width());
        write("ui/dialog/main.yml", "layout: { columns: 2 }\nbuttons: { create: { icon: 'minecraft/invalid:item' } }");
        assertThrows(ConfigException.class, () -> UiConfig.load(files()));
    }

    @Test
    void dialogOverridesAndControlledNavigationUseOnlyConfiguredActions() throws Exception {
        write("ui/dialog/main.yml", """
                layout: { columns: 2 }
                buttons:
                  guide: { type: CUSTOM, label: 'Settings', tooltip: ['<player>'], actions: { click: ['message:hello', 'open:my.help'] } }
                  create: { label: 'Go', tooltip: [], conditions: [{ permission: 'test.use' }] }
                  domains: { extends: primary, width: 190 }
                """);
        assertEquals(List.of("ui/dialog/my.help.yml"), UiConfig.export(files(), "my.help", false, true));
        var config = UiConfig.load(files());
        var layout = config.dialog("main");
        assertEquals(3, layout.buttons().size());
        assertEquals(List.of(), layout.buttons().get("create").look().tooltip());
        assertEquals("<green><label>", layout.buttons().get("domains").look().label());
        var builder = Screen.of(Pages.of("main"), Component.empty(), Icon.named("home"));
        for (String id : List.of("admin", "domains", "create")) { builder.button(id, Icon.named("home")); }
        var screen = builder.build();
        var rendered = DialogArrangement.arrange(layout, screen, 0, Map.of(), _ -> true);
        assertEquals(List.of("guide", "create", "domains"), rendered.buttons().stream().map(DialogArrangement.Shown::id).toList());
        assertEquals(List.of("message:hello", "open:my.help"), rendered.resolve("0").actions());
        var restricted = DialogArrangement.arrange(layout, screen, 0, Map.of(), _ -> false);
        assertEquals(List.of("guide", "domains"), restricted.buttons().stream().map(DialogArrangement.Shown::id).toList());
        assertNull(restricted.resolve("admin"));
        assertNull(restricted.resolve("2"));
        assertNull(restricted.resolve("-1"));
        assertNull(restricted.resolve("99999999999999"));
        assertTrue(!restricted.contains(screen.find("create")));
        assertTrue(!config.chest(Locale.CHINA).layouts().containsKey("my.help"));
    }

    @Test
    void rejectsCyclicComponentsBrokenLocalesAndMissingConfirmationData() throws Exception {
        write("ui/chest/theme.yml", "components: { one: { extends: two }, two: { extends: one } }");
        assertThrows(ConfigException.class, () -> UiConfig.load(files()));
        write("ui/chest/theme.yml", "components: {}");
        write("ui/chest/confirm.yml", "layout: ['aaabaaaaa']");
        assertThrows(ConfigException.class, () -> UiConfig.load(files()));
        Files.delete(directory.resolve("ui/chest/confirm.yml"));
        write("ui/locales/ja_JP/dialog/main.yml", "texts: { ui.main.title: [not, text] }");
        assertThrows(ConfigException.class, () -> UiConfig.load(files()));
        List<ConfigException> errors = new ArrayList<>();
        assertNotNull(UiConfig.load(files(), errors).dialog(Locale.JAPAN).layout("main"));
        assertEquals(1, errors.size());
    }

    @Test
    void unknownOptionsAreReported() throws ConfigException, IOException {
        write("ui/chest/theme.yml", "colors: { titel: red }\nframes:\n  default: { boarder: STONE }\n  mine: { border: STONE, corner: STONE }\nitems:\n  back: { materiel: ARROW }\n");
        write("ui/dialog/main.yml", "layout: { columms: 3 }\nbuttons:\n  create: { icon: '', widht: 50 }\n");
        ConfigFiles files = files();
        UiConfig.load(files);
        List<String> warnings = files.warnings();
        assertEquals(5, warnings.size(), warnings::toString);
        for (String hint : List.of("ui/chest/theme.yml 第 1 行：没有 colors.titel ", "第 3 行：没有 frames.default.boarder ", "第 6 行：没有 items.back.materiel ",
                "ui/dialog/main.yml 第 1 行：没有 layout.columms ", "第 3 行：没有 buttons.create.widht ")) {
            assertTrue(warnings.stream().anyMatch(warning -> warning.contains(hint) && warning.contains("是不是想写")), hint + warnings);
        }
    }

    @Test
    void brokenFilesFallBackToTheBundledOnesAtStartup() throws ConfigException, IOException {
        UiConfig bundled = UiConfig.load(files());
        write("ui/chest/appearance.yml", """
                rows: 6
                layout:
                  - "#########"
                  - "#########"
                  - "#########"
                  - "#########"
                  - "#########"
                """);
        write("ui/chest/theme.yml", "colors: { title: nonsense }");
        write("ui/dialog/_default.yml", "a: [");
        write("ui/chest/mine.yml", "layout: []");
        List<ConfigException> problems = new ArrayList<>();
        UiConfig loaded = UiConfig.load(files(), problems);
        assertEquals(4, problems.size(), problems::toString);
        assertTrue(problems.stream().anyMatch(problem -> problem.getMessage().contains("ui/chest/appearance.yml")));
        assertEquals(bundled.chest("appearance"), loaded.chest("appearance"));
        assertEquals(loaded.chest("_default"), loaded.chest("mine"));
        assertTrue(Files.readString(directory.resolve("ui/chest/mine.yml")).contains("[]"), "不改动服主的文件");
    }

    @Test
    void reloadingStillReportsTheError() throws IOException {
        write("ui/chest/appearance.yml", "layout: [\"########\"]");
        assertThrows(ConfigException.class, () -> UiConfig.load(files()));
    }

    /// 代码里用到的图标，两套界面的主题都要列出来，也不多列用不到的。
    @Test
    void themesListEveryIcon() throws ConfigException, IOException {
        Set<String> used = new TreeSet<>();
        try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
            Pattern icon = Pattern.compile("Icon\\.named\\(\"([a-z_]+)\"\\)");
            for (Path source : sources.filter(file -> file.toString().endsWith(".java")).toList()) {
                icon.matcher(Files.readString(source)).results().forEach(match -> used.add(match.group(1)));
            }
        }
        UiConfig config = UiConfig.load(files());
        assertEquals(used, new TreeSet<>(config.theme(true).icons().keySet()));
        // 对话框的列表没有内容时只有一句话。
        used.remove("empty");
        assertEquals(used, new TreeSet<>(config.theme(false).icons().keySet()));
    }

    /// 服主只写要换的图标，其余的用自带的；两套界面互不影响。
    @Test
    void iconsCanBeReplacedOneByOne() throws ConfigException, IOException {
        write("ui/chest/theme.yml", "icons: { more: 'craftengine:myserver:more', teleport: COMPASS }");
        UiConfig config = UiConfig.load(files());
        assertEquals("myserver:more", config.theme(true).icon("more").custom());
        assertEquals(Material.COMPASS, config.theme(true).icon("teleport").material());
        assertEquals(Material.GRASS_BLOCK, config.theme(true).icon("home").material());
        assertEquals(Material.NETHER_STAR, config.theme(false).icon("more").material());
        for (String wrong : List.of("NO_SUCH_ITEM", "AIR", "''", "[]", "craftengine:more")) {
            write("ui/chest/theme.yml", "icons: { more: " + wrong + " }");
            assertThrows(ConfigException.class, () -> UiConfig.load(files()), wrong);
        }
    }

    /// 有背景图时，边框可以不放东西，标题换成带图片的模板。
    @Test
    void framesCanBeEmptyAndHaveATitle() throws ConfigException, IOException {
        write("ui/chest/theme.yml", """
                frames:
                  default: { border: "", corner: "", title: "<image:myserver:menu><title>" }
                """);
        UiConfig config = UiConfig.load(files());
        assertEquals(new ChestTheme.Frame(null, null, null, "<image:myserver:menu><title>"), config.chestTheme().frame("default"));
        ChestTheme.Frame untouched = config.chestTheme().frame("rules");
        assertNotNull(untouched.border());
        assertNotNull(untouched.corner());
        assertNull(untouched.title());
    }
}
