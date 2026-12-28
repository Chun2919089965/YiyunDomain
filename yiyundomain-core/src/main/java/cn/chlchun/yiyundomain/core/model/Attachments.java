/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/// 附属插件按命名空间挂在领地上的数据。不可变。
///
/// 跟随领地的生命周期：删除时清理，归档时保留，修改时随领地版本号跨服同步。
public record Attachments(Map<String, Map<String, String>> data) {

    public static final Attachments EMPTY = new Attachments(Map.of());

    /// 单个值的最大长度（字符数）。
    public static final int MAX_VALUE_LENGTH = 16 * 1024;

    public Attachments {
        Map<String, Map<String, String>> copy = new HashMap<>();
        data.forEach((namespace, values) -> {
            if (!values.isEmpty()) {
                copy.put(namespace, Map.copyOf(values));
            }
        });
        data = Map.copyOf(copy);
    }

    public Optional<String> get(String namespace, String key) {
        return Optional.ofNullable(data.getOrDefault(namespace, Map.of()).get(key));
    }

    public Attachments put(String namespace, String key, String value) {
        if (value.length() > MAX_VALUE_LENGTH) {
            throw new IllegalArgumentException("附加数据过大: " + namespace + "/" + key);
        }
        Map<String, Map<String, String>> copy = new HashMap<>(data);
        Map<String, String> values = new HashMap<>(copy.getOrDefault(namespace, Map.of()));
        values.put(key, value);
        copy.put(namespace, values);
        return new Attachments(copy);
    }

    public Attachments remove(String namespace, String key) {
        Map<String, String> existing = data.get(namespace);
        if (existing == null || !existing.containsKey(key)) {
            return this;
        }
        Map<String, Map<String, String>> copy = new HashMap<>(data);
        Map<String, String> values = new HashMap<>(existing);
        values.remove(key);
        copy.put(namespace, values);
        return new Attachments(copy);
    }
}
