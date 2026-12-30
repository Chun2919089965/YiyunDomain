package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import java.util.function.BiConsumer;
import java.util.stream.IntStream;
import net.kyori.adventure.text.Component;

public final class OptionPicker extends Page.Prompt {
    private final Component title;
    private final Icon icon;
    private final Input.Choice choice;
    private final String selected;
    private final BiConsumer<View, String> choose;

    public OptionPicker(Component title, Icon icon, Input.Choice choice, String selected, BiConsumer<View, String> choose) {
        this.title = title;
        this.icon = icon;
        this.choice = choice;
        this.selected = selected;
        this.choose = choose;
    }

    @Override
    public String id() { return "options"; }

    @Override
    public Screen render(View view) {
        Screen.Builder screen = Screen.of(this, supplied(title), icon).list(text("ui.none"));
        int index = choice.index(selected);
        if (index >= 0) { screen.info("ui.choice.selected", supplied(choice.options().get(index).label())); }
        screen.rows(IntStream.range(0, choice.options().size()).boxed().toList(), (rows, position) -> {
            Input.Option option = choice.options().get(position);
            boolean active = position == index;
            var entry = rows.entry("option_" + position, active ? Icon.named("confirm") : icon, supplied(option.label()))
                    .state(active ? "selected" : "");
            if (active) { entry.line(text("ui.choice.selected")); }
            entry.hint(text("ui.hint.choose")).on((current, _) -> choose.accept(current, option.value()));
        });
        return screen.build();
    }
}
