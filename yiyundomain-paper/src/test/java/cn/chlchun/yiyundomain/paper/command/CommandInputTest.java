/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.paper.command.CommandInput.FaceStep;
import cn.chlchun.yiyundomain.paper.command.CommandInput.SubjectText;
import cn.chlchun.yiyundomain.paper.command.LimitCommands.Creation;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandInputTest {

    @Test
    void createsLowercaseProfilesAndNeverOverwritesOtherSpellings(@TempDir Path folder) throws Exception {
        var vip = new Creation("VIP", "DeFaUlT");
        assertNull(vip.problem("default"::equals));
        vip.write(folder);
        var original = Files.readString(folder.resolve("vip.yml"));
        assertTrue(original.contains("extends: \"default\""));
        assertTrue(original.contains("- yiyundomain.limit.vip"));
        assertThrows(FileAlreadyExistsException.class, () -> new Creation("Vip", "staff").write(folder));
        assertEquals(original, Files.readString(folder.resolve("vip.yml")));
        var child = new Creation("SVip", "VIP");
        assertNull(child.problem(List.of("default", "vip")::contains));
        child.write(folder);
        assertTrue(Files.readString(folder.resolve("svip.yml")).contains("extends: \"vip\""));
        Files.writeString(folder.resolve("Staff.yml"), "priority: 12");
        assertThrows(FileAlreadyExistsException.class, () -> new Creation("STAFF", "default").write(folder));
        assertEquals("priority: 12", Files.readString(folder.resolve("Staff.yml")));
    }

    @Test
    void createsProfilesWithPlusAndHyphenAndKeepsParentName(@TempDir Path folder) throws Exception {
        var parent = new Creation("VIP+", "default");
        assertNull(parent.problem("default"::equals));
        parent.write(folder);
        assertTrue(Files.readString(folder.resolve("vip+.yml")).contains("- yiyundomain.limit.vip+"));
        var child = new Creation("VIP-Plus++", "ViP+");
        assertNull(child.problem(List.of("default", "vip+")::contains));
        child.write(folder);
        assertTrue(Files.readString(folder.resolve("vip-plus++.yml")).contains("extends: \"vip+\""));
    }

    @Test
    void distinguishesInvalidReservedDuplicateAndMissingParent() {
        var loaded = List.of("default", "vip");
        for (String invalid : List.of("", "_vip", "-vip", "+vip", "vip.yml", "../vip", "vip+/x", "会员", "K", "a".repeat(65))) {
            assertEquals("limits.invalid_name", new Creation(invalid, "default").problem(loaded::contains), invalid);
        }
        assertNull(new Creation("A_1-".repeat(16), "DEFAULT").problem(loaded::contains));
        assertEquals("limits.reserved", new Creation("DEFAULT", "default").problem(loaded::contains));
        assertEquals("limits.exists", new Creation("vIp", "default").problem(loaded::contains));
        assertEquals("limits.parent_missing", new Creation("SVIP", "Missing").problem(loaded::contains));
    }

    @Test
    void parsesSeveralFacesAtOnce() {
        assertEquals(List.of(new FaceStep(Face.EAST, 5), new FaceStep(Face.NORTH, -3), new FaceStep(Face.UP, 2)),
                CommandInput.steps("east +5 north -3  up 2"));
        for (String invalid : new String[] {"", "east", "east x", "sideways 3", "east 5 north", "east 999999999"}) {
            assertEquals(List.of(), CommandInput.steps(invalid), invalid);
        }
    }

    @Test
    void separatesTheSubjectFromTheDomainName() {
        assertEquals(new SubjectText(null, "", ""), CommandInput.subject(""));
        assertEquals(new SubjectText("guest", "", "城镇"), CommandInput.subject("guest 城镇"));
        assertEquals(new SubjectText("player", "Bob", "town"), CommandInput.subject("player:Bob town"));
        assertEquals(new SubjectText(null, "", "town"), CommandInput.subject("town"));
    }
}
