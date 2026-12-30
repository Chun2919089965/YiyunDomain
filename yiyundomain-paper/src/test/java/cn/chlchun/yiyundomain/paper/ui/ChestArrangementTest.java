/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

class ChestArrangementTest {

    private static final class TestPage extends Page {
        @Override
        public String id() {
            return "main";
        }

        @Override
        public Screen render(View view) {
            throw new UnsupportedOperationException();
        }
    }

    private static Screen screen(int entries, String... buttons) {
        Screen.Builder screen = Screen.of(new TestPage(), Component.empty(), Icon.of("minecraft:stone"));
        for (String button : buttons) {
            screen.button(button, Icon.of("minecraft:stone"));
        }
        if (entries >= 0) {
            screen.list(Component.text("empty"));
            for (int i = 0; i < entries; i++) {
                screen.entry("e" + i, Icon.of("minecraft:stone"), Component.empty());
            }
        }
        return screen.build();
    }

    private static ChestLayout.Placement item(String id, ChestLayout.Type type) {
        return new ChestLayout.Placement(id, type, id, 0, UiCondition.ALWAYS, Map.of());
    }

    @Test
    void fixedSlotsNeverRecenterOrStealFreeSpace() {
        var layout = new ChestLayout("default", 18, null, Set.of(), Map.of(), Map.of(
                10, List.of(item("first", ChestLayout.Type.BUTTON)), 11, List.of(item("missing", ChestLayout.Type.BUTTON)),
                16, List.of(item("last", ChestLayout.Type.BUTTON))), List.of());
        var arranged = ChestArrangement.arrange(layout, screen(-1, "first", "last", "other"), 0);
        assertEquals(18, arranged.slots().size());
        assertEquals("first", ((ChestArrangement.Slot.Of) arranged.slots().get(10)).element().id());
        assertEquals("last", ((ChestArrangement.Slot.Of) arranged.slots().get(16)).element().id());
        assertEquals(new ChestArrangement.Slot.Inner(), arranged.slots().get(11));
        assertEquals(2, arranged.controls().size());
    }

    @Test
    void paginationKeepsConfiguredOrderAndClampsLastPage() {
        var entry = List.of(item("entries", ChestLayout.Type.LIST));
        var layout = new ChestLayout("default", 9, null, Set.of(), Map.of(), Map.of(5, entry, 1, entry,
                8, List.of(item("next", ChestLayout.Type.NEXT))), List.of(5, 1));
        var first = ChestArrangement.arrange(layout, screen(3), 0);
        var last = ChestArrangement.arrange(layout, screen(3), 9);
        assertEquals(2, first.pages());
        assertEquals(new ChestArrangement.Slot.Turn(1), first.slots().get(8));
        assertEquals("e0", ((ChestArrangement.Slot.Of) first.slots().get(5)).element().id());
        assertEquals("e2", ((ChestArrangement.Slot.Of) last.slots().get(5)).element().id());
        assertEquals(new ChestArrangement.Slot.Inner(), last.slots().get(1));
        assertEquals(1, last.page());
        assertEquals(new ChestArrangement.Slot.NoEntries(), ChestArrangement.arrange(layout, screen(0), 0).slots().get(5));
    }
}
