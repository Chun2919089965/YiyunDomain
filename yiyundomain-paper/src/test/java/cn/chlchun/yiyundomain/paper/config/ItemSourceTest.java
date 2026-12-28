/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Objects;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

class ItemSourceTest {

    @Test
    void customItemsKeepTheirId() {
        assertEquals("default:topaz", Objects.requireNonNull(ItemSource.parse("craftengine:default:topaz")).custom());
        assertEquals("my_pack:tools/axe", Objects.requireNonNull(ItemSource.parse("craftengine:my_pack:tools/axe")).custom());
    }

    @Test
    void malformedIdsAreRejected() {
        for (String text : List.of("craftengine:", "craftengine:topaz", "craftengine:Default:Topaz", "craftengine:a:b c", "craftengine::x")) {
            assertNull(ItemSource.parse(text), text);
        }
    }

    @Test
    void airIsNotAnItem() {
        assertNull(ItemSource.parse("AIR"));
        assertEquals(Material.NETHER_STAR, Objects.requireNonNull(ItemSource.parse("NETHER_STAR")).material());
    }
}
