/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Money;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.RandomAccess;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import org.jspecify.annotations.Nullable;

/// 一个页面某一时刻的内容。不可变，与渲染方式无关。
///
/// @param id       页面名，对应布局文件名
/// @param icon     页首信息的图标
/// @param info     页首信息
/// @param entries  分页列表；没有列表时为 `null`
/// @param empty    列表为空时显示的文字
/// @param arguments 布局文件里可以用的占位符
public record Screen(String id, Component title, Icon icon, List<Line> info, List<Element> elements,
                     @Nullable List<Element> entries, @Nullable Component empty, Map<String, Component> arguments) {

    /// 页首信息的一行。
    ///
    /// @param fact 是"名称  值"形式的数据，而不是一句说明
    public record Line(Component text, boolean fact) {
    }

    public Screen {
        info = List.copyOf(info);
        elements = List.copyOf(elements);
        entries = entries == null || entries instanceof Rows ? entries : List.copyOf(entries);
        arguments = Map.copyOf(arguments);
    }

    public static Builder of(Page page, Component title, Icon icon) {
        return new Builder(page, title, icon);
    }

    String variant() {
        return arguments.get("variant") instanceof net.kyori.adventure.text.TextComponent text ? text.content() : "";
    }

    static boolean requiresSummary(String page) {
        return switch (page) {
            case "confirm", "edit", "create", "offer", "floors", "sell", "rent_out", "lease" -> true;
            default -> false;
        };
    }

    /// 按 ID 查找元素和列表项。
    public @Nullable Element find(String id) {
        // 玩家点击的一定是已经显示过的，不用为了查找把整个列表都生成出来。
        if (entries instanceof Rows<?> rows) {
            for (Element shown : rows.elements) {
                if (shown != null && shown.id().equals(id)) {
                    return shown;
                }
            }
        }
        return Stream.concat(elements.stream(), entries == null ? Stream.empty() : entries.stream())
                .filter(element -> element.id().equals(id)).findFirst().orElse(null);
    }

    /// 用到时才生成的列表：管理员的列表可能有上万块领地，而一页只显示几十块。只在打开界面的玩家自己的线程上使用。
    private static final class Rows<T> extends AbstractList<Element> implements RandomAccess {

        private final List<T> rows;
        private final Function<T, Element> build;
        private final @Nullable Element[] elements;

        Rows(List<T> rows, Function<T, Element> build) {
            this.rows = rows;
            this.build = build;
            this.elements = new Element[rows.size()];
        }

        @Override
        public Element get(int index) {
            Element element = elements[index];
            if (element == null) {
                element = build.apply(rows.get(index));
                elements[index] = element;
            }
            return element;
        }

        @Override
        public int size() {
            return elements.length;
        }
    }

    public static final class Builder {

        private final Page page;
        private final Component title;
        private final Icon icon;
        private final List<Line> info = new ArrayList<>();
        private final List<Item> items = new ArrayList<>();
        private @Nullable List<Item> entries;
        private @Nullable List<Element> rows;
        private @Nullable Component empty;
        private final Map<String, Component> arguments = new HashMap<>();

        private Builder(Page page, Component title, Icon icon) {
            this.page = page;
            this.title = title;
            this.icon = icon;
        }

        public Builder info(Component line) {
            info.add(new Line(line, false));
            return this;
        }

        /// 一行数据，例如预设里的一项权限。
        public Builder fact(Component line) {
            info.add(new Line(line, true));
            return this;
        }

        /// "名称：值"形式的一行。
        public Builder info(String key, Component value) {
            return fact(text("ui.info_line", arg("name", text(key)), arg("value", value)));
        }

        public Builder variant(String name) {
            return argument("variant", Component.text(name)).argument("is_" + name, Component.text(true));
        }

        public Builder argument(String name, Component value) {
            arguments.put(name, value);
            return this;
        }

        /// 按钮。文字的翻译键是 `ui.<页面>.<ID>`。
        public Item button(String id, Icon icon) {
            Item item = new Item(id, icon, text("ui." + page.id() + "." + id), null);
            items.add(item);
            return item;
        }

        /// 声明这个页面有列表；没有列表项时显示 `empty`。
        public Builder list(Component empty) {
            entries = new ArrayList<>();
            this.empty = empty;
            return this;
        }

        /// 可能很长的列表：一行在翻到它时才生成。
        ///
        /// @param add 用给出的构造器添加一个列表项
        public <T> void rows(List<T> source, BiConsumer<Builder, T> add) {
            rows = new Rows<>(List.copyOf(source), row -> {
                Builder single = new Builder(page, title, icon).list(Component.empty());
                add.accept(single, row);
                return Objects.requireNonNull(single.entries).getFirst().build();
            });
        }

        public Item entry(String id, Icon icon, Component label) {
            Item item = new Item(id, icon, label, null).argument("is_entry", true);
            Objects.requireNonNull(entries, "先调用 list()").add(item);
            return item;
        }

        private Item field(String id, Icon icon, String initial, Input input) {
            page.form().init(id, initial);
            Item item = new Item(id, icon, text("ui." + page.id() + "." + id), input);
            items.add(item);
            return item;
        }

        public Item input(String id, Icon icon, String initial, int maxLength) {
            return field(id, icon, initial, new Input.Text(maxLength, false, false));
        }

        public void search(View view, Icon icon, int maxLength) {
            field("query", icon, "", new Input.Text(maxLength, false, true)).desc();
            if (view.dialog() && !page.form().text("query").isEmpty()) {
                this.button("clear_query", icon).label(text("ui.search.clear")).on((current, _) -> page.clearSearch(current));
            }
        }

        public Item paragraph(String id, Icon icon, String initial, int maxLength) {
            return field(id, icon, initial, new Input.Text(maxLength, true, false));
        }

        public Item number(String id, Icon icon, long initial, long min, long max, long step) {
            return field(id, icon, Long.toString(initial), new Input.Number(min, max, step));
        }

        public Item duration(Icon icon, int minimum, int maximum) {
            var presets = List.of(0, 30, 60, 360, 1440, 10080, 43200).stream()
                    .filter(minutes -> minutes >= minimum && minutes <= maximum).toList();
            if (presets.isEmpty() || presets.getLast() == 0 && maximum > 0) { presets = List.of(minimum, maximum).stream().distinct().toList(); }
            int initial = presets.getFirst();
            if (!page.form().text("minutes").isEmpty() && (page.form().number("minutes") < minimum || page.form().number("minutes") > maximum)) {
                page.form().set("minutes", Integer.toString(initial));
            }
            return field("minutes", icon, Integer.toString(initial), new Input.Number(minimum, maximum, 1, presets))
                    .about(text("ui.duration.range", arg("min", minimum), arg("max", maximum)));
        }

        public Item amount(String id, Icon icon, Money initial, Money max, long step) {
            return field(id, icon, initial.amount().toPlainString(), new Input.Amount(max, step));
        }

        public Item choice(String id, Icon icon, String initial, List<Input.Option> options) {
            Input.Choice choice = new Input.Choice(options);
            String selected = options.isEmpty() || choice.index(initial) >= 0 ? initial : options.getFirst().value();
            page.form().init(id, selected);
            if (!options.isEmpty() && choice.index(page.form().text(id)) < 0) { page.form().set(id, selected); }
            return field(id, icon, selected, choice);
        }

        public <E extends Enum<E>> Item choice(String id, Icon icon, E initial, List<E> options, Function<E, Component> label) {
            return choice(id, icon, initial.name(), options.stream().map(value -> new Input.Option(value.name(), label.apply(value))).toList());
        }

        public Item toggle(String id, Icon icon, boolean initial) {
            return field(id, icon, Boolean.toString(initial), new Input.Toggle());
        }

        public Screen build() {
            return new Screen(page.id(), title, icon, info, items.stream().map(Item::build).toList(),
                    rows != null ? rows : entries == null ? null : entries.stream().map(Item::build).toList(), empty, arguments);
        }

        /// 正在构造的一个元素。
        public final class Item {

            private final String id;
            private final Map<String, Component> variables = new HashMap<>();
            private final Icon icon;
            private final @Nullable Input input;
            private final List<Component> about = new ArrayList<>();
            private final List<Component> facts = new ArrayList<>();
            private Component label;
            private String state = "";
            private final List<Component> hints = new ArrayList<>();
            private @Nullable OptionWindow options;
            private @Nullable Component blocked;
            private Element.Tone tone = Element.Tone.NORMAL;
            private int amount = 1;
            private Element.@Nullable Action action;

            private Item(String id, Icon icon, Component label, @Nullable Input input) {
                this.id = id;
                this.icon = icon;
                this.label = label;
                this.input = input;
            }

            public Item label(Component label) {
                this.label = label;
                return this;
            }

            public Item argument(String name, Object value) {
                variables.put(name, value instanceof Component component ? component : Component.text(value.toString()));
                return this;
            }

            public Item arguments(Map<String, Component> values) {
                variables.putAll(values);
                return this;
            }

            /// 加一行说明，翻译键是 `ui.<页面>.<ID>.desc`。
            public Item desc(ComponentLike... arguments) {
                return about(text("ui." + page.id() + "." + id + ".desc", arguments));
            }

            /// 加一行说明。
            public Item about(Component line) {
                about.add(line);
                return this;
            }

            /// 加一行数据。
            public Item line(Component line) {
                facts.add(line);
                return this;
            }

            public Item line(String key, Component value) {
                return line(text("ui.info_line", arg("name", text(key)), arg("value", value)));
            }

            public Item state(String state) {
                this.state = state;
                return this;
            }

            /// 开关类按钮的外观。
            public Item state(boolean on) {
                return state(on ? "on" : "off");
            }

            public Item hint(Component hint) {
                hints.add(hint);
                return this;
            }

            public Item options(List<Component> labels, int selected) {
                this.options = new OptionWindow(labels, selected);
                return this;
            }

            public Item blocked(@Nullable Component reason) {
                if (reason != null && blocked == null) {
                    blocked = reason;
                }
                return this;
            }

            public Item primary() {
                tone = Element.Tone.PRIMARY;
                return this;
            }

            public Item danger() {
                tone = Element.Tone.DANGER;
                return this;
            }

            public Item amount(int amount) {
                this.amount = Math.clamp(amount, 1, 64);
                return this;
            }

            public Item on(Element.Action action) {
                this.action = action;
                return this;
            }

            /// 点击后打开另一个页面。
            public Item opens(Supplier<Page> next) {
                return (hints.isEmpty() ? hint(text("ui.hint.click")) : this).on((view, _) -> view.open(next.get()));
            }

            public Item shortcut(View view, String left, @Nullable String right, Element.Action alternate) {
                if (view.dialog()) { return this; }
                Element.Action primary = Objects.requireNonNull(action);
                hints.clear();
                hint(text("ui.shortcut." + left));
                if (right == null) { return this; }
                hint(text("ui.shortcut." + right));
                return on((current, click) -> (click.isRight() ? alternate : primary).run(current, click));
            }

            private Element build() {
                return input != null ? new Element.Field(id, icon, label, about, facts, input, state, variables)
                        : new Element.Button(id, icon, state, label, about, facts, hints, options, blocked, tone, amount, action, variables);
            }
        }
    }
}
