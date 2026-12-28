/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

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
/// 所有按钮共用一个回调键，数据里带上窗口编号和元素 ID，点击由 [Ui] 统一处理：不为每个按钮注册回调，不会累积。
final class DialogRenderer {

    static final Key CALLBACK = Key.key("yiyundomain", "ui");
    static final String TOKEN = "yd_token";
    static final String BUTTON = "yd_button";
    static final String BACK = "@back";
    static final String PREVIOUS = "@previous";
    static final String NEXT = "@next";
    /// 页首图标和它右边的间隔（像素）。
    private static final int ICON_SPACE = 24;

    private final Paint paint;
    private final DialogTheme theme;
    private final DialogLayout layout;
    private final Screen screen;
    private final Form form;
    private final int token;

    DialogRenderer(Paint paint, DialogTheme theme, DialogLayout layout, Screen screen, Form form, int token) {
        this.paint = paint;
        this.theme = theme;
        this.layout = layout;
        this.screen = screen;
        this.form = form;
        this.token = token;
    }

    static int pages(DialogLayout layout, Screen screen) {
        return screen.entries() == null ? 1 : Math.max(1, Math.ceilDiv(screen.entries().size(), layout.pageSize()));
    }

    Dialog render(int page, boolean root, @Nullable Component notice, boolean failed) {
        int pages = pages(layout, screen);
        Component title = layout.title() == null ? paint.line(screen.title(), "title")
                : paint.template(layout.title(), screen, screen.title());
        if (pages > 1 && (layout.title() == null || !layout.title().contains("<page>"))) {
            title = title.append(paint.translate(text("ui.page_of", arg("page", page + 1), arg("pages", pages))));
        }
        List<DialogBody> body = new ArrayList<>();
        if (notice != null) {
            body.add(DialogBody.plainMessage(paint.line(text(failed ? "ui.notice.failed" : "ui.notice.done",
                    arg("message", notice)), failed ? "bad" : "good"), layout.bodyWidth()));
        }
        if (Screen.requiresSummary(screen.id()) && layout.body().stream().noneMatch(DialogLayout.Body.Info.class::isInstance)) { info(body); }
        for (DialogLayout.Body part : layout.body()) {
            switch (part) {
                case DialogLayout.Body.Info _ -> info(body);
                case DialogLayout.Body.Text(String text) -> body.add(DialogBody.plainMessage(
                        paint.template(text, screen, screen.title()), layout.bodyWidth()));
                case DialogLayout.Body.Item(Look look) -> body.add(DialogBody.item(ChestRenderer.stack(paint, look, null),
                        null, false, !Boolean.TRUE.equals(look.hideTooltip()), 16, 16));
            }
        }
        List<Element> entries = screen.entries() == null ? List.of() : screen.entries();
        if (screen.entries() != null && entries.isEmpty() && screen.empty() != null) {
            body.add(DialogBody.plainMessage(paint.line(screen.empty(), "muted"), layout.bodyWidth()));
        }
        List<ActionButton> buttons = new ArrayList<>();
        screen.elements().stream().filter(this::isFirst).forEach(element -> buttons.add(button(element)));
        entries.subList(Math.min(entries.size(), page * layout.pageSize()), Math.min(entries.size(), (page + 1) * layout.pageSize()))
                .forEach(entry -> buttons.add(button(entry)));
        // 列表占不满最后一行时补空按钮会很难看，所以翻页按钮紧跟在列表后面。
        if (page > 0) {
            buttons.add(navigation(PREVIOUS, Icon.named("previous"), text("ui.previous")));
        }
        if (page < pages - 1) {
            buttons.add(navigation(NEXT, Icon.named("next"), text("ui.next")));
        }
        List<DialogInput> inputs = new ArrayList<>();
        List<Element> last = new ArrayList<>();
        for (Element element : screen.elements()) {
            if (layout.hidden().contains(element.id()) || isFirst(element)) {
                continue;
            }
            switch (element) {
                case Element.Field field when field.input() instanceof Input.Choice choice && choice.options().size() <= 1 ->
                        body.add(DialogBody.plainMessage(paint.line(text("ui.choice.title", arg("label", inputLabel(field)),
                                arg("value", form.display(field))), "text"), layout.bodyWidth()));
                case Element.Field field -> {
                    inputs.add(input(field));
                    for (Component fact : field.facts()) {
                        body.add(DialogBody.plainMessage(paint.line(fact, "muted"), layout.bodyWidth()));
                    }
                }
                // 有风险的操作总在最后，不会夹在常用的按钮中间。
                case Element.Button button when button.tone() == Element.Tone.DANGER -> last.add(button);
                case Element.Button button -> buttons.add(button(button));
            }
        }
        last.forEach(element -> buttons.add(button(element)));
        DialogBase base = DialogBase.builder(title).externalTitle(title)
                .canCloseWithEscape(layout.closeWithEscape()).pause(false).afterAction(DialogBase.DialogAfterAction.NONE)
                .body(body).inputs(inputs).build();
        ActionButton exit = navigation(BACK, root ? Icon.named("close") : Icon.named("back"),
                text(root ? "ui.close" : "ui.back"));
        DialogType type = buttons.isEmpty() ? DialogType.notice(exit)
                : DialogType.multiAction(buttons, exit, Math.min(layout.columns(), buttons.size()));
        return Dialog.create(factory -> factory.empty().base(base).type(type));
    }

    private void info(List<DialogBody> body) {
        if (screen.info().isEmpty()) {
            return;
        }
        Component lines = Component.join(JoinConfiguration.newlines(), screen.info().stream()
                .map(line -> paint.line(line.text(), "text")).toList());
        body.add(layout.infoIcon() ? DialogBody.item(ChestRenderer.icon(paint, screen.icon()),
                DialogBody.plainMessage(lines, layout.bodyWidth() - ICON_SPACE), false, false, 16, 16)
                : DialogBody.plainMessage(lines, layout.bodyWidth()));
    }

    private boolean isFirst(Element element) {
        return element instanceof Element.Button && layout.first().contains(element.id()) && !layout.hidden().contains(element.id());
    }

    private ActionButton navigation(String id, Icon icon, Component label) {
        DialogLayout.ButtonLook look = look(id.substring(1));
        Component tooltip = look.tooltip() == null ? null : Component.join(JoinConfiguration.newlines(), paint.lines(look.tooltip(), screen, label, List.of()));
        return ActionButton.create(icon(look, icon).append(paint.line(label(look, label), "label")), tooltip, width(look), click(id));
    }

    /// 页面自己的改动优先，没有时用主题里的。返回和翻页写作 `back`、`previous`、`next`。
    private DialogLayout.ButtonLook look(String id) {
        DialogLayout.ButtonLook own = layout.buttons().getOrDefault(id, DialogLayout.ButtonLook.NONE);
        return own.over(theme.buttons().getOrDefault(id, DialogLayout.ButtonLook.NONE));
    }

    private Component icon(DialogLayout.ButtonLook look, Icon icon) {
        return look.icon() == null ? paint.sprite(icon) : look.icon().isEmpty() ? Component.empty() : paint.sprite(look.icon());
    }

    private Component label(DialogLayout.ButtonLook look, Component label) {
        return look.label() == null ? paint.translate(label) : paint.template(look.label(), screen, label);
    }

    private int width(DialogLayout.ButtonLook look) {
        return look.width() == null ? layout.buttonWidth() : look.width();
    }

    private ActionButton button(Element element) {
        Element.Button button = (Element.Button) element;
        String state = button.state();
        boolean blocked = button.blocked() != null;
        var look = layout.buttons().getOrDefault(button.id(), DialogLayout.ButtonLook.NONE).with(state, blocked);
        var defaults = theme.buttons().getOrDefault(button.id(), DialogLayout.ButtonLook.NONE).with(state, blocked);
        if (button.entry()) {
            look = look.over(layout.buttons().getOrDefault("entry", DialogLayout.ButtonLook.NONE).with(state, blocked));
            defaults = defaults.over(theme.buttons().getOrDefault("entry", DialogLayout.ButtonLook.NONE).with(state, blocked));
        }
        look = look.over(defaults);
        Paint context = paint.element(button, state, form);
        String color = button.blocked() != null ? "blocked" : switch (button.tone()) {
            case NORMAL -> "label";
            case PRIMARY -> "primary";
            case DANGER -> "danger";
        };
        Component icon = icon(look, button.icon());
        Component label = look.label() == null ? paint.translate(button.label()) : context.template(look.label(), screen, button.label());
        Component mark = paint.theme().mark(button.state());
        List<Component> tooltip = new ArrayList<>();
        if (layout.iconsOnly()) {
            // 只显示图标时，名称放进悬停提示。有文字标记的（例如方向箭头）只显示标记。
            tooltip.add(paint.line(label, color));
            label = Component.empty();
            icon = mark.equals(Component.empty()) ? icon : Component.empty();
        }
        var lines = look.tooltip() == null ? button.lines() : context.lines(look.tooltip(), screen, button.label(), button.lines());
        lines.forEach(line -> tooltip.add(paint.line(line, "text")));
        if (button.blocked() != null) {
            tooltip.add(paint.line(text("ui.blocked", arg("reason", button.blocked())), "bad"));
        }
        return ActionButton.create(icon.append(mark).append(paint.line(label, color)),
                tooltip.isEmpty() ? null : Component.join(JoinConfiguration.newlines(), tooltip),
                width(look),
                button.action() == null && button.blocked() == null ? null : click(button.id()));
    }

    private DialogAction click(String id) {
        return DialogAction.customClick(CALLBACK, BinaryTagHolder.binaryTagHolder(
                "{" + TOKEN + ":\"" + token + "\"," + BUTTON + ":\"" + id + "\"}"));
    }

    private Component inputLabel(Element.Field field) {
        var look = layout.inputs().get(field.id());
        if (look != null && look.label() != null) {
            return paint.element(field, field.state(), form).template(look.label(), screen, field.label());
        }
        Component label = paint.line(field.label(), "label");
        // 输入框没有悬停提示，说明写在标签后面。
        if (!field.about().isEmpty()) {
            label = paint.translate(text("ui.input_label", arg("label", label), arg("description", paint.line(field.about().getFirst(), "muted"))));
        }
        return label;
    }

    private DialogInput input(Element.Field field) {
        Component label = inputLabel(field);
        String value = form.text(field.id());
        var look = layout.inputs().get(field.id());
        int width = look == null || look.width() == null ? Math.min(layout.bodyWidth(), 300) : look.width();
        return switch (field.input()) {
            case Input.Text(int maxLength, boolean multiline, _) -> {
                TextDialogInput.Builder input = DialogInput.text(field.id(), label).width(width).initial(value).maxLength(maxLength);
                yield (multiline ? input.multiline(TextDialogInput.MultilineOptions.create(4, 60)) : input).build();
            }
            case Input.Number(long min, long max, long step) when (max - min) / step <= 100 && max > min ->
                    DialogInput.numberRange(field.id(), label, min, max).step((float) step).initial((float) form.number(field.id()))
                            .width(width).build();
            case Input.Number(long min, long max, _) -> DialogInput.text(field.id(), label).width(width).initial(value)
                    .maxLength(Math.max(12, value.length())).build();
            case Input.Amount(_, _) -> DialogInput.text(field.id(), label).width(width).initial(value)
                    .maxLength(Math.max(20, value.length())).build();
            case Input.Choice(List<Input.Option> options) -> DialogInput.singleOption(field.id(), label, options.stream()
                    .map(option -> SingleOptionDialogInput.OptionEntry.create(option.value(), paint.translate(option.label()),
                            option.value().equals(value))).toList()).width(width).build();
            case Input.Toggle _ -> DialogInput.bool(field.id(), label).initial(form.on(field.id())).build();
        };
    }

    /// 读取表单项的值；对话框里没有这一项时为 `null`。
    static @Nullable String read(DialogResponseView response, Element.Field field) {
        String text = response.getText(field.id());
        if (text != null) {
            return text;
        }
        if (field.input() instanceof Input.Toggle) {
            Boolean value = response.getBoolean(field.id());
            return value == null ? null : value.toString();
        }
        Float number = response.getFloat(field.id());
        return number == null ? null : BigDecimal.valueOf(number).toPlainString();
    }
}
