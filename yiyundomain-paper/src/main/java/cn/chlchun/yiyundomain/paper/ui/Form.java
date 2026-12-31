/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;

import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.paper.text.Messages;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 一个页面上正在填写的内容。换页、切换渲染器时保留。
public final class Form {

    /// 限制位数，避免 `1e999999999` 这类输入展开成巨大的数字。
    private static final Pattern NUMBER = Pattern.compile("[+-]?\\d{1,20}(\\.\\d{1,10})?");

    private final Map<String, String> values = new HashMap<>();
    private final Set<String> initialized = new HashSet<>();

    boolean initial(Element.Field field, @Nullable String suggested) {
        if (!initialized.add(field.id()) || suggested == null) { return false; }
        String previous = text(field.id());
        return accept(field, suggested) == null && !previous.equals(text(field.id()));
    }

    /// 第一次显示时填入默认值。
    void init(String id, String value) {
        values.putIfAbsent(id, value);
    }

    public void set(String id, String value) {
        initialized.add(id);
        values.put(id, value);
    }

    /// 丢弃填写的内容，下次显示时重新取默认值。
    public void clear() {
        values.clear();
        initialized.clear();
    }

    public String text(String id) {
        return values.getOrDefault(id, "").trim();
    }

    public boolean on(String id) {
        return Boolean.parseBoolean(values.get(id));
    }

    public long number(String id) {
        return Long.parseLong(values.getOrDefault(id, "0"));
    }

    public Money money(String id) {
        return new Money(new BigDecimal(values.getOrDefault(id, "0")));
    }

    /// @throws NumberFormatException 不是普通写法的数字
    public static BigDecimal parse(String value) {
        if (!value.isEmpty() && !NUMBER.matcher(value).matches()) {
            throw new NumberFormatException(value);
        }
        return value.isEmpty() ? BigDecimal.ZERO : new BigDecimal(value);
    }

    /// 接收玩家输入的内容。
    ///
    /// @return 不合要求时的说明，原来的值不变
    @Nullable Component accept(Element.Field field, String raw) {
        String value = raw.trim();
        switch (field.input()) {
            case Input.Text(int maxLength, _, _) -> {
                if (value.length() > maxLength) {
                    return Messages.text("ui.input.too_long", arg("field", field.label()), arg("max", maxLength));
                }
            }
            case Input.Number(long min, long max, _, var durations) when !durations.isEmpty() -> {
                var minutes = cn.chlchun.yiyundomain.paper.config.Durations.parse(value, 60_000, (int) min, (int) max);
                if (minutes.isEmpty()) { return Messages.text("ui.duration.range", arg("min", min), arg("max", max)); }
                value = Integer.toString(minutes.getAsInt());
            }
            case Input.Number(long min, long max, _, _) -> {
                try {
                    long number = parse(value).setScale(0, RoundingMode.HALF_UP).longValueExact();
                    if (number < min || number > max) {
                        return Messages.text("ui.input.range", arg("field", field.label()), arg("min", min), arg("max", max));
                    }
                    value = Long.toString(number);
                } catch (ArithmeticException | NumberFormatException _) {
                    return Messages.text("ui.input.not_a_number", arg("field", field.label()));
                }
            }
            case Input.Amount(Money max, _) -> {
                try {
                    BigDecimal amount = parse(value);
                    if (amount.signum() < 0 || amount.compareTo(max.amount()) > 0 || amount.stripTrailingZeros().scale() > Money.SCALE) {
                        return Messages.text("ui.input.amount", arg("field", field.label()), arg("max", max.amount().toPlainString()));
                    }
                    value = amount.toPlainString();
                } catch (NumberFormatException _) {
                    return Messages.text("ui.input.not_a_number", arg("field", field.label()));
                }
            }
            case Input.Choice(List<Input.Option> options) -> {
                String chosen = value;
                if (options.stream().noneMatch(option -> option.value().equals(chosen))) {
                    return Messages.text("ui.input.invalid_choice", arg("field", field.label()));
                }
            }
            case Input.Toggle _ -> value = Boolean.toString(Boolean.parseBoolean(value));
        }
        set(field.id(), value);
        return null;
    }

    /// 箱子里点击表单项：数字加减、选项循环、开关翻转。文本不在这里处理。
    void adjust(Element.Field field, Click click) {
        switch (field.input()) {
            case Input.Number(_, _, _, var durations) when !durations.isEmpty() -> {
                int next = OptionWindow.next(durations.indexOf((int) number(field.id())), durations.size(), click);
                set(field.id(), Integer.toString(durations.get(next)));
            }
            case Input.Number(long min, long max, long step, _) ->
                    set(field.id(), Long.toString(Math.clamp(number(field.id()) + step * click.step(), min, max)));
            case Input.Amount(Money max, long step) -> {
                BigDecimal amount = money(field.id()).amount().add(BigDecimal.valueOf(step * click.step()));
                set(field.id(), amount.max(BigDecimal.ZERO).min(max.amount()).toPlainString());
            }
            case Input.Choice choice -> {
                if (choice.options().size() <= 1) { return; }
                int index = OptionWindow.next(choice.index(text(field.id())), choice.options().size(), click);
                set(field.id(), choice.options().get(index).value());
            }
            case Input.Toggle _ -> set(field.id(), Boolean.toString(!on(field.id())));
            case Input.Text _ -> { }
        }
    }

    /// 显示给玩家看的当前值。
    Component display(Element.Field field) {
        String value = text(field.id());
        return switch (field.input()) {
            case Input.Number(_, _, _, var durations) when !durations.isEmpty() -> Input.Number.duration(number(field.id()));
            case Input.Choice(List<Input.Option> options) -> options.stream().filter(option -> option.value().equals(value))
                    .map(Input.Option::label).findFirst().orElse(Messages.text("ui.no_choice"));
            case Input.Toggle _ -> Messages.text(on(field.id()) ? "ui.on" : "ui.off");
            default -> value.isEmpty() ? Messages.text("ui.empty_value") : Component.text(value);
        };
    }
}
