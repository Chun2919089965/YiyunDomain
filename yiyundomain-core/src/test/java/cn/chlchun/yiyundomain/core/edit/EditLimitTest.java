/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.edit;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.column;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.snapshot;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class EditLimitTest {

    /// 余额只够 150 格面积：面停在付得起的最远位置，并说明原因。
    @Test
    void facesStopWhereTheMoneyRunsOut() {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        FaceStop broke = new FaceStop.Balance(BigDecimal.ONE, BigDecimal.ZERO);
        FaceLimits limits = FaceLimits.of(snapshot(town), town, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD)
                .with(List.of(box -> box.area() > 150 ? broke : null));
        EditSession session = EditSession.of(town);
        assertEquals(broke, session.push(Face.EAST, 100, limits));
        assertEquals(column(0, 0, 14, 9), session.draft());
        assertNull(session.push(Face.WEST, -5, limits));
        assertEquals(column(5, 0, 14, 9), session.draft());
        session.fit(limits);
        assertTrue(session.draft().area() <= 150);
    }

    /// 已经超出时不能更远，但可以往回收。
    @Test
    void alreadyViolatedLimitsNeverTrapThePlayer() {
        Domain town = top("town", ALICE, column(0, 0, 9, 9));
        FaceStop broke = new FaceStop.Balance(BigDecimal.ONE, BigDecimal.ZERO);
        FaceLimits limits = FaceLimits.of(snapshot(town), town, LimitProfile.UNLIMITED, WorldBounds.OVERWORLD)
                .with(List.of(box -> box.area() > 50 ? broke : null));
        EditSession session = EditSession.of(town);
        assertEquals(broke, session.push(Face.EAST, 1, limits));
        assertEquals(town.bounds(), session.draft());
        assertNull(session.push(Face.EAST, -1, limits));
    }
}
