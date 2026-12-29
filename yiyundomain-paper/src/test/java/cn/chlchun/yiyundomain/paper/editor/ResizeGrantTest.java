package cn.chlchun.yiyundomain.paper.editor;

import static cn.chlchun.yiyundomain.core.testing.Fixtures.ALICE;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.NOW;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.box;
import static cn.chlchun.yiyundomain.core.testing.Fixtures.top;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Domain;
import org.junit.jupiter.api.Test;

final class ResizeGrantTest {
    private final Domain original = top("Town", ALICE, box(1, 1, 1, 10, 10, 10));
    private final EditorState state = new EditorState();

    @Test
    void limitedToTheOriginalEditVersionAndDeadline() {
        state.edit = EditSession.of(original);
        var grant = new EditorState.ResizeGrant(original.id(), original.version(), state.edit, null, 100);
        assertTrue(grant.matches(state, original, 99));
        assertFalse(grant.matches(state, original, 100));
        assertFalse(grant.matches(state, null, 50));
        assertFalse(grant.matches(state, top("Other", ALICE, original.bounds()), 50));
        var changed = original.withBounds(box(1, 1, 1, 15, 15, 15), NOW.plusSeconds(1));
        state.edit.rebase(changed);
        assertFalse(grant.matches(state, changed, 50));
        state.edit = EditSession.of(original);
        assertFalse(grant.matches(state, original, 50));
    }

    @Test
    void regionDraftCannotBeReplacedOrRestored() {
        state.regions = RegionDraft.edit(original);
        var grant = new EditorState.ResizeGrant(original.id(), original.version(), null, state.regions, 100);
        assertTrue(grant.matches(state, original, 1));
        state.regions = null;
        assertFalse(grant.matches(state, original, 2));
        state.regions = RegionDraft.edit(original);
        assertFalse(grant.matches(state, original, 3));
    }
}
