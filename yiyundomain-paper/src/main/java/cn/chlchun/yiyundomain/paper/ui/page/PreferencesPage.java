/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.Locale;

/// 个人设置。
public final class PreferencesPage extends Page {

    @Override
    public String id() {
        return "preferences";
    }

    @Override
    public Screen render(View view) {
        Preferences now = view.preferences();
        Screen.Builder screen = Screen.of(this, text("ui.preferences.title"), Icons.PREFERENCES);
        screen.info(text("ui.preferences.info"));
        if (view.allowUiSwitch()) { screen.choice("ui", Icons.APPEARANCE, now.ui(), List.of(Preferences.Ui.values()),
                value -> text("ui.preferences.ui." + value.name().toLowerCase(Locale.ROOT))).desc(); }
        else { screen.button("ui", Icons.APPEARANCE).blocked(text("ui.need.permission")); }
        screen.toggle("borders", Icons.BORDER, now.borders()).desc();
        terrain(screen, view.terrainOutline(), now.terrain());
        screen.choice("labels", Icons.BORDER, now.labels(), List.of(Preferences.Labels.values()),
                value -> text("ui.preferences.labels." + value.name().toLowerCase(Locale.ROOT))).desc();
        screen.toggle("greetings", Icons.SOUND, now.greetings()).desc();
        if (view.dialog()) {
            screen.button("apply", Icons.CONFIRM).label(text("ui.choice.apply")).primary().on((current, _) -> save(current));
        }
        return screen.build();
    }

    private static void terrain(Screen.Builder screen, BorderConfig.TerrainOutline config, Preferences.Terrain preference) {
        boolean holding = config.enabled(preference, BorderConfig.Scene.HOLDING_TOOL);
        boolean manual = config.enabled(preference, BorderConfig.Scene.MANUAL);
        boolean editing = config.enabled(preference, BorderConfig.Scene.EDITING);
        Screen.Builder.Item item = config.allowPlayerOverride()
                ? screen.choice("terrain", Icons.TERRAIN, preference, List.of(Preferences.Terrain.values()),
                        value -> text("ui.preferences.terrain." + value.name().toLowerCase(Locale.ROOT)))
                : screen.button("terrain", Icons.TERRAIN).blocked(text("ui.preferences.terrain.locked"));
        item.desc().state(holding || manual || editing)
                .line(text(holding ? "ui.preferences.terrain.holding.on" : "ui.preferences.terrain.holding.off"))
                .line(text(manual ? "ui.preferences.terrain.manual.on" : "ui.preferences.terrain.manual.off"))
                .line(text(editing ? "ui.preferences.terrain.editing.on" : "ui.preferences.terrain.editing.off"));
    }

    @Override
    protected void changed(View view, String field) {
        save(view);
    }

    private void save(View view) {
        view.act((platform, player) -> {
            Preferences current = view.preferences();
            Preferences.Terrain terrain = current.terrain();
            if (platform.settings().borders().terrainOutline().allowPlayerOverride() && !form().text("terrain").isEmpty()) {
                terrain = Preferences.Terrain.valueOf(form().text("terrain"));
            }
            Preferences.Labels labels = form().text("labels").isEmpty() ? current.labels() : Preferences.Labels.valueOf(form().text("labels"));
            Preferences next = new Preferences(view.allowUiSwitch() ? Preferences.Ui.valueOf(form().text("ui")) : current.ui(),
                    form().on("borders"), form().on("greetings"), terrain, current.language(), labels);
            if (!current.equals(next)) { platform.sessions().preferences(player, next); }
            form().clear();
            if (current.ui() != next.ui()) { platform.ui().reopen(player); }
            else { view.refresh(); }
        });
    }
}
