/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.nms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.nms.NmsSelector.Candidate;
import cn.chlchun.yiyundomain.nms.NmsSelector.Selection;
import java.util.List;
import org.junit.jupiter.api.Test;

class NmsSelectorTest {

    public static final class Working implements NmsAccess {
        @Override
        public String minecraftVersion() {
            return "26.1.2";
        }

        @Override
        public int protocolVersion() {
            return 1;
        }

        @Override
        public Overlay overlay(org.bukkit.entity.Player player) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void selfTest() {
        }
    }

    public static final class Newer implements NmsAccess {
        @Override
        public String minecraftVersion() {
            return "26.3";
        }

        @Override
        public int protocolVersion() {
            return 3;
        }

        @Override
        public Overlay overlay(org.bukkit.entity.Player player) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void selfTest() {
        }
    }

    public static final class Broken implements NmsAccess {
        @Override
        public String minecraftVersion() {
            return "?";
        }

        @Override
        public int protocolVersion() {
            return 0;
        }

        @Override
        public Overlay overlay(org.bukkit.entity.Player player) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void selfTest() {
            throw new NoSuchFieldError("BLOCK_DISPLAY");
        }
    }

    private static final List<Candidate> CANDIDATES = List.of(
            new Candidate("26.1", Working.class.getName()),
            new Candidate("26.3", Newer.class.getName()));

    private static Selection select(String version, List<Candidate> candidates) {
        return NmsSelector.select(version, NmsSelectorTest.class.getClassLoader(), candidates);
    }

    @Test
    void picksNewestImplementationNotAboveServerVersion() {
        assertEquals(Working.class, ((Selection.Selected) select("26.1.2", CANDIDATES)).access().getClass());
        assertEquals(Working.class, ((Selection.Selected) select("26.2", CANDIDATES)).access().getClass(), "26.2 复用 26.1 的实现");
        assertEquals(Newer.class, ((Selection.Selected) select("26.4.1", CANDIDATES)).access().getClass());
    }

    @Test
    void degradesWhenNothingFitsOrSelfTestFails() {
        assertInstanceOf(Selection.Degraded.class, select("26.0", CANDIDATES));
        assertInstanceOf(Selection.Degraded.class, select("26.1.2", List.of(new Candidate("26.1", "missing.Impl"))));
        Selection broken = select("26.1.2", List.of(new Candidate("26.1", Broken.class.getName())));
        assertTrue(((Selection.Degraded) broken).reason().contains("BLOCK_DISPLAY"));
    }

    @Test
    void comparesDottedVersions() {
        assertTrue(NmsSelector.compareVersions("26.1", "26.1.2") < 0);
        assertTrue(NmsSelector.compareVersions("26.2", "26.1.2") > 0);
        assertEquals(0, NmsSelector.compareVersions("26.2-pre1", "26.2"));
        assertEquals(0, NmsSelector.compareVersions("26.1.0", "26.1"));
    }

    @Test
    void registeredImplementationsAreOrderedAndNamedConsistently() {
        for (Candidate candidate : NmsSelector.IMPLEMENTATIONS) {
            String suffix = "v" + candidate.minimumVersion().replace('.', '_');
            assertTrue(candidate.className().contains("." + suffix + "."), candidate.className());
        }
    }
}
