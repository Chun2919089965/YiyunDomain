package cn.chlchun.yiyundomain.core.edit;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public final class RegionDraft {
    public enum Operation { ADD, CUT, RESIZE }

    private final ArrayDeque<DomainShape> undo = new ArrayDeque<>();
    private final ArrayDeque<DomainShape> redo = new ArrayDeque<>();
    private final UUID world;
    private final @Nullable DomainId domain;
    private final long version;
    private final Draft.@Nullable Parent parent;
    private DomainShape shape;
    private @Nullable Operation operation;
    private int part;

    public RegionDraft(UUID world, @Nullable DomainId domain, long version, DomainShape shape, Draft.@Nullable Parent parent) {
        this.world = world;
        this.domain = domain;
        this.version = version;
        this.shape = shape;
        this.parent = parent;
    }

    public static RegionDraft edit(Domain current) {
        return new RegionDraft(current.world(), current.id(), current.version(), current.shape(), null);
    }

    public static RegionDraft restore(Draft saved) {
        var data = Objects.requireNonNull(saved.workspace());
        return new RegionDraft(saved.world(), saved.domain(), saved.baseVersion(), data.shape(), data.parent());
    }

    public Draft save() { return new Draft(world, domain, version, shape.envelope(), new Draft.Workspace(shape, parent)); }
    public UUID world() { return world; }
    public @Nullable DomainId domain() { return domain; }
    public long version() { return version; }
    public Draft.@Nullable Parent parent() { return parent; }
    public DomainShape shape() { return shape; }
    public @Nullable Operation operation() { return operation; }
    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public void start(Operation next, int region) {
        if (next == Operation.RESIZE) { shape.region(region); }
        operation = next;
        part = region;
    }

    public void stop() { operation = null; }

    public @Nullable RegionView resizing() {
        return operation == Operation.RESIZE ? shape.region(part) : null;
    }

    public boolean overlapsAnother(Cuboid selection) {
        if (operation != Operation.RESIZE) { return false; }
        Cuboid bounds = shape.flat() ? selection.withHeight(shape.envelope().minY(), shape.envelope().maxY()) : selection;
        return shape.regions().stream().anyMatch(other -> other.id() != part && other.bounds().intersects(bounds));
    }

    public boolean isUnchangedResize(Cuboid selection) {
        return operation == Operation.RESIZE && shape.region(part).bounds().equals(selection);
    }

    public DomainShape preview(Cuboid selection) {
        return switch (Objects.requireNonNull(operation)) {
            case ADD -> shape.addUncovered(selection);
            case CUT -> shape.subtract(selection);
            case RESIZE -> shape.resize(part, selection);
        };
    }

    public void stage(DomainShape next) {
        if (!shape.equals(next)) {
            if (undo.size() >= 100) { undo.removeFirst(); }
            undo.addLast(shape);
            shape = next;
            redo.clear();
        }
        stop();
    }

    public void undo() {
        if (canUndo()) { redo.addLast(shape); shape = undo.removeLast(); }
        stop();
    }

    public void redo() {
        if (canRedo()) { undo.addLast(shape); shape = redo.removeLast(); }
        stop();
    }

    public static DomainShape clip(DomainShape source, DomainShape parent) {
        if (source.flat() && !parent.flat()) { throw new IllegalArgumentException("Flat child requires a flat parent"); }
        var pieces = new ArrayList<RegionView>();
        for (var part : source.regions()) {
            for (var limit : parent.regions()) {
                Cuboid box = part.bounds();
                Cuboid common = box.intersection(parent.flat() ? limit.bounds().withHeight(box.minY(), box.maxY()) : limit.bounds());
                if (common == null) { continue; }
                if (pieces.size() >= DomainShape.MAX_REGIONS) { throw new IllegalArgumentException("Too many fragments"); }
                pieces.add(new RegionView(pieces.size() + 1, part.name(), common));
            }
        }
        return new DomainShape(pieces, pieces.size() + 1, source.flat()).optimize();
    }
}
