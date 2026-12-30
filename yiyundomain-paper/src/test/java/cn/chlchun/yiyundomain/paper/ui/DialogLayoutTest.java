package cn.chlchun.yiyundomain.paper.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.CustomItems;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.spongepowered.configurate.ConfigurationNode;

class DialogLayoutTest {
    @TempDir Path directory;
    private final DialogTheme theme = new DialogTheme(new Theme(Map.of(), Map.of(), 1, Map.of(), Map.of()), Map.of());

    private DialogLayout parse(String id, String text) throws ConfigException {
        var files = new ConfigFiles(directory, getClass().getClassLoader());
        var node = ConfigFiles.parse(id, text);
        ConfigurationNode components = ConfigFiles.parse(id, "card: { label: '<label>', width: 140 }");
        var layout = DialogLayout.load(id, node, components);
        DialogContract.of(files, id).validate(id, node, layout, Set.of("main", "confirm", "access"), theme);
        return layout;
    }

    @Test
    void rejectsLegacyPagesBadFieldsAndAmbiguousOrUnsafeCallbacks() {
        for (String invalid : List.of("first: [create]", "hidden: [create]", "extras: { extra_btn: none }", "layout: { columns: 0 }",
                "buttons: { typo: {} }", "buttons: { create: { extends: missing } }", "buttons: { create: { icon: '@no_such_icon' } }",
                "buttons: { create: { type: TYPO } }", "buttons: { create: { conditions: [ { permission: 'op me' } ] } }",
                "buttons: { create: { actions: { click: 'open:confirm' } } }", "buttons: { create: { actions: { click: 'open:missing' } } }",
                "buttons: { create: { actions: { click: 'action:admin' } } }", "buttons: { create: { actions: { click: 'console:op' } } }",
                "buttons: { create: { actions: { right: 'refresh' } } }", "buttons: { create: { actions: { click: ['close', 'refresh'] } } }",
                "buttons: { extra: { type: CUSTOM, label: 'No action' } }", "inputs: { amount: { type: TEXT } }",
                "body: [{ type: ITEM }]", "body: [{ type: SCRIPT }]", "variants: { typo: { title: test } }")) {
            assertThrows(ConfigException.class, () -> parse("main", invalid), invalid);
        }
        assertThrows(ConfigException.class, () -> parse("join", "inputs: {}"));
        assertThrows(ConfigException.class, () -> parse("join", "inputs: { message: { type: TOGGLE } }"));
        assertThrows(ConfigException.class, () -> parse("join", "inputs: { message: { type: MULTILINE, rows: -1 } }"));
    }

    @Test
    void requiresActualSummaryAndUnconditionalConfirmation() throws Exception {
        String confirm = "buttons: { confirm: { actions: { click: 'action:self' } } }";
        for (String body : List.of("[]", "[{type: TEXT, text: '<info>'}]", "[{type: INFO, visible-when: is_admin}]",
                "[{type: INFO, lines: []}]", "[{type: INFO, lines: [{when: is_owner, text: '<info>'}]}]")) {
            assertThrows(ConfigException.class, () -> parse("confirm", "body: " + body + "\n" + confirm));
        }
        String body = "body: [{type: INFO, lines: ['<info>']}]\n";
        for (String buttons : List.of("{}", "{confirm: { visible-when: can_manage }}", "{ confirm: { actions: { click: 'close' } } }")) {
            assertThrows(ConfigException.class, () -> parse("confirm", body + "buttons: " + buttons));
        }
        assertNotNull(parse("confirm", body + confirm));
    }

    @Test
    void variantsInheritPresentationButExplicitSectionsReplaceTheirContents() throws Exception {
        var layout = parse("access", """
                layout: { columns: 3, button-width: 112 }
                buttons:
                  grant: { extends: card }
                  auto: { visible-when: '!blocked' }
                variants:
                  domain:
                    layout: { columns: 1 }
                    buttons:
                      groups: { label: 'Groups' }
                """);
        assertEquals(3, layout.columns());
        assertEquals(140, layout.buttons().get("grant").look().width());
        var domain = layout.variant("domain");
        assertEquals(1, domain.columns());
        assertEquals(112, domain.buttonWidth());
        assertEquals(Set.of("groups"), domain.buttons().keySet());
        var screen = Screen.of(Pages.of("access"), Component.empty(), Icon.named("home"));
        screen.button("auto", Icon.named("home")).blocked(Component.text("Locked"));
        assertTrue(DialogArrangement.arrange(layout, screen.build(), 0, Map.of(), _ -> true).buttons().isEmpty());
    }

    @Test
    void listBuildsOnlyVisiblePageAndBindsOnlyShownActions() throws Exception {
        var layout = parse("members", """
                inputs:
                  query: { type: TEXT, read-only: true }
                buttons:
                  roles: { position: AFTER_LIST }
                  search: { position: BEFORE_LIST }
                list:
                  page-size: 2
                  entry: { extends: card, tooltip: [] }
                  templates:
                    'member_*': { label: 'prefix' }
                    member_2: { label: 'exact' }
                navigation: { next: {}, previous: {} }
                """);
        var screen = Screen.of(Pages.of("members"), Component.empty(), Icon.named("home"));
        screen.input("query", Icon.named("search"), "", 32);
        screen.button("roles", Icon.named("roles"));
        screen.button("search", Icon.named("search"));
        var built = new AtomicInteger();
        screen.rows(IntStream.range(0, 10000).boxed().toList(), (row, index) -> {
            built.incrementAndGet();
            row.entry("member_" + index, Icon.named("members"), Component.text(index)).on((view, _) -> view.refresh());
        });
        var sample = screen.build();
        var page = DialogArrangement.arrange(layout, sample, 1, Map.of(), _ -> false);
        assertEquals(5000, page.pages());
        assertEquals(2, built.get());
        assertEquals(List.of("search", "member_2", "member_3", "roles", "@next", "@previous"), page.buttons().stream().map(DialogArrangement.Shown::id).toList());
        assertEquals("exact", page.resolve("1").look().label());
        assertEquals("prefix", page.resolve("2").look().label());
        assertEquals(140, page.resolve("2").look().width());
        assertEquals(List.of(), page.resolve("1").look().tooltip());
        assertFalse(DialogArrangement.editable(layout.inputs().get("query"), page.fields().getFirst()));
        assertNull(page.resolve("member_0"));
        assertNull(page.resolve("01"));
        assertFalse(page.contains(sample.entries().getFirst()));
    }

    @Test
    void tooltipSectionsDoNotParseDynamicPlayerTextAndCanBeEmpty() throws Exception {
        var builder = Screen.of(Pages.of("main"), Component.empty(), Icon.named("home"));
        var payload = "<red>literal</red>";
        builder.button("create", Icon.named("home")).about(Component.text("A")).line(Component.text(payload)).hint(Component.text("H"))
                .blocked(Component.text("Locked"));
        var screen = builder.build();
        var button = (Element.Button) screen.find("create");
        var paint = new Paint(theme.base(), Locale.ROOT, CustomItems.NONE, new UiTexts(Map.of()), Map.of()).element(button, "", new Form());
        var layout = parse("main", """
                buttons:
                  create:
                    tooltip: ['<hints>', '<facts>', '<about>', { when: blocked, text: '<reason>' }]
                """);
        var lines = paint.tooltip(layout.buttons().get("create").look().tooltip(), screen, button, button.label());
        assertEquals(List.of("H", payload, "A", "Locked"), lines.stream().map(PlainTextComponentSerializer.plainText()::serialize).toList());
        assertTrue(paint.tooltip(List.of(), screen, button, button.label()).isEmpty());
    }

    @Test
    void searchInitialValueRefreshesOnceAndDoesNotOverrideClearing() throws Exception {
        var layout = parse("members", """
                inputs: { query: { type: TEXT, initial: 'Alex' } }
                list: { entry: { label: '<label>' } }
                navigation: { previous: {}, next: {} }
                """);
        var page = Pages.of("members");
        var builder = Screen.of(page, Component.empty(), Icon.named("members"));
        builder.input("query", Icon.named("search"), "", 32);
        var screen = builder.build();
        assertTrue(layout.initialize(screen, page.form()));
        assertEquals("Alex", page.form().text("query"));
        page.form().set("query", "");
        assertFalse(layout.initialize(screen, page.form()));
        assertEquals("", page.form().text("query"));
    }

    @Test
    void unknownLayoutPlaceholdersReportTheirPathButNotMiniMessageTags() throws Exception {
        var files = new ConfigFiles(directory, getClass().getClassLoader());
        var node = ConfigFiles.parse("main", "buttons: { create: { label: '<gold><plaeyr> <player> <fact_1>' } }");
        UiTemplates.check(files, "main", node);
        assertEquals(1, files.warnings().size());
        assertTrue(files.warnings().getFirst().contains("buttons.create.label"));
        assertTrue(files.warnings().getFirst().contains("plaeyr"));
    }

    @Test
    void formSuggestionsAreValidatedOnceAndInvalidOptionsFailClosed() {
        var page = Pages.of("grant");
        var builder = Screen.of(page, Component.empty(), Icon.named("time"));
        builder.number("minutes", Icon.named("time"), 30, 1, 43200, 1);
        builder.choice("role", Icon.named("roles"), "builder", List.of(new Input.Option("builder", Component.text("Builder"))));
        var screen = builder.build();
        var minutes = (Element.Field) screen.find("minutes");
        var form = page.form();
        form.initial(minutes, "43201");
        assertEquals(30, form.number("minutes"));
        assertNull(form.accept(minutes, "45"));
        form.initial(minutes, "60");
        assertEquals(45, form.number("minutes"));
        assertNotNull(form.accept((Element.Field) screen.find("role"), "admin"));
        assertEquals("builder", form.text("role"));
    }
}
