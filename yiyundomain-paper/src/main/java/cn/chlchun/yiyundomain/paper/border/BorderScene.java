package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.session.PlayerNames;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class BorderScene {
    record Shape(DomainId id, Paint paint, DomainShape geometry) {
        Cuboid bounds() { return geometry.envelope(); }
    }
    record Offer(Money price, @Nullable Duration period, long refreshAt) {}
    record Title(Component name, UUID owner, String playerName, @Nullable Component parent, @Nullable Offer offer) {}

    static @Nullable Offer offer(DomainRecord record, UUID player, Instant now) {
        if (record.invitedPlayer() != null || !record.offeredTo(player, now)) { return null; }
        var sale = record.sale();
        if (sale != null) {
            return new Offer(sale.price(), null, sale.expiresAt() == null ? Long.MAX_VALUE : sale.expiresAt().toEpochMilli());
        }
        var rental = record.rental();
        if (rental == null) { return null; }
        Instant deadline = rental.listing().deadline();
        long until = deadline == null ? Long.MAX_VALUE : deadline.toEpochMilli();
        if (rental.plan().stopAt() != null) {
            Instant last = rental.plan().stopAt().minus(rental.period().multipliedBy(rental.plan().minimum()));
            until = Math.min(until, last.toEpochMilli() + 1);
        }
        return new Offer(rental.price(), rental.period(), until);
    }

    static Title title(DomainSnapshot snapshot, PlayerNames names, Domain domain, UUID player) {
        var parent = domain.parentId() == null ? null : snapshot.domain(domain.parentId());
        Component parentName = parent == null || parent.appearance().map().hidden() ? null : Texts.domain(parent);
        return new Title(Texts.domain(domain), domain.owner(), names.name(domain.owner()), parentName,
                offer(snapshot.record(domain.id()), player, Instant.now()));
    }

    boolean due() { return refreshAt != Long.MAX_VALUE && System.currentTimeMillis() >= refreshAt; }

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
                && !due()) {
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
                    Title title = title(snapshot, names, domain, player);
                    if (title.offer() != null) { refreshAt = Math.min(refreshAt, title.offer().refreshAt()); }
                    text.add(title);
                }
            }
        }
        return shapes;
    }
}
