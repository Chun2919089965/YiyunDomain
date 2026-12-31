/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;

record ChestArrangement(Map<Integer, Slot> slots, Map<Integer, ChestLayout.Placement> controls, int page, int pages) {
    static final int SIZE = 54;
    sealed interface Slot {
        record Of(Element element) implements Slot { }
        record Info() implements Slot { }
        record Inner() implements Slot { }
        record Decoration() implements Slot { }
        record NoEntries() implements Slot { }
        record Back() implements Slot { }
        record Turn(int delta) implements Slot { }
    }

    static ChestArrangement arrange(ChestLayout layout, Screen screen, int wantedPage) {
        return arrange(layout, screen, wantedPage, _ -> false);
    }

    static ChestArrangement arrange(ChestLayout layout, Screen screen, int wantedPage, Predicate<String> allowed) {
        List<Element> entries = screen.entries() == null ? List.of() : screen.entries();
        int capacity = Math.max(1, layout.listSlots().size());
        int pages = Math.max(1, Math.ceilDiv(entries.size(), capacity));
        int page = Math.clamp(wantedPage, 0, pages - 1);
        var reserved = new HashSet<>(layout.hidden());
        layout.positions().values().forEach(choices -> choices.stream().filter(choice -> choice.type() == ChestLayout.Type.BUTTON)
                .forEach(choice -> reserved.add(choice.source())));
        var automatic = screen.elements().stream().filter(element -> !reserved.contains(element.id())).iterator();
        Map<Integer, Slot> slots = new HashMap<>();
        Map<Integer, ChestLayout.Placement> controls = new HashMap<>();
        var variables = new HashMap<>(screen.arguments());
        variables.put("has_previous", Component.text(page > 0));
        variables.put("has_next", Component.text(page + 1 < pages));
        variables.put("empty", Component.text(entries.isEmpty()));
        for (int slot = 0; slot < layout.size(); slot++) {
            slots.put(slot, new Slot.Inner());
            for (var item : layout.positions().getOrDefault(slot, List.of())) {
                Slot content = switch (item.type()) {
                    case BUTTON -> {
                        var element = screen.elements().stream().filter(candidate -> candidate.id().equals(item.source())).findFirst().orElse(null);
                        yield element == null || layout.hidden().contains(item.source()) ? null : new Slot.Of(element);
                    }
                    case LIST -> {
                        int index = page * capacity + layout.listSlots().indexOf(slot);
                        if (entries.isEmpty() && screen.entries() != null && index == 0) { yield new Slot.NoEntries(); }
                        yield index < entries.size() ? new Slot.Of(entries.get(index)) : null;
                    }
                    case AUTO -> automatic.hasNext() ? new Slot.Of(automatic.next()) : null;
                    case INFO -> new Slot.Info();
                    case BACK -> new Slot.Back();
                    case PREVIOUS -> page > 0 ? new Slot.Turn(-1) : null;
                    case NEXT -> page + 1 < pages ? new Slot.Turn(1) : null;
                    case DECORATION, CUSTOM -> new Slot.Decoration();
                };
                if (content != null && item.condition().visible(variables, content instanceof Slot.Of shown ? shown.element() : null, allowed)) {
                    slots.put(slot, content);
                    controls.put(slot, item);
                    break;
                }
            }
        }
        for (int row : layout.centeredRows()) { center(row * 9, slots, controls); }
        return new ChestArrangement(Map.copyOf(slots), Map.copyOf(controls), page, pages);
    }

    private static void center(int start, Map<Integer, Slot> slots, Map<Integer, ChestLayout.Placement> controls) {
        var buttons = new java.util.ArrayList<Slot>();
        var placements = new java.util.ArrayList<ChestLayout.Placement>();
        for (int slot = start + 1; slot <= start + 7; slot++) {
            if (slots.get(slot) instanceof Slot.Inner) { continue; }
            var placement = controls.get(slot);
            if (placement == null || placement.type() != ChestLayout.Type.BUTTON) { return; }
            buttons.add(slots.get(slot));
            placements.add(placement);
        }
        if (buttons.isEmpty() || buttons.size() > 4) { return; }
        for (int slot = start + 1; slot <= start + 7; slot++) {
            slots.put(slot, new Slot.Inner());
            controls.remove(slot);
        }
        for (int index = 0; index < buttons.size(); index++) {
            int slot = start + 5 - buttons.size() + 2 * index;
            slots.put(slot, buttons.get(index));
            controls.put(slot, placements.get(index));
        }
    }
}
