package cn.chlchun.yiyundomain.paper.ui;

import java.util.List;
import net.kyori.adventure.text.Component;

public record OptionWindow(List<Component> labels, int selected) {
    public OptionWindow {
        labels = List.copyOf(labels);
        if (selected < -1 || selected >= labels.size()) { throw new IllegalArgumentException("selected"); }
    }

    int start(int limit) {
        return Math.max(0, Math.min(selected - limit / 2, labels.size() - limit));
    }

    int end(int limit) {
        return Math.min(labels.size(), start(limit) + limit);
    }

    public static int next(int index, int count, Click click) {
        if (count <= 0) { throw new IllegalArgumentException("count"); }
        if (index < 0) { return click.isRight() ? count - 1 : 0; }
        return Math.floorMod(index + (click.isRight() ? -1 : 1), count);
    }
}
