/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import org.jspecify.annotations.Nullable;

/// 领地外观：图标、描述、进出消息。文本都是 MiniMessage 源码，由平台层解析。
public record Appearance(
        @Nullable String icon,
        @Nullable String description,
        @Nullable String enterMessage,
        @Nullable String leaveMessage,
        MapLook map) {

    public record MapLook(String label, String fill, String stroke, int opacity, boolean hidden, boolean hideOwner,
                          boolean hideDescription, boolean hideMembers, java.util.@Nullable UUID publishedBy) {
        public MapLook(String label, String fill, String stroke, int opacity, boolean hidden, boolean hideOwner,
                       boolean hideDescription, boolean hideMembers) {
            this(label, fill, stroke, opacity, hidden, hideOwner, hideDescription, hideMembers, null);
        }
        public static final MapLook DEFAULT = new MapLook("", "", "", -1, false, false, false, false);

        public MapLook {
            if (label.length() > 64 || !color(fill) || !color(stroke) || opacity < -1 || opacity > 100) {
                throw new IllegalArgumentException("Invalid map appearance");
            }
        }

        private static boolean color(String value) { return value.isEmpty() || value.matches("#[0-9a-fA-F]{6}"); }
    }

    public Appearance {
        if (map == null) { map = MapLook.DEFAULT; }
    }

    public Appearance withMap(MapLook next) { return new Appearance(icon, description, enterMessage, leaveMessage, next); }

    public Appearance(@Nullable String icon, @Nullable String description, @Nullable String enterMessage, @Nullable String leaveMessage) {
        this(icon, description, enterMessage, leaveMessage, MapLook.DEFAULT);
    }

    public static final Appearance EMPTY = new Appearance(null, null, null, null);
}
