/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// 玩家填写的文字只能带颜色和样式。
class PlayerTextTest {

    private static String shown(String source) {
        return GsonComponentSerializer.gson().serialize(Component.text("[").append(Texts.playerText(source)).compact());
    }

    @Test
    void stylesStillWork() {
        assertEquals(Component.text("hi", NamedTextColor.RED), Texts.playerText("<red>hi"));
        assertEquals(Component.text("a < b"), Texts.playerText("a < b"));
    }

    /// CraftEngine 会替换发出去的文字里的这些标签，变量标签还能读出别人的信息。
    @ParameterizedTest
    @ValueSource(strings = {"<papi:player_ip>", "<image:default:icons:0:0>", "<red>x<glyph:a:b>", "\\<papi:player_ip>",
            "<<reset>papi:player_ip>", "<global:x>", "<l10n:x>", "<shift:100>", "<offset:1>"})
    void packetTagsAreInert(String source) {
        String shown = shown(source);
        assertFalse(shown.matches("(?s).*<(papi|image|glyph|global|l10n|shift|offset):.*"), shown);
    }
}
