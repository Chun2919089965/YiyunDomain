/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.storage;

import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.model.Appearance;
import cn.chlchun.yiyundomain.core.model.Preferences;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/// 数据库中 JSON 列的读写：外观、通知和偏好。历史记录见 [HistoryJson]。
final class RecordJson {
    private static final com.google.gson.Gson JSON = new com.google.gson.Gson();

    static @Nullable String workspace(cn.chlchun.yiyundomain.core.model.Draft.@Nullable Workspace data) {
        return data == null ? null : JSON.toJson(data);
    }

    static cn.chlchun.yiyundomain.core.model.Draft.@Nullable Workspace workspace(@Nullable String data) {
        return data == null ? null : JSON.fromJson(data, cn.chlchun.yiyundomain.core.model.Draft.Workspace.class);
    }

    static String map(Appearance.MapLook look) { return JSON.toJson(look); }

    static Appearance.MapLook map(@Nullable String value) {
        return value == null ? Appearance.MapLook.DEFAULT : JSON.fromJson(value, Appearance.MapLook.class);
    }

    private RecordJson() {
    }

    static String appearance(Appearance a) {
        if (Appearance.EMPTY.equals(a)) {
            return "{}";
        }
        JsonObject json = new JsonObject();
        add(json, "icon", a.icon());
        add(json, "description", a.description());
        add(json, "enter-message", a.enterMessage());
        add(json, "leave-message", a.leaveMessage());
        if (!a.map().equals(Appearance.MapLook.DEFAULT)) { json.add("map", JSON.toJsonTree(a.map())); }
        return json.toString();
    }

    static Appearance appearance(@Nullable String text) {
        if (text == null || text.isEmpty() || text.equals("{}")) {
            return Appearance.EMPTY;
        }
        JsonObject json = parse(text);
        return new Appearance(string(json, "icon"), string(json, "description"),
                string(json, "enter-message"), string(json, "leave-message"), map(json.has("map") ? json.get("map").toString() : null));
    }

    static String notice(Notice notice) {
        JsonObject json = new JsonObject();
        json.addProperty("key", notice.key());
        JsonObject arguments = new JsonObject();
        notice.arguments().forEach(arguments::addProperty);
        json.add("arguments", arguments);
        return json.toString();
    }

    static Notice notice(String text) {
        JsonObject json = parse(text);
        Map<String, String> arguments = new LinkedHashMap<>();
        json.getAsJsonObject("arguments").entrySet()
                .forEach(entry -> arguments.put(entry.getKey(), entry.getValue().getAsString()));
        return new Notice(json.get("key").getAsString(), arguments);
    }

    static String preferences(Preferences preferences) {
        JsonObject json = new JsonObject();
        json.addProperty("ui", preferences.ui().name());
        json.addProperty("borders", preferences.borders());
        json.addProperty("greetings", preferences.greetings());
        json.addProperty("terrain", preferences.terrain().name());
        json.addProperty("labels", preferences.labels().name());
        json.addProperty("language", preferences.language());
        return json.toString();
    }

    static Preferences preferences(@Nullable String text) {
        JsonObject json = parse(text);
        String ui = string(json, "ui");
        String terrain = string(json, "terrain");
        String labels = string(json, "labels");
        return new Preferences(ui == null ? Preferences.Ui.AUTO : Preferences.Ui.valueOf(ui), bool(json, "borders"),
                bool(json, "greetings"), terrain == null ? Preferences.Terrain.AUTO : Preferences.Terrain.valueOf(terrain), string(json, "language"),
                labels == null ? Preferences.Labels.FULL : Preferences.Labels.valueOf(labels));
    }

    private static JsonObject parse(@Nullable String text) {
        return text == null || text.isEmpty() ? new JsonObject() : JsonParser.parseString(text).getAsJsonObject();
    }

    private static void add(JsonObject json, String key, @Nullable String value) {
        if (value != null) {
            json.addProperty(key, value);
        }
    }

    private static @Nullable String string(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    /// 缺失时为 `true`：两项继承默认都是开启的。
    private static boolean bool(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value == null || value.getAsBoolean();
    }
}
