/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;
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

    private static ChestLayout layout(Map<Character, List<String>> symbols, String... rows) {
        return new ChestLayout(ChestTheme.STANDARD, List.of(rows), symbols, null, Set.of(), Map.of());
    }

    private static final ChestLayout LIST = layout(Map.of(), "+###i###+", "#lllllll#", "#lllllll#", "#lllllll#", "#aaaaaaa#", "+b#<#>##+");

    private static @Nullable Integer slot(ChestArrangement arrangement, String id) {
        return arrangement.slots().entrySet().stream().filter(entry -> entry.getValue() instanceof ChestArrangement.Slot.Of(Element element)
                && element.id().equals(id)).map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /// 元素多少都是 6 行，每一格都有内容。
    @Test
    void theWindowNeverChangesSize() {
        for (int entries : new int[] {-1, 0, 3, 40}) {
            assertEquals(ChestArrangement.SIZE, ChestArrangement.arrange(LIST, screen(entries, "a"), 0).slots().size());
        }
    }

    @Test
    void buttonsAreCentered() {
        ChestArrangement three = ChestArrangement.arrange(LIST, screen(0, "a", "b", "c"), 0);
        assertEquals(List.of(38, 40, 42), List.of(slot(three, "a"), slot(three, "b"), slot(three, "c")));
        // 没有列表的页面把列表的位置也用上，整体居中。
        assertEquals(22, slot(ChestArrangement.arrange(LIST, screen(-1, "a"), 0), "a"));
    }

    /// 同一格可以写几个元素，放第一个有的；没有时在边上补边框，在中间留空。
    @Test
    void aSymbolCanHaveAlternatives() {
        ChestLayout layout = layout(Map.of('x', List.of("x", "y"), 'z', List.of("z")), "+###i###+", "#...x...#", "#.......#", "#.......#",
                "#aaaaaaa#", "+b####z#+");
        assertEquals(13, slot(ChestArrangement.arrange(layout, screen(-1, "y"), 0), "y"));
        ChestArrangement both = ChestArrangement.arrange(layout, screen(-1, "x", "y"), 0);
        assertEquals(13, slot(both, "x"));
        assertEquals(40, slot(both, "y"), "没有选上的不会消失");
        ChestArrangement none = ChestArrangement.arrange(layout, screen(-1), 0);
        assertEquals(new ChestArrangement.Slot.Inner(), none.slots().get(13));
        assertEquals(new ChestArrangement.Slot.Border(), none.slots().get(51));
    }

    /// 缺了按钮的一行重新居中；全都有时按布局写的位置放。
    @Test
    void rowsWithoutSomeButtonsAreCenteredAgain() {
        ChestLayout layout = layout(Map.of('x', List.of("x"), 'y', List.of("y"), 'z', List.of("z")), "+###i###+", "#xy....z#", "#.......#",
                "#.......#", "#.......#", "+b######+");
        assertEquals(List.of(10, 11, 16), Stream.of("x", "y", "z").map(id -> slot(ChestArrangement.arrange(layout, screen(-1, "x", "y", "z"), 0), id)).toList());
        ChestArrangement two = ChestArrangement.arrange(layout, screen(-1, "x", "z"), 0);
        assertEquals(List.of(12, 14), List.of(slot(two, "x"), slot(two, "z")));
        assertEquals(new ChestArrangement.Slot.Inner(), two.slots().get(10));
        assertEquals(13, slot(ChestArrangement.arrange(layout, screen(-1, "y"), 0), "y"));
    }

    @Test
    void longListsArePaged() {
        ChestArrangement first = ChestArrangement.arrange(LIST, screen(22), 0);
        ChestArrangement last = ChestArrangement.arrange(LIST, screen(22), 1);
        assertEquals(2, first.pages());
        assertEquals(new ChestArrangement.Slot.Turn(1), first.slots().get(50));
        assertEquals(new ChestArrangement.Slot.Border(), first.slots().get(48));
        assertNotNull(slot(last, "e21"));
        assertNull(slot(first, "e21"));
        assertEquals(1, ChestArrangement.arrange(LIST, screen(22), 9).page(), "列表变短后停在最后一页");
        assertEquals(new ChestArrangement.Slot.NoEntries(), ChestArrangement.arrange(LIST, screen(0), 0).slots().get(22));
    }

    @Test
    void elementsMissingFromTheLayoutAreStillShown() {
        ChestLayout forgotten = layout(Map.of('x', List.of("x")), "+###i###+", "#...x...#", "#########", "#########", "#########", "+b######+");
        assertNotNull(slot(ChestArrangement.arrange(forgotten, screen(-1, "x", "new"), 0), "new"));
    }
}
