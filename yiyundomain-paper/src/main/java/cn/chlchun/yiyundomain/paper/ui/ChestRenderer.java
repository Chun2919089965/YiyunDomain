/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.config.ItemSource;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 把页面画成箱子菜单。
final class ChestRenderer {

    private final Paint paint;
    private final ChestTheme theme;
    private final ChestLayout layout;
    private final Screen screen;
    private final Form form;
    private final @Nullable Component notice;
    private final boolean failed;
    private final boolean root;
    private final boolean canGoHome;

    ChestRenderer(Paint paint, ChestTheme theme, ChestLayout layout, Screen screen, Form form, @Nullable Component notice,
                  boolean failed, boolean root, boolean canGoHome) {
        this.paint = paint;
        this.theme = theme;
        this.layout = layout;
        this.screen = screen;
        this.form = form;
        this.notice = notice;
        this.failed = failed;
        this.root = root;
        this.canGoHome = canGoHome;
    }

    Component title(ChestArrangement arrangement) {
        Component title = layout.title() == null ? paint.translate(screen.title())
                : paint.template(layout.title(), screen, screen.title());
        if (arrangement.pages() > 1 && (layout.title() == null || !layout.title().contains("<page>"))) {
            title = title.append(paint.translate(text("ui.page_of", arg("page", arrangement.page() + 1),
                    arg("pages", arrangement.pages()))));
        }
        title = title.colorIfAbsent(paint.theme().color("window"));
        String frame = theme.frame(layout.frame()).title();
        // 客户端默认用深灰色画标题，背景图不另外写成白色就会变暗。
        return frame == null ? title : paint.template(frame, screen, title, title).colorIfAbsent(NamedTextColor.WHITE);
    }

    /// 没有东西的格子返回 `null`。
    @Nullable ItemStack item(int index, ChestArrangement.Slot slot, ChestArrangement arrangement) {
        var control = arrangement.controls().get(index);
        if (control == null) { return null; }
        String id = control.id();
        return switch (slot) {
            case ChestArrangement.Slot.Of(Element element) -> element(id, element);
            case ChestArrangement.Slot.Inner _ -> null;
            case ChestArrangement.Slot.Decoration _ -> simple(id, Icon.named("help"), Component.empty(), List.of(), "label");
            case ChestArrangement.Slot.Info _ -> info(id);
            case ChestArrangement.Slot.NoEntries _ -> simple("empty", Icon.named("empty"),
                    Objects.requireNonNullElse(screen.empty(), Component.empty()), List.of(), "muted");
            case ChestArrangement.Slot.Back _ -> root ? simple(id, Icon.named("close"), text("ui.close"), List.of(), "label")
                    : simple(id, Icon.named("back"), text("ui.back"), canGoHome && control.actions(Click.RIGHT).contains("home")
                            ? signed(theme.lore().hint(), List.of(text("ui.hint.home")), "accent") : List.of(), "label");
            case ChestArrangement.Slot.Turn(int delta) -> simple(id,
                    delta < 0 ? Icon.named("previous") : Icon.named("next"), text(delta < 0 ? "ui.previous" : "ui.next"),
                    turnLore(arrangement, control, delta), "label");
        };
    }

    private List<Component> turnLore(ChestArrangement arrangement, ChestLayout.Placement control, int delta) {
        List<Component> lines = new ArrayList<>(signed(theme.lore().about(), List.of(text("ui.page",
                arg("page", arrangement.page() + 1), arg("pages", arrangement.pages()))), "muted"));
        String jump = delta < 0 ? "first" : "last";
        if (control.actions(Click.RIGHT).contains(jump)) {
            section(lines, signed(theme.lore().hint(), List.of(text("ui.hint." + jump)), "accent"));
        }
        return lines;
    }

    private ItemStack info(String id) {
        List<Component> lines = new ArrayList<>();
        if (notice != null) {
            section(lines, signed(theme.lore().about(), List.of(notice.colorIfAbsent(paint.theme().color(failed ? "bad" : "good"))), "text"));
        }
        // 说明和数据之间空一行，顺序不变。
        List<Component> part = new ArrayList<>();
        Boolean fact = null;
        for (Screen.Line line : screen.info()) {
            if (fact != null && fact != line.fact()) {
                section(lines, part);
                part = new ArrayList<>();
            }
            fact = line.fact();
            part.addAll(signed(line.fact() ? theme.lore().fact() : theme.lore().about(), List.of(line.text()), "text"));
        }
        section(lines, part);
        return dress(paint, look(id), screen.icon(), theme.lore().name(), screen.title(), "title", lines, Screen.requiresSummary(screen.id()));
    }

    private ItemStack simple(String id, Icon icon, Component label, List<Component> lore, String color) {
        return dress(paint, look(id), icon, theme.lore().name(), label, color, lore, false);
    }

    /// 页面自己的改动优先，没有时用主题里的。
    private Look look(String id) {
        return layout.items().getOrDefault(id, Look.NONE).over(theme.items().getOrDefault(id, Look.NONE));
    }

    record Presentation(Component label, String state, String color, List<Component> lore, int about, int options, int facts) {
        List<Component> section(String name) {
            return switch (name) {
                case "<about>" -> lore.subList(0, about);
                case "<options>" -> lore.subList(about, options);
                case "<facts>" -> lore.subList(options, facts);
                case "<hints>" -> lore.subList(facts, lore.size());
                default -> List.of();
            };
        }
    }

    static Look look(ChestLayout layout, ChestTheme theme, Element element, String state) {
        boolean blocked = element instanceof Element.Button button && button.blocked() != null;
        Look main = layout.items().getOrDefault(element.id(), Look.NONE).with(state, blocked);
        Look defaults = theme.items().getOrDefault(element.id(), Look.NONE).with(state, blocked);
        if (element.entry()) {
            main = main.over(layout.items().getOrDefault("entry", Look.NONE).with(state, blocked));
            defaults = defaults.over(theme.items().getOrDefault("entry", Look.NONE).with(state, blocked));
        }
        Look result = main.over(defaults).over(theme.state(state));
        return element.icon().appearance() == null ? result : result.over(element.icon().appearance().with(state, blocked));
    }

    private ItemStack element(String id, Element element) {
        Presentation content = presentation(element);
        Look look = layout.items().getOrDefault(id, Look.NONE).with(content.state(),
                element instanceof Element.Button button && button.blocked() != null).over(look(layout, theme, element, content.state()));
        Paint context = paint.element(element, content.state(), form);
        ItemStack item = dress(context, look, element.icon(), mark(content.state()), content.label(), content.color(), content.lore(), false, content);
        if (look.amount() == null && element instanceof Element.Button button) { item.setAmount(button.amount()); }
        return item;
    }

    Presentation presentation(Element element) {
        ChestTheme.Lore style = theme.lore();
        List<Component> lore = new ArrayList<>();
        section(lore, signed(style.about(), element.about(), "muted"));
        int about = lore.size();
        switch (element) {
            case Element.Button button -> {
                if (button.options() != null) { options(lore, button.options()); }
                int options = lore.size();
                section(lore, signed(style.fact(), element.facts(), "text"));
                int facts = lore.size();
                String color = "label";
                if (button.blocked() != null) {
                    color = "blocked";
                    section(lore, signed(style.blocked(), List.of(text("ui.blocked", arg("reason", button.blocked()))), "bad"));
                } else if (button.action() != null) {
                    color = switch (button.tone()) {
                        case NORMAL -> switch (button.state()) {
                            case "allow" -> "good";
                            case "deny" -> "bad";
                            case "inherit" -> "muted";
                            default -> "label";
                        };
                        case PRIMARY -> "primary";
                        case DANGER -> "danger";
                    };
                    section(lore, signed(style.hint(), button.hints().isEmpty()
                            ? List.of(text("ui.hint.run", arg("action", button.label()))) : button.hints(), "accent"));
                }
                return new Presentation(button.label(), button.state(), color, lore, about, options, facts);
            }
            case Element.Field field -> {
                String state = field.input() instanceof Input.Toggle ? form.on(field.id()) ? "on" : "off" : field.state();
                Component label = field.label();
                List<Component> hints = new ArrayList<>();
                switch (field.input()) {
                    case Input.Number(_, _, _, var durations) when !durations.isEmpty() -> {
                        label = withValue(label, form.display(field));
                        options(lore, new OptionWindow(durations.stream().map(Input.Number::duration).toList(),
                                durations.indexOf((int) form.number(field.id()))));
                        hints.add(text("ui.duration.cycle"));
                        hints.add(text("ui.duration.custom"));
                    }
                    case Input.Choice choice -> {
                        label = withValue(label, form.display(field));
                        if (choice.options().size() > 1) {
                            options(lore, choice.window(form.text(field.id())));
                            hints.add(text("ui.hint.cycle"));
                            if (choice.options().size() > style.maxVisible()) { hints.add(text("ui.hint.options")); }
                        }
                    }
                    case Input.Text input when input.search() -> {
                        boolean active = !form.text(field.id()).isEmpty();
                        if (active) {
                            label = withValue(label, form.display(field));
                            if (screen.entries() != null) {
                                section(lore, signed(style.fact(), List.of(text("ui.search.results", arg("count", screen.entries().size()))), "text"));
                            }
                        }
                        hints.add(text(active ? "ui.hint.search_edit" : "ui.hint.search"));
                        if (active) { hints.add(text("ui.hint.search_clear")); }
                    }
                    default -> {
                        section(lore, signed(style.fact(), List.of(text("ui.current", arg("value", form.display(field)))), "text"));
                        hints.add(text(field.input() instanceof Input.Toggle ? "ui.hint.toggle"
                                : field.input() instanceof Input.Text ? "ui.hint.type" : "ui.hint.adjust"));
                    }
                }
                int options = lore.size();
                section(lore, signed(style.fact(), element.facts(), "text"));
                int facts = lore.size();
                section(lore, signed(style.hint(), hints, "accent"));
                return new Presentation(label, state, "label", lore, about, options, facts);
            }
        }
    }

    private static Component withValue(Component label, Component value) {
        return text("ui.choice.title", arg("label", label), arg("value", value));
    }

    private void options(List<Component> lore, OptionWindow options) {
        ChestTheme.Lore style = theme.lore();
        int start = options.start(style.maxVisible());
        int end = options.end(style.maxVisible());
        List<Component> lines = new ArrayList<>();
        if (start > 0) {
            lines.addAll(signed(style.option(), List.of(text("ui.choice.above", arg("count", start))), "muted"));
        }
        for (int index = start; index < end; index++) {
            boolean selected = index == options.selected();
            lines.addAll(signed(selected ? style.chosen() : style.option(), List.of(options.labels().get(index)), selected ? "text" : "muted"));
        }
        if (end < options.labels().size()) {
            lines.addAll(signed(style.option(), List.of(text("ui.choice.below", arg("count", options.labels().size() - end))), "muted"));
        }
        section(lore, lines);
    }

    private Component mark(String state) {
        Component mark = paint.theme().mark(state);
        return mark.equals(Component.empty()) ? theme.lore().name() : mark;
    }

    private void section(List<Component> lore, List<Component> lines) {
        if (!lines.isEmpty()) {
            if (!lore.isEmpty() && theme.lore().sections()) {
                lore.add(Component.empty());
            }
            lore.addAll(lines);
        }
    }

    /// 行首加上符号；折行后的下一行用空格对齐。
    private List<Component> signed(Component sign, List<Component> lines, String color) {
        int indent = Lines.width(PlainTextComponentSerializer.plainText().serialize(sign));
        List<Component> out = new ArrayList<>();
        for (Component line : lines) {
            Component start = sign;
            for (Component part : wrap(line, color, theme.lore().width() - indent)) {
                out.add(Component.text().append(start.colorIfAbsent(paint.theme().color("muted"))).append(part).build());
                start = Component.text(" ".repeat(indent));
            }
        }
        return out;
    }

    private List<Component> wrap(Component line, String color, int width) {
        return Lines.wrap(paint.line(line, color), width);
    }

    private ItemStack dress(Paint context, Look look, Icon icon, Component mark, Component label, String color, List<Component> lore, boolean required) {
        return dress(context, look, icon, mark, label, color, lore, required, null);
    }

    private ItemStack dress(Paint context, Look look, Icon icon, Component mark, Component label, String color, List<Component> lore,
                            boolean required, @Nullable Presentation sections) {
        Look base = look.over(theme.item());
        ItemStack item = stack(paint, base, paint.source(icon));
        if (icon.head() != null && base.head() == null && item.getType() == Material.PLAYER_HEAD) {
            head(item, icon.head());
        }
        Component shown = mark.append(paint.translate(label));
        Component name = base.name() == null ? shown : context.template(base.name(), screen, shown);
        item.setData(DataComponentTypes.CUSTOM_NAME, paint.line(name, color));
        List<Component> lines = lore;
        if (base.lore() != null) {
            lines = required ? new ArrayList<>(lore) : new ArrayList<>();
            for (var row : base.lore()) {
                if (!row.visible(context.variables())) { continue; }
                if (sections != null && java.util.Set.of("<about>", "<options>", "<facts>", "<hints>").contains(row.text())) {
                    var part = sections.section(row.text());
                    if (!part.isEmpty() && lines.isEmpty() && part.getFirst().equals(Component.empty())) { part = part.subList(1, part.size()); }
                    lines.addAll(part);
                } else if (row.text().equals("<lines>")) {
                    if (!required) { lines.addAll(lore); }
                } else { lines.addAll(wrap(context.template(row.text(), screen, label), "muted", theme.lore().width())); }
            }
        }
        if (required && Boolean.TRUE.equals(base.hideTooltip())) {
            item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay().hideTooltip(false).build());
        }
        if (lines.isEmpty() && base.lore() != null) { item.unsetData(DataComponentTypes.LORE); }
        if (!lines.isEmpty()) {
            item.setData(DataComponentTypes.LORE, ItemLore.lore(lines.subList(0, Math.min(lines.size(), 256)).stream()
                    .map(line -> line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList()));
        }
        return item;
    }

    static void head(ItemStack item, UUID player) {
        Player online = Bukkit.getPlayer(player);
        // 在线玩家直接带上皮肤；不在线的由客户端按 UUID 查询，不占用服务端。
        item.setData(DataComponentTypes.PROFILE, online != null
                ? ResolvableProfile.resolvableProfile(online.getPlayerProfile())
                : ResolvableProfile.resolvableProfile().uuid(player).build());
    }

    /// 对话框页首的图标。
    static ItemStack icon(Paint paint, Icon icon) {
        ItemStack item = stack(paint, icon.appearance() == null ? Look.NONE : icon.appearance(), paint.source(icon));
        if (icon.head() != null && item.getType() == Material.PLAYER_HEAD) {
            head(item, icon.head());
        }
        return item;
    }

    /// 对话框正文里的插图也用它生成。
    static ItemStack stack(Paint paint, Look look, @Nullable ItemSource fallback) {
        ItemSource source = look.material() != null ? look.material()
                : fallback == null ? new ItemSource(Material.PAPER, null) : fallback;
        ItemStack item = source.create(paint.items());
        if (look.head() != null && item.getType() == Material.PLAYER_HEAD) {
            // 皮肤贴图是一长串 Base64，玩家名最多 16 个字符。
            item.setData(DataComponentTypes.PROFILE, look.head().length() > 16
                    ? ResolvableProfile.resolvableProfile().addProperty(new ProfileProperty("textures", look.head())).build()
                    : ResolvableProfile.resolvableProfile().name(look.head()).build());
        }
        if (look.itemModel() != null) {
            item.setData(DataComponentTypes.ITEM_MODEL, look.itemModel());
        }
        if (!look.modelNumbers().isEmpty() || !look.modelStrings().isEmpty() || !look.modelFlags().isEmpty()) {
            item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addFloats(look.modelNumbers())
                    .addStrings(look.modelStrings()).addFlags(look.modelFlags()).build());
        }
        if (look.tooltipStyle() != null) {
            item.setData(DataComponentTypes.TOOLTIP_STYLE, look.tooltipStyle());
        }
        if (look.glint() != null) {
            item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, look.glint());
        }
        if (look.amount() != null) {
            item.setAmount(Math.clamp(look.amount(), 1, item.getMaxStackSize()));
        }
        // 盔甲、武器的属性等原版说明和界面无关。
        item.setData(DataComponentTypes.TOOLTIP_DISPLAY, TooltipDisplay.tooltipDisplay()
                .hideTooltip(Boolean.TRUE.equals(look.hideTooltip()))
                .addHiddenComponents(DataComponentTypes.ATTRIBUTE_MODIFIERS, DataComponentTypes.PROFILE,
                        DataComponentTypes.JUKEBOX_PLAYABLE, DataComponentTypes.POTION_CONTENTS,
                        DataComponentTypes.BANNER_PATTERNS, DataComponentTypes.FIREWORKS).build());
        return item;
    }
}
