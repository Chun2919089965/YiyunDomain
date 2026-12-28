package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiFunction;
import org.jspecify.annotations.Nullable;

final class TradeDeadlines {
    private final DomainWriter writer;
    private final BiFunction<DomainRecord, Instant, @Nullable Instant> schedule;
    private final TreeMap<Instant, LinkedHashSet<DomainId>> queue = new TreeMap<>();
    private final Map<DomainId, Instant> deadlines = new HashMap<>();
    private Instant rebuildAt = Instant.MIN;

    TradeDeadlines(DomainWriter writer, BiFunction<DomainRecord, Instant, @Nullable Instant> schedule) {
        this.writer = writer;
        this.schedule = schedule;
        writer.addListener((_, after, commit) -> update(after, commit.changes()));
        writer.addListener((_, after, changes, _) -> update(after, changes));
    }

    private synchronized void update(DomainSnapshot after, ChangeSet changes) {
        if (rebuildAt.equals(Instant.MIN)) {
            return;
        }
        Instant now = writer.now();
        changes.removals().forEach(this::remove);
        for (DomainRecord record : changes.upserts()) {
            remove(record.domain().id());
            if (after.isLocal(record.domain())) {
                add(record, now);
            }
        }
    }

    private void remove(DomainId id) {
        Instant old = deadlines.remove(id);
        if (old != null) {
            var bucket = queue.get(old);
            bucket.remove(id);
            if (bucket.isEmpty()) {
                queue.remove(old);
            }
        }
    }

    private void add(DomainRecord record, Instant now) {
        Instant deadline = schedule.apply(record, now);
        if (deadline != null) {
            put(record.domain().id(), deadline);
        }
    }

    private void put(DomainId id, Instant at) {
        deadlines.put(id, at);
        queue.computeIfAbsent(at, _ -> new LinkedHashSet<>()).add(id);
    }

    synchronized void defer(DomainRecord record, Instant next) {
        DomainId id = record.domain().id();
        if (writer.snapshot().record(id) == record) {
            remove(id);
            put(id, next);
        }
    }

    synchronized List<DomainRecord> due(Instant now) {
        DomainSnapshot snapshot = writer.snapshot();
        if (!now.isBefore(rebuildAt)) {
            queue.clear();
            deadlines.clear();
            snapshot.localRecords().forEach(record -> add(record, now));
            rebuildAt = now.plus(Duration.ofHours(6));
        }
        List<DomainRecord> due = new ArrayList<>();
        while (!queue.isEmpty() && !queue.firstKey().isAfter(now)) {
            for (DomainId id : queue.pollFirstEntry().getValue()) {
                deadlines.remove(id);
                DomainRecord record = snapshot.record(id);
                if (record != null && snapshot.isLocal(record.domain())) {
                    due.add(record);
                    put(id, now.plusSeconds(60));
                }
            }
        }
        return due;
    }
}
