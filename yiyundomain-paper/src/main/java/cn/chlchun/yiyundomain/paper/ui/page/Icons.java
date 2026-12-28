/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.paper.ui.Icon;

/// 页面用到的图标，名称对应主题里的 `icons`。`UiConfigTest` 检查两套界面都写全了。
public final class Icons {

    static final Icon HOME = Icon.named("home");
    static final Icon SUBDOMAIN = Icon.named("subdomain");
    static final Icon FROZEN = Icon.named("frozen");
    static final Icon ARCHIVED = Icon.named("archived");
    static final Icon CREATE = Icon.named("create");
    static final Icon WAND = Icon.named("wand");
    static final Icon HERE = Icon.named("here");
    static final Icon INBOX = Icon.named("inbox");
    static final Icon SALE = Icon.named("sale");
    static final Icon RENT = Icon.named("rent");
    static final Icon TEMPLATE = Icon.named("template");
    static final Icon MAP = Icon.named("map");
    static final Icon PREFERENCES = Icon.named("preferences");
    static final Icon MORE = Icon.named("more");
    static final Icon SERVER = Icon.named("server");
    static final Icon ADMIN = Icon.named("admin");
    static final Icon MEMBERS = Icon.named("members");
    static final Icon ADD = Icon.named("add");
    static final Icon REMOVE = Icon.named("remove");
    static final Icon ROLES = Icon.named("roles");
    static final Icon RULES = Icon.named("rules");
    static final Icon ENVIRONMENT = Icon.named("environment");
    static final Icon PRESET = Icon.named("preset");
    static final Icon APPEARANCE = Icon.named("appearance");
    static final Icon RESIZE = Icon.named("resize");
    static final Icon TELEPORT = Icon.named("teleport");
    static final Icon SPAWN = Icon.named("spawn");
    static final Icon BORDER = Icon.named("border");
    static final Icon UPKEEP = Icon.named("upkeep");
    static final Icon DELETE = Icon.named("delete");
    static final Icon LEAVE = Icon.named("leave");
    static final Icon CONFIRM = Icon.named("confirm");
    static final Icon SEARCH = Icon.named("search");
    static final Icon FILTER = Icon.named("filter");
    static final Icon SORT = Icon.named("sort");
    static final Icon EDIT = Icon.named("edit");
    static final Icon MANAGER = Icon.named("manager");
    static final Icon TIME = Icon.named("time");
    static final Icon SEND = Icon.named("send");
    static final Icon HEIGHT = Icon.named("height");
    static final Icon TERRAIN = Icon.named("terrain");
    static final Icon MAXIMIZE = Icon.named("maximize");
    static final Icon UNDO = Icon.named("undo");
    static final Icon REDO = Icon.named("redo");
    static final Icon RESET = Icon.named("reset");
    static final Icon FACE = Icon.named("face");
    static final Icon INHERIT = Icon.named("inherit");
    static final Icon LIMIT = Icon.named("limit");
    static final Icon TRANSFER = Icon.named("transfer");
    static final Icon SAVE = Icon.named("save");
    static final Icon HELP = Icon.named("help");
    static final Icon SOUND = Icon.named("greeting");

    private Icons() {
    }

    /// 领地的图标：主人自选的优先，否则按状态和层级。
    static Icon of(Domain domain) {
        String chosen = domain.appearance().icon();
        return switch (domain.state()) {
            case FROZEN -> FROZEN;
            case ARCHIVED -> ARCHIVED;
            case ACTIVE -> chosen != null ? Icon.of(chosen) : domain.isTopLevel() ? HOME : SUBDOMAIN;
        };
    }
}
