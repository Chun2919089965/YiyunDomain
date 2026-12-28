/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.mail;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/// 通知的内容：翻译键和参数，显示时才按收件人的语言渲染。
///
/// 参数带类型，平台层据此把玩家 UUID 显示为名字、把时间显示为相对时间。领地同时保存当时的名称，删除之后仍能显示。
public record Notice(String key, Map<String, String> arguments) {

    public Notice {
        Objects.requireNonNull(key, "key");
        arguments = Collections.unmodifiableMap(new LinkedHashMap<>(arguments));
    }

    public static Notice of(String key) {
        return new Notice(key, Map.of());
    }

    public Notice domain(Domain domain) {
        return with("domain", "domain:" + domain.id() + ":" + domain.name());
    }

    public Notice player(String name, UUID player) {
        return with(name, "player:" + player);
    }

    public Notice money(String name, Money amount) {
        return with(name, "money:" + amount.amount().toPlainString());
    }

    public Notice time(String name, Instant at) {
        return with(name, "time:" + at.toEpochMilli());
    }

    public Notice flag(FlagKey flag) {
        return with("flag", "flag:" + flag.asString());
    }

    /// 另一个翻译键，例如操作名称。
    public Notice term(String name, String key) {
        return with(name, "term:" + key);
    }

    public Notice text(String name, String value) {
        return with(name, "text:" + value);
    }

    private Notice with(String name, String value) {
        Map<String, String> copy = new LinkedHashMap<>(arguments);
        copy.put(name, value);
        return new Notice(key, copy);
    }
}
