package cn.chlchun.yiyundomain.paper.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Set;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MessagePacksTest {
    @TempDir Path directory;

    private ConfigFiles files() { return new ConfigFiles(directory, getClass().getClassLoader()); }

    @Test
    void repeatedReloadsKeepOneLiveTranslationSourceUntilUnload() throws Exception {
        var messages = new Messages(getClass().getClassLoader(), directory);
        try {
            messages.load(Locale.CHINA);
            messages.load(Locale.CHINA);
            assertEquals("刚刚", plain("time.now", Locale.CHINA));
            assertEquals("just now", plain("time.now", Locale.US));
            Path common = directory.resolve("lang/en_US/common.yml");
            Files.writeString(common, "\nunknown-option: true\n", StandardOpenOption.APPEND);
            var config = files();
            messages.apply(Messages.prepare(Locale.CHINA, config, null));
            assertFalse(config.warnings().isEmpty());
            var warning = Messages.text("admin.reloaded_warnings", Messages.arg("count", 1), Messages.arg("list", "unknown-option"));
            String rendered = PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(warning, Locale.US));
            assertTrue(rendered.contains("Configuration reloaded"));
            assertTrue(rendered.contains("unknown-option"));
            Files.writeString(common, Files.readString(common).replace("just now", "right now"));
            messages.load(Locale.US);
            messages.load(Locale.US);
            assertEquals("right now", plain("time.now", Locale.JAPAN));
            assertEquals("刚刚", plain("time.now", Locale.CHINA));
            messages.unload();
            assertEquals("yiyundomain.time.now", plain("time.now", Locale.US));
            messages.load(Locale.US);
            assertEquals("right now", plain("time.now", Locale.US));
        } finally { messages.unload(); }
    }

    @Test
    void upgradesOldNotificationColoursOnceWithoutOverwritingCustomTemplates() throws Exception {
        var files = files();
        String path = "lang/zh_CN/notifications.yml";
        Path notifications = files.ensure(path);
        Files.writeString(notifications, "messages:\n  greeting.paint.own: '<gold><name>'\n");
        assertTrue(files.addNewOptions().stream().anyMatch(change -> change.startsWith(path + "：")));
        String upgraded = Files.readString(notifications);
        assertTrue(upgraded.contains("greeting.paint.own: '<gold><name>'"));
        for (String colour : Set.of("child", "sale", "frozen")) {
            assertTrue(upgraded.contains("greeting.paint." + colour + ":"), colour);
        }
        assertTrue(files.addNewOptions().isEmpty());
        assertEquals(upgraded, Files.readString(notifications));
    }

    @Test
    void overridesAreSafeAndBadReloadKeepsCurrentTranslations() throws Exception {
        var messages = new Messages(getClass().getClassLoader(), directory);
        var file = directory.resolve("lang/ja_JP/common.yml");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "messages:\n  prefix: '日本語'\n");
        try {
            messages.load(Locale.CHINA);
            assertTrue(messages.languages().contains("ja_JP"));
            assertTrue(Files.exists(directory.resolve("lang/en_US/domain.yml")));
            assertFalse(messages.snapshot().entries(Locale.US).containsKey("ui.main.title"));
            assertEquals("日本語", plain("prefix", Locale.JAPAN));
            assertEquals("刚刚", plain("time.now", Locale.JAPAN));
            Files.writeString(file, "messages:\n  prefix: a\n  prefix: b\n");
            assertThrows(IOException.class, () -> messages.load(Locale.CHINA));
            assertEquals("日本語", plain("prefix", Locale.JAPAN));
        } finally { messages.unload(); }
    }

    private static String plain(String key, Locale locale) {
        return PlainTextComponentSerializer.plainText().serialize(GlobalTranslator.render(Messages.text(key), locale));
    }

    @Test
    void variableDiagnosticsIgnoreStyleTagsAndExplicitMoneyFormats() throws Exception {
        var files = files();
        var file = files.ensure("lang/zh_CN/common.yml");
        Files.writeString(file, "messages:\n  format.money: '<gold><amount>'\n  list.header: '<green><player> <coutn>'\n");
        Messages.prepare(Locale.CHINA, files, null);
        assertEquals(1, files.warnings().size());
        assertTrue(files.warnings().getFirst().contains("coutn"));
    }

    @Test
    void routesInheritAndOverrideByMessage() throws Exception {
        Path file = directory.resolve("config.yml");
        Files.writeString(file, "presentation:\n" + """
                groups:
                  wand: { channel: actionbar, prefix: false, cooldown-ms: 500 }
                messages:
                  wand.given: { channels: [chat, title], cooldown-ms: 0 }
                """.indent(2));
        var routes = Presentation.load(files());
        assertEquals(Set.of(Presentation.Channel.ACTIONBAR), routes.rule("wand.needed").channels());
        assertEquals(500, routes.rule("wand.needed").cooldown());
        assertEquals(Set.of(Presentation.Channel.CHAT, Presentation.Channel.TITLE), routes.rule("wand.given").channels());
        assertEquals(false, routes.rule("wand.given").prefix());
        assertEquals(0, routes.rule("wand.given").cooldown());
        for (var invalid : java.util.List.of("messages: { denied: { channel: unknown } }", "groups: []",
                "defaults: { enabled: bogus }", "defaults: { channel: native, channels: [chat] }",
                "messages:\n  denied: { channel: chat }\n  denied: { channel: title }")) {
            Files.writeString(file, "presentation:\n" + invalid.indent(2));
            assertThrows(ConfigException.class, () -> Presentation.load(files()), invalid);
        }
        Files.writeString(file, "presentation:\n  defaults: { channels: [title, chat] }");
        assertEquals(routes.rule("wand.given").channels(), Presentation.load(files()).rule("any").channels());
    }

    @Test
    void upgradeKeepsCustomMessagesAndComments() throws Exception {
        Path path = directory.resolve("lang/zh_CN/common.yml");
        Files.createDirectories(path.getParent());
        Files.writeString(path, "schema-version: 1\nmessages:\n  prefix: '领地' # keep\n");
        files().upgrade(true).apply();
        assertTrue(Files.readString(path).contains("prefix: '领地' # keep"));
        assertTrue(Files.readString(path).contains("time.now:"));
        assertTrue(files().upgrade(true).summary().isEmpty());
    }
}
