/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.rules;

import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/// 领地名称规则（唯一性由快照判断）。正则可在配置中修改。
///
/// 默认：1–32 个字符，只允许字母（含中文）、数字、`_` 和 `-`，不允许空格。
public record NamePolicy(Pattern pattern, int maxLength) {

    public static final NamePolicy DEFAULT = new NamePolicy(Pattern.compile("[\\p{L}\\p{N}_-]+"), 32);

    public NamePolicy {
        Objects.requireNonNull(pattern, "pattern");
        if (maxLength < 1) {
            throw new IllegalArgumentException("名称最大长度至少为 1");
        }
    }

    /// 名称不合法时返回原因的翻译键。
    public Optional<String> validate(String name) {
        if (name.isEmpty()) {
            return Optional.of("yiyundomain.name.empty");
        }
        if (name.codePointCount(0, name.length()) > maxLength) {
            return Optional.of("yiyundomain.name.too_long");
        }
        if (!pattern.matcher(name).matches()) {
            return Optional.of("yiyundomain.name.invalid_characters");
        }
        return Optional.empty();
    }
}
