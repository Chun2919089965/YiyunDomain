package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.session.PlayerNames;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

final class BorderScene {
    record Shape(DomainId id, Paint paint, DomainShape geometry) {
        Cuboid bounds() { return geometry.envelope(); }
    }
    record Title(String name, @Nullable String display, UUID owner, String playerName) {}

    private @Nullable Object revision;
    private @Nullable Object directory;
    private long refreshAt = Long.MAX_VALUE;
    private List<DomainId> shown = List.of();
    private List<DomainId> cued = List.of();
    List<Shape> frames = List.of();
    List<Shape> nearby = List.of();
    List<Title> titles = List.of();

    void clear() {
        revision = directory = null;
        shown = cued = List.of();
        frames = nearby = List.of();
        titles = List.of();
    }

    void update(DomainSnapshot snapshot, PlayerNames names, UUID world, UUID player, List<DomainId> full, List<DomainId> auto, boolean labels) {
        Object nameRevision = labels && !full.isEmpty() ? names.revision() : null;
        if (revision == snapshot.revision() && shown == full && cued == auto && directory == nameRevision
                && (refreshAt == Long.MAX_VALUE || System.currentTimeMillis() < refreshAt)) {
            return;
        }
        refreshAt = Long.MAX_VALUE;
        revision = snapshot.revision();
        directory = nameRevision;
        shown = full;
        cued = auto;
        List<Title> text = new ArrayList<>();
        frames = keep(frames, shapes(snapshot, world, player, full, labels ? names : null, text));
        nearby = keep(nearby, shapes(snapshot, world, player, auto, null, text));
        titles = keep(titles, text);
    }

    private static <T> List<T> keep(List<T> before, List<T> next) {
        return before.equals(next) ? before : List.copyOf(next);
    }

    private List<Shape> shapes(DomainSnapshot snapshot, UUID world, UUID player, List<DomainId> ids,
                                      @Nullable PlayerNames names, List<Title> text) {
        List<Shape> shapes = new ArrayList<>(ids.size());
        for (DomainId id : ids) {
            Domain domain = snapshot.domain(id);
            if (domain != null && domain.world().equals(world)) {
                Paint paint = Paint.of(snapshot, domain, player);
                if (paint == Paint.SALE) {
                    var deadline = snapshot.record(id).sale().expiresAt();
                    if (deadline != null) { refreshAt = Math.min(refreshAt, deadline.toEpochMilli()); }
                }
                shapes.add(new Shape(id, paint, domain.shape()));
                if (names != null) {
                    text.add(new Title(domain.name(), domain.displayName(), domain.owner(), names.name(domain.owner())));
                }
            }
        }
        return shapes;
    }
}
