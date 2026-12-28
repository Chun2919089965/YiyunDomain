/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.flag;

import java.util.Objects;
import java.util.regex.Pattern;

/// 带命名空间的 flag 键，例如 `yiyundomain:container.chest`、`myaddon:spell`。
///
/// 路径中的 `.` 只是命名习惯；flag 树的父子关系由 [FlagSpec#parent()] 显式声明，
/// 所以附属的 flag 也可以挂在内置 flag 下面。
///
/// @param namespace 命名空间，小写字母、数字、`_`、`-`、`.`
/// @param path      路径，由 `.` 分隔的若干段，每段为小写字母、数字、`_`、`-`
public record FlagKey(String namespace, String path) implements Comparable<FlagKey> {

    /// 本体内置 flag 的命名空间。
    public static final String BUILTIN_NAMESPACE = "yiyundomain";

    private static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern PATH = Pattern.compile("[a-z0-9_-]+(\\.[a-z0-9_-]+)*");

    public FlagKey {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(path, "path");
        if (namespace.length() + 1 + path.length() > 96) {
            throw new IllegalArgumentException("flag 完整名称不能超过 96 个字符");
        }
        if (!NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException("非法的 flag 命名空间: " + namespace);
        }
        if (!PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("非法的 flag 路径: " + path);
        }
    }

    public static FlagKey of(String namespace, String path) {
        return new FlagKey(namespace, path);
    }

    /// 内置命名空间 `yiyundomain` 下的 flag 键。
    public static FlagKey builtin(String path) {
        return new FlagKey(BUILTIN_NAMESPACE, path);
    }

    /// 解析 `namespace:path` 形式的字符串。
    ///
    /// @throws IllegalArgumentException 格式不合法
    public static FlagKey parse(String text) {
        int colon = text.indexOf(':');
        if (colon <= 0 || colon == text.length() - 1) {
            throw new IllegalArgumentException("flag 键必须是 namespace:path 形式: " + text);
        }
        return new FlagKey(text.substring(0, colon), text.substring(colon + 1));
    }

    public String asString() {
        return namespace + ':' + path;
    }

    @Override
    public int compareTo(FlagKey other) {
        int byNamespace = namespace.compareTo(other.namespace);
        return byNamespace != 0 ? byNamespace : path.compareTo(other.path);
    }

    @Override
    public String toString() {
        return asString();
    }
}
