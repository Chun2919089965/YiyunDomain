/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

/// 玩家的个人偏好，保存在玩家资料里。
///
/// @param ui        使用哪一套界面
/// @param borders   靠近领地边界时是否自动显示边界
/// @param greetings 进出领地时是否显示提示
/// @param terrain   查看和编辑边界时的地形描边偏好
public record Preferences(Ui ui, boolean borders, boolean greetings, Terrain terrain, String language, Labels labels) {

    /// 界面偏好；`AUTO` 跟随服务器默认。
    public enum Ui {
        AUTO,
        CHEST,
        DIALOG
    }

    public enum Terrain { AUTO, ON, OFF }
    public enum Labels { FULL, COMPACT, OFF }

    public static final Preferences DEFAULT = new Preferences(Ui.AUTO, true, true);

    public Preferences(Ui ui, boolean borders, boolean greetings) {
        this(ui, borders, greetings, Terrain.AUTO);
    }

    public Preferences(Ui ui, boolean borders, boolean greetings, Terrain terrain) {
        this(ui, borders, greetings, terrain, "auto");
    }

    public Preferences(Ui ui, boolean borders, boolean greetings, Terrain terrain, String language) {
        this(ui, borders, greetings, terrain, language, Labels.FULL);
    }

    public Preferences {
        if (terrain == null) { terrain = Terrain.AUTO; }
        if (labels == null) { labels = Labels.FULL; }
        if (language == null || !language.matches("auto|[a-z]{2,3}_[A-Z]{2}")) { language = "auto"; }
    }

    public Preferences withUi(Ui ui) {
        return new Preferences(ui, borders, greetings, terrain, language, labels);
    }

    public Preferences withBorders(boolean borders) {
        return new Preferences(ui, borders, greetings, terrain, language, labels);
    }

    public Preferences withGreetings(boolean greetings) {
        return new Preferences(ui, borders, greetings, terrain, language, labels);
    }

    public Preferences withTerrain(Terrain terrain) {
        return new Preferences(ui, borders, greetings, terrain, language, labels);
    }

    public Preferences withLanguage(String language) {
        return new Preferences(ui, borders, greetings, terrain, language, labels);
    }

    public Preferences withLabels(Labels labels) {
        return new Preferences(ui, borders, greetings, terrain, language, labels);
    }
}
