package cn.chlchun.yiyundomain.paper.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

record DialogArrangement(List<Shown> buttons, List<Element.Field> fields, List<DialogLayout.Body> body, int pages) {
    record Shown(String id, Element.@Nullable Button button, DialogLayout.ButtonLook look, List<String> actions) {
        boolean interactive() {
            return button == null || button.action() != null || button.blocked() != null || !actions.equals(List.of("action:self"));
        }
    }

    static int pages(DialogLayout layout, Screen screen) {
        return screen.entries() == null || layout.list() == null ? 1 : Math.max(1, Math.ceilDiv(screen.entries().size(), layout.list().pageSize()));
    }

    static DialogArrangement arrange(DialogLayout layout, Screen screen, int page, Map<String, Component> context, Predicate<String> allowed) {
        List<Shown> before = new ArrayList<>();
        List<Shown> after = new ArrayList<>();
        List<Element.Field> fields = new ArrayList<>();
        for (var pair : layout.buttons().entrySet()) {
            var control = pair.getValue();
            var target = control.position() == DialogLayout.Position.BEFORE_LIST ? before : after;
            if (control.type() == DialogLayout.Type.CUSTOM) {
                if (control.condition().visible(context, null, allowed)) { target.add(new Shown(pair.getKey(), null, control.look(), control.actions())); }
                continue;
            }
            for (var element : screen.elements()) {
                if (!(element instanceof Element.Button button)) { continue; }
                boolean extension = button.arguments().containsKey("is_extension");
                if (control.type() == DialogLayout.Type.EXTENSIONS ? !extension : extension || !pair.getKey().equals(button.id())) { continue; }
                if (control.condition().visible(context, button, allowed)) { target.add(new Shown(button.id(), button, control.look(), control.actions())); }
            }
        }
        int pages = pages(layout, screen);
        var list = layout.list();
        if (list != null && screen.entries() != null) {
            int start = page * list.pageSize();
            int end = Math.min(screen.entries().size(), start + list.pageSize());
            for (int index = start; index < end; index++) {
                var entry = (Element.Button) screen.entries().get(index);
                var style = list.template(entry.id()).with(entry.state(), entry.blocked() != null)
                        .over(list.entry().look().with(entry.state(), entry.blocked() != null));
                before.add(new Shown(entry.id(), entry, style, list.entry().actions()));
            }
        }
        before.addAll(after);
        for (var pair : layout.navigation().entrySet()) {
            if (pair.getKey().equals("previous") && page > 0 || pair.getKey().equals("next") && page + 1 < pages) {
                before.add(new Shown("@" + pair.getKey(), null, pair.getValue(), List.of(pair.getKey())));
            }
        }
        for (String id : layout.inputs().keySet()) {
            for (var element : screen.elements()) {
                if (element instanceof Element.Field field && field.id().equals(id)) { fields.add(field); }
            }
        }
        var body = layout.body().stream().filter(part -> part.condition().visible(context, null, allowed)).toList();
        return new DialogArrangement(List.copyOf(before), List.copyOf(fields), body, pages);
    }

    @Nullable Shown resolve(String key) {
        if (key.isEmpty() || key.length() > 6 || !key.chars().allMatch(value -> value >= '0' && value <= '9')) { return null; }
        int index = Integer.parseInt(key);
        if (index >= buttons.size() || !key.equals(Integer.toString(index))) { return null; }
        var shown = buttons.get(index);
        return shown.interactive() ? shown : null;
    }

    boolean contains(Element element) { return buttons.stream().anyMatch(shown -> shown.button() == element); }

    static boolean editable(DialogLayout.Field style, Element.Field field) {
        return !style.readOnly() && !(field.input() instanceof Input.Choice choice && choice.options().size() <= 1);
    }
}
