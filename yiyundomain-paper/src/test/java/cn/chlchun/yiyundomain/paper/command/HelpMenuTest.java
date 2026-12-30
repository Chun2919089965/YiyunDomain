package cn.chlchun.yiyundomain.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.command.HelpMenu.Section;
import cn.chlchun.yiyundomain.paper.text.Messages;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HelpMenuTest {
    private static List<ClickEvent> commands(HelpMenu menu, Section section) {
        return menu.lines(section, Component.empty()).stream().map(Component::clickEvent).filter(Objects::nonNull).toList();
    }

    @Test
    void restrictsToolsAndAdminActionsAndNeverRunsSuggestedCommands() {
        var player = new HelpMenu(true, false, false, _ -> false);
        assertTrue(player.lines(Section.ADMIN, Component.empty()).isEmpty());
        var land = commands(player, Section.LAND);
        assertFalse(land.contains(ClickEvent.suggestCommand("/yd create")));
        assertFalse(land.contains(ClickEvent.suggestCommand("/yd wand")));
        assertTrue(land.contains(ClickEvent.suggestCommand("/yd delete ")));
        assertFalse(commands(player, Section.TOOLS).contains(ClickEvent.suggestCommand("/yd tp ")));
        var bypass = new HelpMenu(true, false, true, _ -> false);
        assertEquals(List.of(ClickEvent.suggestCommand("/yd admin bypass ")), commands(bypass, Section.ADMIN));
        var remote = new HelpMenu(true, true, false, _ -> false);
        assertFalse(commands(remote, Section.ADMIN).contains(ClickEvent.suggestCommand("/yd admin reload preview")));
        var console = new HelpMenu(false, true, false, _ -> true);
        assertTrue(commands(console, Section.ADMIN).isEmpty());
        assertFalse(console.visible(Section.LAND));
    }

    @Test
    void bothLanguagesRenderAllTopicsAndPreserveChatActions(@TempDir Path folder) throws Exception {
        var messages = new Messages(getClass().getClassLoader(), folder);
        messages.load(Locale.US);
        try {
            var all = new HelpMenu(true, true, true, _ -> true);
            for (var section : Section.values()) {
                var lines = all.lines(section, Component.text("Hoe"));
                assertTrue(lines.get(1).children().stream().anyMatch(tab -> tab.clickEvent() != null
                        && tab.clickEvent().action() == ClickEvent.Action.RUN_COMMAND));
                for (var locale : List.of(Locale.US, Locale.SIMPLIFIED_CHINESE)) {
                    for (var line : lines) {
                        var rendered = GlobalTranslator.render(line, locale);
                        var plain = PlainTextComponentSerializer.plainText().serialize(rendered);
                        assertFalse(plain.contains("yiyundomain.") || plain.contains("<"), plain);
                        if (line.clickEvent() != null) {
                            assertEquals(ClickEvent.Action.SUGGEST_COMMAND, line.clickEvent().action());
                            assertTrue(plain.contains("/yd"), plain);
                            assertEquals(line.clickEvent(), rendered.clickEvent());
                        }
                    }
                }
            }
        } finally { messages.unload(); }
    }
}
