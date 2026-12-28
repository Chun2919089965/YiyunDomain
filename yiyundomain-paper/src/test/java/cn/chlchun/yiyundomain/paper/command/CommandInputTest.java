/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.paper.command.CommandInput.FaceStep;
import cn.chlchun.yiyundomain.paper.command.CommandInput.SubjectText;
import java.util.List;
import org.junit.jupiter.api.Test;

class CommandInputTest {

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
