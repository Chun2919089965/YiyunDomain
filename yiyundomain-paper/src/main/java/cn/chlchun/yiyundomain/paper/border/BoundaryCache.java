package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.core.geometry.ShapeBoundary;
import java.util.LinkedHashMap;

final class BoundaryCache {
    private final LinkedHashMap<DomainShape, ShapeBoundary> shapes = new LinkedHashMap<>(64, 0.75f, true);
    private int segments;

    ShapeBoundary get(DomainShape shape) {
        synchronized (shapes) {
            var hit = shapes.get(shape);
            if (hit != null) { return hit; }
        }
        var built = ShapeBoundary.of(shape.regions().stream().map(RegionView::bounds).toList());
        synchronized (shapes) {
            var previous = shapes.putIfAbsent(shape, built);
            if (previous != null) { return previous; }
            segments += built.walls().size() + built.ridges().size();
            while (shapes.size() > 512 || segments > 65536 && shapes.size() > 1) {
                var removed = shapes.pollFirstEntry().getValue();
                segments -= removed.walls().size() + removed.ridges().size();
            }
        }
        return built;
    }
}
