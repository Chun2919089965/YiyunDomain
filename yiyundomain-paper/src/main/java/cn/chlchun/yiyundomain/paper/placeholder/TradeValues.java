package cn.chlchun.yiyundomain.paper.placeholder;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class TradeValues {
    static final Set<String> KEYS = Set.of("for_sale", "sale_price", "for_rent", "rent_price", "is_rented", "is_tenant",
            "lease_remaining", "lease_remaining_seconds", "lease_expire");

    record Market(Object revision, long second, int sales, int rentals) {
    }

    private volatile @Nullable Market cached;

    Market market(DomainSnapshot snapshot, Instant now) {
        Market last = cached;
        if (last != null && last.revision() == snapshot.revision() && last.second() == now.getEpochSecond()) { return last; }
        int sales = 0;
        int rentals = 0;
        for (DomainRecord record : snapshot.listedRecords()) {
            if (!snapshot.isLocal(record.domain()) || record.invitedPlayer() != null || !record.offeredTo(record.domain().owner(), now)) {
                continue;
            }
            if (record.sale() != null) { sales++; } else { rentals++; }
        }
        Market result = new Market(snapshot.revision(), now.getEpochSecond(), sales, rentals);
        cached = result;
        return result;
    }

    static Component value(String key, DomainRecord record, UUID viewer, Instant now, DateTimeFormatter date) {
        var sale = record.sale();
        var rental = record.rental();
        var lease = rental == null ? null : rental.lease();
        boolean tenant = lease != null && lease.tenant().equals(viewer);
        return switch (key) {
            case "for_sale" -> Component.text(sale != null && record.offeredTo(viewer, now));
            case "for_rent" -> Component.text(rental != null && record.offeredTo(viewer, now));
            case "sale_price" -> sale != null && record.offeredTo(viewer, now)
                    ? Component.text(sale.price().amount().stripTrailingZeros().toPlainString()) : Component.empty();
            case "rent_price" -> rental != null && record.offeredTo(viewer, now)
                    ? Component.text(rental.price().amount().stripTrailingZeros().toPlainString()) : Component.empty();
            case "is_rented" -> Component.text(lease != null);
            case "is_tenant" -> Component.text(tenant);
            case "lease_expire", "lease_remaining_seconds", "lease_remaining" -> {
                if (lease == null || !tenant && !record.domain().owner().equals(viewer)) { yield Component.empty(); }
                if (key.equals("lease_expire")) { yield Component.text(date.format(lease.expiresAt())); }
                long seconds = Math.max(0, Duration.between(now, lease.expiresAt()).getSeconds());
                if (key.equals("lease_remaining_seconds")) { yield Component.text(seconds); }
                yield seconds < 60 ? text("placeholder.seconds", arg("seconds", seconds)) : Texts.duration(Duration.ofSeconds(seconds));
            }
            default -> throw new IllegalArgumentException(key);
        };
    }
}
