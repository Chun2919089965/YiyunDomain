package cn.chlchun.yiyundomain.paper.ui.page;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.paper.ui.Click;
import org.junit.jupiter.api.Test;

class RuleEntriesTest {
    @Test
    void cyclesBothWaysAndResetsIndependentlyOfTheEffectiveRule() {
        assertEquals(TriState.ALLOW, RuleEntries.next(TriState.INHERIT, Click.LEFT));
        assertEquals(TriState.DENY, RuleEntries.next(TriState.INHERIT, Click.RIGHT));
        for (TriState current : TriState.values()) {
            assertEquals(current, RuleEntries.next(RuleEntries.next(current, Click.LEFT), Click.RIGHT));
            assertEquals(TriState.INHERIT, RuleEntries.next(current, Click.SHIFT_LEFT));
        }
    }
}
