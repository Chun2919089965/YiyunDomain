/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import java.util.Map;
import org.spongepowered.configurate.ConfigurationNode;

/// `ui/dialog/theme.yml`：对话框界面的外观。
///
/// @param buttons 在所有页面都生效的按钮外观，例如返回和翻页
record DialogTheme(Theme base, Map<String, DialogLayout.ButtonLook> buttons) {

    static DialogTheme load(String file, ConfigurationNode root) throws ConfigException {
        var theme = new DialogTheme(Theme.load(file, root), Map.copyOf(DialogLayout.buttons(file, root)));
        for (var pair : theme.buttons().entrySet()) { DialogContract.icon(file, "buttons." + pair.getKey(), pair.getValue(), theme); }
        return theme;
    }
}
