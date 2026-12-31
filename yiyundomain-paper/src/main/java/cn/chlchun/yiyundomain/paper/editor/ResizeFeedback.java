package cn.chlchun.yiyundomain.paper.editor;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.paper.border.Outline;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

record ResizeFeedback(List<Cuboid> added, List<Cuboid> removed, boolean flat, @Nullable Face face, int steps) {
    static @Nullable ResizeFeedback between(@Nullable Cuboid original, Cuboid draft, boolean flat) {
        if (original == null) { return null; }
        if (flat) { draft = draft.withHeight(original.minY(), original.maxY()); }
        if (original.equals(draft)) { return null; }
        Face moved = null;
        for (Face side : Face.values()) {
            if (flat && side.axis() == Axis.Y || original.coordinate(side) == draft.coordinate(side)) { continue; }
            if (moved != null) { moved = null; break; }
            moved = side;
        }
        int steps = moved == null ? 0 : (draft.coordinate(moved) - original.coordinate(moved)) * moved.direction();
        return new ResizeFeedback(DomainShape.of(original).uncovered(draft), DomainShape.of(draft).uncovered(original), flat, moved, steps);
    }

    void draw(Outline outline) {
        added.forEach(piece -> outline.change(piece, flat, true));
        removed.forEach(piece -> outline.change(piece, flat, false));
    }

    long measure(List<Cuboid> pieces) {
        return pieces.stream().mapToLong(piece -> flat ? piece.area() : piece.volume()).sum();
    }

    Component status() {
        Component line = face == null ? Component.empty() : text(steps > 0 ? "wand.delta.expand" : "wand.delta.shrink",
                arg("face", text("face." + face.name().toLowerCase(Locale.ROOT))), arg("steps", Math.abs(steps)));
        if (!added.isEmpty()) { line = line.append(text(flat ? "wand.delta.add_area" : "wand.delta.add_volume", arg("count", measure(added)))); }
        if (!added.isEmpty() && !removed.isEmpty()) { line = line.append(Component.text(" · ")); }
        if (!removed.isEmpty()) { line = line.append(text(flat ? "wand.delta.remove_area" : "wand.delta.remove_volume", arg("count", measure(removed)))); }
        return line;
    }
}
