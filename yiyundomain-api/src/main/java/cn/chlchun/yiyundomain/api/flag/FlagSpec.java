/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.flag;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/// 一个 flag 的注册信息。只能在插件引导阶段注册。
///
/// @param key            带命名空间的键
/// @param kind           环境类或权限类
/// @param parent         flag 树中的父节点，可空；父子必须是同一种类
/// @param defaultValue   所有层都没有设置时的默认值
/// @param visibility     UI 中的可见级别
/// @param icon           UI 图标，原版物品键，例如 `minecraft:chest`，可空
/// @param translationKey 显示名的翻译键
public record FlagSpec(
        FlagKey key,
        FlagKind kind,
        @Nullable FlagKey parent,
        boolean defaultValue,
        FlagVisibility visibility,
        @Nullable String icon,
        String translationKey,
        boolean grant,
        @Nullable FlagCategory category) {

    public FlagSpec {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(translationKey, "translationKey");
        if (grant && (kind != FlagKind.PRIVILEGE || parent != null)) {
            throw new IllegalArgumentException("授予型权限必须是独立的玩家权限: " + key);
        }
        if (key.equals(parent)) {
            throw new IllegalArgumentException("flag 不能以自己为父节点: " + key);
        }
    }

    public static Builder privilege(FlagKey key) {
        return new Builder(key, FlagKind.PRIVILEGE);
    }

    public static Builder grant(FlagKey key) {
        Builder builder = privilege(key);
        builder.grant = true;
        return builder;
    }

    public static Builder environment(FlagKey key) {
        return new Builder(key, FlagKind.ENVIRONMENT);
    }

    /// [FlagSpec] 的构建器。默认值为拒绝、可见级别为 [FlagVisibility#ADVANCED]、
    /// 翻译键为 `<namespace>.flag.<path>`。
    public static final class Builder {
        private final FlagKey key;
        private final FlagKind kind;
        private @Nullable FlagKey parent;
        private boolean defaultValue;
        private boolean grant;
        private @Nullable FlagCategory category;
        private FlagVisibility visibility = FlagVisibility.ADVANCED;
        private @Nullable String icon;
        private @Nullable String translationKey;

        private Builder(FlagKey key, FlagKind kind) {
            this.key = Objects.requireNonNull(key, "key");
            this.kind = kind;
        }

        public Builder parent(@Nullable FlagKey parent) {
            this.parent = parent;
            return this;
        }

        public Builder defaultValue(boolean defaultValue) {
            this.defaultValue = defaultValue;
            return this;
        }

        public Builder visibility(FlagVisibility visibility) {
            this.visibility = Objects.requireNonNull(visibility, "visibility");
            return this;
        }

        public Builder icon(@Nullable String icon) {
            this.icon = icon;
            return this;
        }

        public Builder translationKey(String translationKey) {
            this.translationKey = Objects.requireNonNull(translationKey, "translationKey");
            return this;
        }

        public Builder category(FlagCategory category) {
            this.category = Objects.requireNonNull(category);
            return this;
        }

        public FlagSpec build() {
            String translation = translationKey != null
                    ? translationKey
                    : key.namespace() + ".flag." + key.path();
            return new FlagSpec(key, kind, parent, defaultValue, visibility, icon, translation, grant, category);
        }
    }
}
