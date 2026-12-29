package cn.chlchun.yiyundomain.paper.protection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.paper.protection.ActionPolicy.Change;
import cn.chlchun.yiyundomain.paper.protection.ActionPolicy.CopperAction;
import cn.chlchun.yiyundomain.paper.protection.ActionPolicy.CopperTool;
import cn.chlchun.yiyundomain.paper.protection.ActionPolicy.Effect;
import org.junit.jupiter.api.Test;

final class ActionPolicyTest {
    @Test
    void copperGolemUsesTheActualHandAndState() {
        assertEquals(CopperAction.TAKE, ActionPolicy.copper(CopperTool.EMPTY, true, true, true));
        assertEquals(CopperAction.NONE, ActionPolicy.copper(CopperTool.EMPTY, false, false, true));
        assertEquals(CopperAction.MAINTAIN, ActionPolicy.copper(CopperTool.WAX, true, false, false));
        assertEquals(CopperAction.NONE, ActionPolicy.copper(CopperTool.WAX, true, true, false));
        assertEquals(CopperAction.MAINTAIN, ActionPolicy.copper(CopperTool.AXE, false, true, false));
        assertEquals(CopperAction.MAINTAIN, ActionPolicy.copper(CopperTool.AXE, true, false, true));
        assertEquals(CopperAction.NONE, ActionPolicy.copper(CopperTool.AXE, true, false, false));
        assertEquals(CopperAction.FALLBACK, ActionPolicy.copper(CopperTool.OTHER, true, false, true));
    }

    @Test
    void creationAndReplacementAreNotBreaks() {
        assertEquals(Change.PLACE, ActionPolicy.change(true, false, false, false));
        assertEquals(Change.BREAK, ActionPolicy.change(false, true, false, false));
        assertEquals(Change.REPLACE, ActionPolicy.change(false, false, false, false));
        assertEquals(Change.UPDATE, ActionPolicy.change(false, false, true, false));
        assertEquals(Change.TRAMPLE, ActionPolicy.change(false, false, false, true));
    }

    @Test
    void effectClassificationDependsOnRecipient() {
        assertFalse(ActionPolicy.harmful(Effect.HEAL, false, false));
        assertTrue(ActionPolicy.harmful(Effect.HEAL, true, true));
        assertTrue(ActionPolicy.harmful(Effect.HARM, false, false));
        assertFalse(ActionPolicy.harmful(Effect.HARM, true, true));
        assertFalse(ActionPolicy.harmful(Effect.POISON, false, true));
        assertTrue(ActionPolicy.harmful(Effect.POISON, true, false));
        assertTrue(ActionPolicy.harmful(Effect.NEGATIVE, true, true));
        assertFalse(ActionPolicy.harmful(Effect.OTHER, true, false));
    }
}
