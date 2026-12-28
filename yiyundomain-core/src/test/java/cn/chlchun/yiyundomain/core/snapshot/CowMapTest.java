/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

class CowMapTest {

    @Test
    void editsDoNotLeakIntoPublishedMaps() {
        CowMap.Editor<String, Integer> editor = CowMap.<String, Integer>empty().edit();
        editor.put("a", 1);
        editor.put("b", 2);
        CowMap<String, Integer> first = editor.build();

        CowMap.Editor<String, Integer> second = first.edit();
        second.put("a", 10);
        second.remove("b");
        second.put("c", 3);
        CowMap<String, Integer> next = second.build();

        assertEquals(1, first.get("a"));
        assertEquals(2, first.get("b"));
        assertNull(first.get("c"));
        assertEquals(2, first.size());
        assertEquals(10, next.get("a"));
        assertNull(next.get("b"));
        assertEquals(2, next.size());
    }

    @Property(tries = 50)
    void behavesLikeAHashMap(@ForAll long seed) {
        Random random = new Random(seed);
        Map<Integer, Integer> model = new HashMap<>();
        CowMap<Integer, Integer> map = CowMap.empty();
        for (int round = 0; round < 30; round++) {
            CowMap.Editor<Integer, Integer> editor = map.edit();
            for (int op = 0; op < 40; op++) {
                int key = random.nextInt(2000);
                if (random.nextInt(3) == 0) {
                    editor.remove(key);
                    model.remove(key);
                } else {
                    editor.put(key, op);
                    model.put(key, op);
                }
            }
            map = editor.build();
            assertEquals(model.size(), map.size());
            for (int key = 0; key < 2000; key++) {
                assertEquals(model.get(key), map.get(key));
            }
        }
    }
}
