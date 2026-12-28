/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;

/// 把页面元素放进箱子格子。不涉及外观，可以单独测试。
///
record ChestArrangement(Map<Integer, Slot> slots, int page, int pages) {

    static final int SIZE = ChestLayout.ROWS * 9;

    sealed interface Slot {
        record Of(Element element) implements Slot {
        }

        record Info() implements Slot {
        }

        record Border() implements Slot {
        }

        record Corner() implements Slot {
        }

        /// 内容区没有用到的格子。
        record Inner() implements Slot {
        }

        /// 服主自己加的装饰。
        record Decoration(char symbol) implements Slot {
        }

        record NoEntries() implements Slot {
        }

        record Back() implements Slot {
        }

        /// @param delta 向前或向后翻一页
        record Turn(int delta) implements Slot {
        }
    }

    /// 一行里放 n 个元素时用哪几列，让它们居中并尽量隔开。下标是 0 到 6，对应中间 7 列。
    private static final int[][] SPREAD = {{}, {3}, {2, 4}, {1, 3, 5}, {0, 2, 4, 6}, {1, 2, 3, 4, 5}, {0, 1, 2, 4, 5, 6},
            {0, 1, 2, 3, 4, 5, 6}};
    /// 自动排列时一行最好不超过几个。
    private static final int COMFORTABLE = 5;

    static ChestArrangement arrange(ChestLayout layout, Screen screen, int wantedPage) {
        List<Element> entries = screen.entries() == null ? List.of() : screen.entries();
        int capacity = Math.max(1, layout.slots(ChestLayout.LIST));
        int pages = Math.max(1, Math.ceilDiv(entries.size(), capacity));
        int page = Math.min(wantedPage, pages - 1);
        Iterator<Element> visible = entries.subList(Math.min(entries.size(), page * capacity),
                Math.min(entries.size(), (page + 1) * capacity)).iterator();
        boolean none = screen.entries() != null && !visible.hasNext();

        Map<Integer, Slot> slots = new HashMap<>();
        Set<String> placed = new HashSet<>(layout.hidden());
        for (int slot = 0; slot < layout.rows().size() * 9; slot++) {
            char symbol = symbol(layout, slot);
            Slot content = switch (symbol) {
                case ChestLayout.INFO -> new Slot.Info();
                case ChestLayout.BACK -> new Slot.Back();
                case ChestLayout.CORNER -> new Slot.Corner();
                case ChestLayout.PREVIOUS -> page > 0 ? new Slot.Turn(-1) : blank(layout, slot);
                case ChestLayout.NEXT -> page < pages - 1 ? new Slot.Turn(1) : blank(layout, slot);
                case ChestLayout.LIST -> visible.hasNext() ? new Slot.Of(visible.next()) : new Slot.Inner();
                case ChestLayout.BORDER -> new Slot.Border();
                case ChestLayout.EMPTY, ChestLayout.AUTO -> new Slot.Inner();
                default -> {
                    List<String> ids = layout.symbols().get(symbol);
                    if (ids == null) {
                        yield new Slot.Decoration(symbol);
                    }
                    Element element = ids.stream().filter(id -> !placed.contains(id)).map(id -> element(screen, id)).filter(Objects::nonNull)
                            .findFirst().orElse(null);
                    if (element == null) {
                        yield blank(layout, slot);
                    }
                    placed.add(element.id());
                    yield new Slot.Of(element);
                }
            };
            slots.put(slot, content);
        }
        IntStream.range(1, layout.rows().size() - 1).forEach(row -> recenter(layout, row, slots));
        if (none) {
            List<int[]> lists = rows(layout, ChestLayout.LIST);
            if (!lists.isEmpty()) {
                int[] middle = lists.get((lists.size() - 1) / 2);
                slots.put(middle[middle.length / 2], new Slot.NoEntries());
            }
        }
        automatic(layout, screen, placed, slots);
        return new ChestArrangement(Map.copyOf(slots), page, pages);
    }

    /// 一行里有的按钮这次没有出现时，剩下的重新居中，不留缺口。有装饰、列表的行不动。
    private static void recenter(ChestLayout layout, int row, Map<Integer, Slot> slots) {
        int[] inner = IntStream.range(row * 9 + 1, row * 9 + 8).toArray();
        int wanted = 0;
        List<Slot> shown = new ArrayList<>();
        for (int slot : inner) {
            char symbol = symbol(layout, slot);
            if (layout.symbols().containsKey(symbol)) {
                wanted++;
                if (slots.get(slot) instanceof Slot.Of element) {
                    shown.add(element);
                }
            } else if (symbol != ChestLayout.EMPTY) {
                return;
            }
        }
        if (shown.isEmpty() || shown.size() == wanted) {
            return;
        }
        Arrays.stream(inner).forEach(slot -> slots.put(slot, new Slot.Inner()));
        Iterator<Slot> next = shown.iterator();
        Arrays.stream(spread(inner, shown.size())).forEach(slot -> slots.put(slot, next.next()));
    }

    /// 布局里没有指定位置的元素：放进 `a`，每行居中，整体也居中。没有列表的页面把 `l` 也当成 `a`。
    private static void automatic(ChestLayout layout, Screen screen, Set<String> placed, Map<Integer, Slot> slots) {
        List<Element> left = new ArrayList<>(screen.elements().stream().filter(element -> !placed.contains(element.id())).toList());
        List<int[]> rows = new ArrayList<>(rows(layout, ChestLayout.AUTO));
        if (screen.entries() == null) {
            rows.addAll(rows(layout, ChestLayout.LIST));
            rows.sort((a, b) -> Integer.compare(a[0], b[0]));
        }
        int used = Math.min(rows.size(), Math.ceilDiv(left.size(), COMFORTABLE));
        int first = (rows.size() - used) / 2;
        Iterator<Element> next = left.iterator();
        int count = left.size();
        for (int i = 0; i < used; i++) {
            int[] row = rows.get(first + i);
            int here = Math.min(row.length, Math.ceilDiv(count, used - i));
            count -= here;
            for (int slot : spread(row, here)) {
                slots.put(slot, new Slot.Of(next.next()));
            }
        }
        // 放不下的先用内容区的空格，再占用边框：功能不会因为布局写漏而消失。
        while (next.hasNext()) {
            Element element = next.next();
            free(slots, Slot.Inner.class).or(() -> free(slots, Slot.Border.class)).or(() -> free(slots, Slot.Decoration.class))
                    .or(() -> free(slots, Slot.Corner.class)).ifPresent(slot -> slots.put(slot, new Slot.Of(element)));
        }
    }

    private static Optional<Integer> free(Map<Integer, Slot> slots, Class<? extends Slot> kind) {
        return slots.entrySet().stream().filter(entry -> kind.isInstance(entry.getValue())).map(Map.Entry::getKey).max(Integer::compare);
    }

    private static @Nullable Element element(Screen screen, String id) {
        return screen.elements().stream().filter(element -> element.id().equals(id)).findFirst().orElse(null);
    }

    private static char symbol(ChestLayout layout, int slot) {
        return layout.rows().get(slot / 9).charAt(slot % 9);
    }

    /// 这次没有出现的按钮：在边上时补上边框，在中间时留空。
    private static Slot blank(ChestLayout layout, int slot) {
        int row = slot / 9;
        int column = slot % 9;
        return row == 0 || row == layout.rows().size() - 1 || column == 0 || column == 8 ? new Slot.Border() : new Slot.Inner();
    }

    /// 某个符号在每一行占的格子，没有的行跳过。
    private static List<int[]> rows(ChestLayout layout, char symbol) {
        return IntStream.range(0, layout.rows().size()).mapToObj(row -> IntStream.range(row * 9, row * 9 + 9)
                .filter(slot -> symbol(layout, slot) == symbol).toArray()).filter(row -> row.length > 0).toList();
    }

    private static int[] spread(int[] row, int count) {
        if (row.length == 7) {
            return Arrays.stream(SPREAD[count]).map(index -> row[index]).toArray();
        }
        int offset = (row.length - count) / 2;
        return Arrays.copyOfRange(row, offset, offset + count);
    }
}
