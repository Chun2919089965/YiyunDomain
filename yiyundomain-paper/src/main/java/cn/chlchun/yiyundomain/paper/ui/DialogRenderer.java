/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.input.TextDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.jspecify.annotations.Nullable;

/// 把页面画成原生对话框。
///
/// 所有按钮共用一个回调键，数据里带上窗口编号和已显示的按钮序号，点击由 [Ui] 统一处理：不为每个按钮注册回调，不会累积。
final class DialogRenderer {

    static final Key CALLBACK = Key.key("yiyundomain", "ui");
    static final String TOKEN = "yd_token";
    static final String BUTTON = "yd_button";
    static final String BACK = "@back";
    /// 页首图标和它右边的间隔（像素）。
    private static final int ICON_SPACE = 24;

    private final Paint paint;
    private final DialogTheme theme;
    private final DialogLayout layout;
    private final Screen screen;
    private final Form form;
    private final String token;

    DialogRenderer(Paint paint, DialogTheme theme, DialogLayout layout, Screen screen, Form form, String token) {
        this.paint = paint;
        this.theme = theme;
        this.layout = layout;
        this.screen = screen;
        this.form = form;
        this.token = token;
    }

    Dialog render(DialogArrangement arrangement, boolean root, @Nullable Component notice, boolean failed) {
        Component title = paint.line(paint.template(layout.title(), screen, screen.title()), "title");
        if (arrangement.pages() > 1 && !layout.title().contains("<page>")) {
            title = title.append(paint.translate(text("ui.page_of", arg("page", paint.variables().get("page")), arg("pages", arrangement.pages()))));
        }
        List<DialogBody> body = new ArrayList<>();
        if (notice != null) {
            body.add(message(paint.line(text(failed ? "ui.notice.failed" : "ui.notice.done", arg("message", notice)), failed ? "bad" : "good")));
        }
        for (var part : arrangement.body()) {
            switch (part) {
                case DialogLayout.Body.Info info -> info(body, info);
                case DialogLayout.Body.Text block -> body.add(message(paint.template(block.text(), screen, screen.title())));
                case DialogLayout.Body.Item item -> body.add(item(item));
            }
        }
        if (layout.list() != null && screen.entries() != null && screen.entries().isEmpty()) {
            Component empty = screen.empty() == null ? Component.empty() : screen.empty();
            for (var line : paint.lines(layout.list().empty(), screen, empty, List.of(empty))) {
                if (!line.equals(Component.empty())) { body.add(message(paint.line(line, "muted"))); }
            }
        }
        List<DialogInput> inputs = new ArrayList<>();
        for (var field : arrangement.fields()) {
            var style = layout.inputs().get(field.id());
            Component label = inputLabel(field, style);
            if (DialogArrangement.editable(style, field)) { inputs.add(input(field, style, label)); }
            else { body.add(message(paint.line(text("ui.choice.title", arg("label", label), arg("value", form.display(field))), "text"))); }
            for (var fact : field.facts()) { body.add(message(paint.line(fact, "muted"))); }
        }
        List<ActionButton> buttons = new ArrayList<>();
        for (var shown : arrangement.buttons()) {
            String key = Integer.toString(buttons.size());
            buttons.add(shown.id().startsWith("@") ? navigation(shown.id().substring(1), key) : button(shown, key));
        }
        DialogBase base = DialogBase.builder(title).externalTitle(title)
                .canCloseWithEscape(layout.closeWithEscape()).pause(false).afterAction(DialogBase.DialogAfterAction.NONE)
                .body(body).inputs(inputs).build();
        ActionButton exit = navigation(root ? "close" : "back", BACK);
        DialogType type = buttons.isEmpty() ? DialogType.notice(exit)
                : DialogType.multiAction(buttons, exit, Math.min(layout.columns(), buttons.size()));
        return Dialog.create(factory -> factory.empty().base(base).type(type));
    }

    private DialogBody message(Component line) { return DialogBody.plainMessage(line, layout.bodyWidth()); }

    private DialogBody item(DialogLayout.Body.Item item) {
        var look = item.look();
        var stack = ChestRenderer.stack(paint, look, null);
        if (look.name() != null) { stack.setData(DataComponentTypes.CUSTOM_NAME, paint.template(look.name(), screen, screen.title())); }
        if (look.lore() != null) {
            var lines = paint.lines(look.lore(), screen, screen.title(), List.of());
            if (lines.isEmpty()) { stack.unsetData(DataComponentTypes.LORE); }
            else { stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines.subList(0, Math.min(lines.size(), 256)))); }
        }
        var description = item.description() == null ? null : DialogBody.plainMessage(paint.template(item.description(), screen, screen.title()),
                Math.max(20, layout.bodyWidth() - item.width() - 8));
        return DialogBody.item(stack, description, false, !Boolean.TRUE.equals(look.hideTooltip()), item.width(), item.height());
    }

    private void info(List<DialogBody> body, DialogLayout.Body.Info info) {
        List<Component> lines = new ArrayList<>();
        for (var row : info.lines()) {
            if (!row.visible(paint.variables())) { continue; }
            if (row.text().equals("<info>")) { screen.info().forEach(line -> lines.add(paint.line(line.text(), "text"))); }
            else { lines.add(paint.template(row.text(), screen, screen.title())); }
        }
        if (lines.isEmpty()) { return; }
        Component content = Component.join(JoinConfiguration.newlines(), lines);
        body.add(info.icon() ? DialogBody.item(ChestRenderer.icon(paint, screen.icon()),
                DialogBody.plainMessage(content, layout.bodyWidth() - ICON_SPACE), false, false, 16, 16) : message(content));
    }

    private ActionButton navigation(String id, String key) {
        var look = layout.navigation().getOrDefault(id, DialogLayout.ButtonLook.NONE)
                .over(theme.buttons().getOrDefault(id, DialogLayout.ButtonLook.NONE));
        Component label = text("ui." + id);
        var title = look.label() == null ? label : paint.template(look.label(), screen, label);
        Component content = icon(look, Icon.named(id)).append(paint.line(title, "label"));
        return ActionButton.create(content, tooltip(paint.tooltip(look.tooltip(), screen, null, label)), width(look), click(key));
    }

    private Component icon(DialogLayout.ButtonLook look, @Nullable Icon fallback) {
        String icon = look.icon();
        if (icon == null || icon.equals("@icon")) { return fallback == null ? Component.empty() : paint.sprite(fallback); }
        if (icon.isEmpty()) { return Component.empty(); }
        return icon.startsWith("@") ? paint.sprite(Icon.named(icon.substring(1))) : paint.sprite(icon);
    }

    private int width(DialogLayout.ButtonLook look) { return look.width() == null ? layout.buttonWidth() : look.width(); }

    private static @Nullable Component tooltip(List<Component> lines) {
        return lines.isEmpty() ? null : Component.join(JoinConfiguration.newlines(), lines);
    }

    private ActionButton button(DialogArrangement.Shown shown, String key) {
        var button = shown.button();
        String state = button == null ? "" : button.state();
        boolean blocked = button != null && button.blocked() != null;
        var defaults = theme.buttons().getOrDefault(shown.id(), DialogLayout.ButtonLook.NONE).with(state, blocked);
        if (button != null && button.entry()) {
            defaults = defaults.over(theme.buttons().getOrDefault("entry", DialogLayout.ButtonLook.NONE).with(state, blocked));
        }
        var look = (button != null && button.entry() ? shown.look() : shown.look().with(state, blocked)).over(defaults);
        Paint context = button == null ? paint : paint.element(button, state, form);
        String color = blocked ? "blocked" : switch (button == null ? Element.Tone.NORMAL : button.tone()) {
            case NORMAL -> "label";
            case PRIMARY -> "primary";
            case DANGER -> "danger";
        };
        var original = button == null ? Component.text(shown.id()) : button.label();
        var label = look.label() == null ? original : context.template(look.label(), screen, original);
        var icon = icon(look, button == null ? null : button.icon());
        var mark = paint.theme().mark(state);
        List<Component> lines = new ArrayList<>();
        if (layout.iconsOnly() && (!icon.equals(Component.empty()) || !mark.equals(Component.empty()))) {
            lines.add(paint.line(label, color));
            label = Component.empty();
            if (!mark.equals(Component.empty())) { icon = Component.empty(); }
        }
        context.tooltip(look.tooltip(), screen, button, original).forEach(line -> lines.add(paint.line(line, "text")));
        if (blocked && (look.tooltip() == null || !look.tooltip().isEmpty() && look.tooltip().stream()
                .noneMatch(row -> row.visible(context.variables()) && row.text().contains("<reason>")))) {
            lines.add(paint.line(text("ui.blocked", arg("reason", button.blocked())), "bad"));
        }
        return ActionButton.create(icon.append(mark).append(paint.line(label, color)), tooltip(lines), width(look), shown.interactive() ? click(key) : null);
    }

    private DialogAction click(String id) {
        return DialogAction.customClick(CALLBACK, BinaryTagHolder.binaryTagHolder(
                "{" + TOKEN + ":\"" + token + "\"," + BUTTON + ":\"" + id + "\"}"));
    }

    private Component inputLabel(Element.Field field, DialogLayout.Field style) {
        Paint context = paint.element(field, field.state(), form);
        Component label = style.label() == null ? field.label() : context.template(style.label(), screen, field.label());
        String description = style.description();
        Component about = description == null || description.equals("<about>") ? Component.join(JoinConfiguration.separator(Component.space()), field.about())
                : context.template(description, screen, field.label());
        if (!about.equals(Component.empty())) {
            return paint.translate(text("ui.input_label", arg("label", label), arg("description", paint.line(about, "muted"))));
        }
        return paint.line(label, "label");
    }

    private DialogInput input(Element.Field field, DialogLayout.Field style, Component label) {
        String value = form.text(field.id());
        int width = style.width() == null ? Math.min(layout.bodyWidth(), 300) : style.width();
        return switch (field.input()) {
            case Input.Text(int maxLength, boolean multiline, _) -> {
                TextDialogInput.Builder input = DialogInput.text(field.id(), label).width(width).initial(value).maxLength(maxLength);
                yield (multiline && style.type() != DialogLayout.Widget.TEXT
                        ? input.multiline(TextDialogInput.MultilineOptions.create(style.rows(), style.height())) : input).build();
            }
            case Input.Number(long min, long max, long step, var durations) when durations.isEmpty() && style.type() != DialogLayout.Widget.NUMBER && max > min
                    && min >= -16777216 && max <= 16777216 && (max - min) / step <= 1000 && (max - min) % step == 0
                    && (form.number(field.id()) - min) % step == 0 ->
                    DialogInput.numberRange(field.id(), label, min, max).step((float) step).initial((float) form.number(field.id())).width(width).build();
            case Input.Number _, Input.Amount _ -> DialogInput.text(field.id(), label).width(width).initial(value).maxLength(Math.max(32, value.length())).build();
            case Input.Choice(List<Input.Option> options) -> DialogInput.singleOption(field.id(), label, options.stream().map(option -> {
                String alias = style.options().get(option.value());
                Component name = alias == null ? paint.translate(option.label()) : paint.template(alias, screen, option.label());
                return SingleOptionDialogInput.OptionEntry.create(option.value(), name, option.value().equals(value));
            }).toList()).width(width).build();
            case Input.Toggle _ -> DialogInput.bool(field.id(), label).initial(form.on(field.id())).build();
        };
    }

    /// 读取表单项的值；对话框里没有这一项时为 `null`。
    static @Nullable String read(DialogResponseView response, Element.Field field) {
        if (field.input() instanceof Input.Toggle) {
            Boolean value = response.getBoolean(field.id());
            return value == null ? null : value.toString();
        }
        String text = response.getText(field.id());
        if (text != null || !(field.input() instanceof Input.Number)) { return text; }
        Float number = response.getFloat(field.id());
        return number == null || !Float.isFinite(number) ? null : BigDecimal.valueOf(number).toPlainString();
    }
}
