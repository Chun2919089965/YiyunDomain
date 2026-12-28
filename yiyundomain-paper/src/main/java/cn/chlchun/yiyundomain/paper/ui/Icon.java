/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 元素的图标：下面三项只有一项不为空。
///
/// @param name 主题的 `icons` 里的名称，服主可以换成别的物品
/// @param item 固定的物品，例如权限项和领地自选的图标，写法见 [cn.chlchun.yiyundomain.paper.config.ItemSource]
/// @param head 显示这名玩家的头颅
public record Icon(@Nullable String name, @Nullable String item, @Nullable UUID head, @Nullable Look appearance, @Nullable String dialog) {

    public Icon(@Nullable String name, @Nullable String item, @Nullable UUID head) {
        this(name, item, head, null, null);
    }

    public static Icon of(String item) {
        return new Icon(null, item, null);
    }

    public static Icon named(String name) {
        return new Icon(name, null, null);
    }

    public static Icon head(UUID player) {
        return new Icon(null, null, player);
    }
}
