package cn.chlchun.yiyundomain.paper.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.DomainPlayers.Selection;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import cn.chlchun.yiyundomain.paper.editor.EditorState.UndoAction;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;

class EditorStateTest {
    @Test
    void resizeStopsAtTheMenuBaselineAndResumedDraftsKeepTheirBounds() {
        var state = new EditorState();
        var domain = Fixtures.top("home", Fixtures.ALICE, new Cuboid(1, 1, 1, 4, 4, 4));
        var changed = new Cuboid(1, 1, 1, 6, 4, 4);
        state.edit = EditSession.of(domain);
        assertEquals(UndoAction.BACK, state.undoAction());
        state.edit.set(changed);
        assertEquals(UndoAction.STEP, state.undoAction());
        var visits = new ArrayList<String>();
        state.leave(() -> visits.add("edit"));
        assertEquals(UndoAction.BACK, state.undoAction());
        state.edit.set(domain.bounds());
        assertEquals(UndoAction.STEP, state.undoAction());
        assertTrue(state.edit.undo());
        assertTrue(state.edit.canUndo());
        assertEquals(UndoAction.BACK, state.undoAction());
        assertTrue(state.goBack());
        assertFalse(state.goBack());
        assertEquals(1, visits.size());
        assertEquals(changed, state.edit.draft());

        state.edit = EditSession.resume(domain, changed, domain.version());
        assertFalse(state.edit.canUndo());
        assertEquals(UndoAction.BACK, state.undoAction());
        assertEquals(changed, state.drafts().getFirst().bounds());
        state.requested = new EditorState.Requested(state.edit, _ -> {});
        assertEquals(UndoAction.EMPTY, state.undoAction());
    }

    @Test
    void onlyFreeSelectionsAreClearedWhenUndoRunsOut() {
        var state = new EditorState();
        var parent = Fixtures.top("home", Fixtures.ALICE, new Cuboid(0, 0, 0, 8, 8, 8));
        state.selection = EditSession.selection(parent.world(), new Cuboid(1, 1, 1, 4, 4, 4));
        assertEquals(UndoAction.CLEAR, state.undoAction());
        state.requested = new EditorState.Requested(state.selection, _ -> {});
        assertEquals(UndoAction.EMPTY, state.undoAction());
        state.finish(null);
        state.binding = Draft.Parent.of(parent);
        assertEquals(UndoAction.BACK, state.undoAction());
        state.clearSelection();
        state.pending = new EditorState.Pending(new EditorState.Corner(parent.world(), 1, 1, 1), true);
        assertEquals(UndoAction.CLEAR, state.undoAction());
        state.clearSelection();
        assertEquals(UndoAction.BACK, state.undoAction());
    }

    @Test
    void cancellingOneRegionDoesNotUndoEarlierChangesOrDropTheParent() {
        var state = new EditorState();
        var bounds = new Cuboid(1, 1, 1, 4, 4, 4);
        var parent = Fixtures.top("home", Fixtures.ALICE, new Cuboid(0, 0, 0, 20, 20, 20));
        var shape = DomainShape.of(bounds).add("wing", new Cuboid(6, 1, 1, 9, 4, 4));
        var work = new RegionDraft(parent.world(), null, 0, shape, Draft.Parent.of(parent));
        state.regions = work;
        work.stage(shape.rename(2, "earlier"));
        work.stage(work.shape().rename(2, "later"));
        work.undo();
        var before = work.save();
        work.start(RegionDraft.Operation.RESIZE, 1);
        state.selection = EditSession.selection(parent.world(), bounds);
        var expanded = new Cuboid(1, 1, 1, 5, 4, 4);
        state.selection.set(expanded);
        assertFalse(work.overlapsAnother(expanded));
        assertTrue(work.overlapsAnother(new Cuboid(1, 1, 1, 6, 4, 4)));
        state.finishRegion(null);
        assertEquals(List.of(before), state.drafts());
        assertEquals(Draft.Parent.of(parent), state.binding());
        assertTrue(work.canUndo());
        assertTrue(work.canRedo());
        assertTrue(state.active() == null && work.operation() == null);
        work.start(RegionDraft.Operation.RESIZE, 1);
        state.selection = EditSession.selection(parent.world(), expanded);
        state.finishRegion(work.preview(expanded));
        assertFalse(work.canRedo());
        assertEquals(expanded, work.shape().region(1).bounds());
        work.undo();
        assertEquals(before, work.save());
    }

    @Test
    void keepingAChangedDraftResumesItsMenuOnlyOnceAndNeverForAnotherSelection() {
        var state = new EditorState();
        var bounds = new Cuboid(1, 1, 1, 4, 4, 4);
        state.regions = new RegionDraft(Fixtures.WORLD, null, 0, DomainShape.of(bounds), null);
        state.regions.stage(state.regions.shape().rename(1, "keep"));
        var visits = new ArrayList<String>();
        state.keep(() -> visits.add("regions"));
        assertEquals(UndoAction.BACK, state.undoAction());
        assertTrue(state.resumeKept());
        assertFalse(state.resumeKept());
        assertEquals(UndoAction.REGION_STEP, state.undoAction());
        state.discard();
        state.selection = EditSession.selection(Fixtures.WORLD, bounds);
        state.keep(() -> visits.add("create"));
        state.selection = EditSession.selection(Fixtures.WORLD, bounds);
        assertFalse(state.resumeKept());
        assertEquals(List.of("regions"), visits);
    }

    @Test
    void previewReturnsWithoutConsumingHistoryOrReplacingASelection() {
        var state = new EditorState();
        var bounds = new Cuboid(1, 1, 1, 4, 4, 4);
        var work = new RegionDraft(Fixtures.WORLD, null, 0, DomainShape.of(bounds), null);
        work.stage(work.shape().rename(1, "first"));
        state.regions = work;
        state.previewRegions(work, _ -> {});
        state.leave(state::returned);
        assertEquals(UndoAction.BACK, state.undoAction());
        assertTrue(state.returnToPage());
        assertEquals(UndoAction.REGION_STEP, state.undoAction());
        assertTrue(work.canUndo());
        state.discard();
        state.selection = EditSession.selection(work.world(), bounds);
        var saved = state.drafts();
        state.previewRegions(work, _ -> {});
        assertSame(work, state.visibleRegions());
        assertEquals(saved, state.drafts());
        state.returned();
        assertFalse(state.previewing());
        assertEquals(saved, state.drafts());
    }

    @Test
    void existingRegionPicksNeverBecomePersistentDrafts() {
        var state = new EditorState();
        var bounds = new Cuboid(1, 1, 1, 4, 4, 4);
        state.regions = RegionDraft.edit(Fixtures.top("home", Fixtures.ALICE, bounds));
        for (var operation : RegionDraft.Operation.values()) {
            state.regions.start(operation, 1);
            state.selection = EditSession.selection(Fixtures.WORLD, bounds);
            assertTrue(state.drafts().isEmpty());
            state.finishRegion(null);
        }
    }

    @Test
    void resizingOneRegionRestoresTheMenuAndOnlyPersistsAppliedGeometry() {
        var state = new EditorState();
        var world = UUID.randomUUID();
        var original = new Cuboid(1, 1, 1, 4, 4, 4);
        var changed = new Cuboid(1, 1, 1, 6, 4, 4);
        var work = new RegionDraft(world, null, 0, DomainShape.of(original), Draft.Parent.of(null));
        state.regions = work;
        work.start(RegionDraft.Operation.RESIZE, 1);
        state.selection = EditSession.selection(world, original);
        var visits = new ArrayList<String>();
        state.leave(() -> visits.add("region"));
        assertEquals(UndoAction.BACK, state.undoAction());
        assertTrue(work.isUnchangedResize(state.selection.draft()));
        state.selection.set(changed);
        assertEquals(UndoAction.STEP, state.undoAction());
        assertFalse(work.isUnchangedResize(state.selection.draft()));
        assertEquals(1, state.drafts().size());
        assertEquals(original, RegionDraft.restore(state.drafts().getFirst()).shape().envelope());
        state.finishRegion(work.preview(changed));
        assertTrue(state.returnToPage());
        assertFalse(state.returnToPage());
        assertEquals(1, visits.size());
        assertEquals(changed, RegionDraft.restore(state.drafts().getFirst()).shape().envelope());
        assertEquals(UndoAction.REGION_STEP, state.undoAction());
        work.undo();
        assertEquals(UndoAction.BACK, state.undoAction());
        assertTrue(work.canRedo());
        state.discard();
        assertTrue(state.drafts().isEmpty());
    }

    @Test
    void observesOnlyTheLatestDraftAndDropsSnapshotsWhenNobodyListens() {
        var state = new EditorState();
        var world = UUID.randomUUID();
        var start = Cuboid.ofCorners(1, 1, 1, 3, 3, 3);
        var end = Cuboid.ofCorners(1, 1, 1, 8, 8, 8);
        var before = new ArrayList<Optional<Selection>>();
        var after = new ArrayList<Optional<Selection>>();
        BiConsumer<Optional<Selection>, Optional<Selection>> listener = (previous, current) -> {
            before.add(previous);
            after.add(current);
        };
        state.observeSelection(false, listener);
        state.selection = EditSession.selection(world, start);
        state.observeSelection(false, null);
        assertTrue(after.isEmpty());
        state.observeSelection(false, listener);
        state.observeSelection(false, listener);
        assertEquals(1, after.size());
        assertTrue(before.getFirst().isEmpty());
        assertSame(after.getFirst().orElseThrow(), state.snapshot(false));
        state.selection.set(Cuboid.ofCorners(1, 1, 1, 6, 6, 6));
        state.selection.set(end);
        state.observeSelection(false, listener);
        assertEquals(start, before.getLast().orElseThrow().bounds());
        assertEquals(end, after.getLast().orElseThrow().bounds());
        state.clearSelection();
        state.observeSelection(false, listener);
        state.observeSelection(false, listener);
        assertEquals(3, after.size());
        assertEquals(end, before.getLast().orElseThrow().bounds());
        assertTrue(after.getLast().isEmpty());
        state.selection = EditSession.selection(world, start);
        state.observeSelection(false, listener);
        state.observeSelection(false, null);
        state.observeSelection(false, listener);
        assertEquals(5, after.size());
        assertTrue(before.getLast().isEmpty());
        state.observeSelection(true, listener);
        state.observeSelection(true, listener);
        assertEquals(6, after.size());
        assertTrue(after.getLast().orElseThrow().shape().contains(2, 1000, 2));
    }
}
