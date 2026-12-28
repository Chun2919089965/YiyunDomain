package cn.chlchun.yiyundomain.paper.border;

import cn.chlchun.yiyundomain.nms.Overlay;
import java.util.concurrent.atomic.LongAdder;

public final class BorderStats implements Overlay.Monitor {
    private final LongAdder particles = new LongAdder();
    private final LongAdder fallback = new LongAdder();
    private final LongAdder dropped = new LongAdder();
    private final LongAdder created = new LongAdder();
    private final LongAdder updated = new LongAdder();
    private final LongAdder removed = new LongAdder();
    private final LongAdder packets = new LongAdder();
    private final LongAdder bundles = new LongAdder();
    private final LongAdder frames = new LongAdder();
    private final LongAdder nanos = new LongAdder();
    private final LongAdder[] histogram = new LongAdder[32];
    private long sampledAt = System.nanoTime();
    private long lastParticles;
    private long lastPackets;
    final LongAdder hits = new LongAdder();
    final LongAdder rebuilds = new LongAdder();
    final LongAdder columns = new LongAdder();
    final LongAdder reused = new LongAdder();

    BorderStats() {
        java.util.Arrays.setAll(histogram, _ -> new LongAdder());
    }

    @Override
    public void sent(int added, int changed, int deleted, int count, int batches) {
        created.add(added);
        updated.add(changed);
        removed.add(deleted);
        packets.add(count);
        bundles.add(batches);
    }

    void frame(BorderBudget budget, long elapsed) {
        if (budget.sent > 0) {
            particles.add(budget.sent);
        }
        if (budget.fallback > 0) {
            fallback.add(budget.fallback);
        }
        if (budget.dropped > 0) {
            dropped.add(budget.dropped);
        }
        nanos.add(elapsed);
        histogram[Math.min(31, Long.SIZE - Long.numberOfLeadingZeros(Math.max(0, elapsed - 1) / 1000))].increment();
        frames.increment();
    }

    public record Report(long particles, long fallback, long dropped, long created, long updated, long removed,
                         long packets, long bundles, long hits, long rebuilds, long columns, long reused,
                         long frames, long meanMicros, long p99Micros, double particleRate, double packetRate) {}

    public synchronized Report report() {
        return report(true);
    }

    public synchronized Report snapshot() {
        return report(false);
    }

    private Report report(boolean advance) {
        long count = frames.sum();
        long threshold = count - count / 100;
        long percentile = 0;
        for (int index = 0; index < histogram.length && threshold > 0; index++) {
            threshold -= histogram[index].sum();
            percentile = 1L << index;
        }
        long now = System.nanoTime();
        double elapsed = Math.max(1, now - sampledAt) / 1e9;
        long totalParticles = particles.sum();
        long totalPackets = packets.sum();
        double particleRate = (totalParticles - lastParticles) / elapsed;
        double packetRate = (totalPackets - lastPackets) / elapsed;
        if (advance) {
            sampledAt = now;
            lastParticles = totalParticles;
            lastPackets = totalPackets;
        }
        return new Report(totalParticles, fallback.sum(), dropped.sum(), created.sum(), updated.sum(), removed.sum(),
                totalPackets, bundles.sum(), hits.sum(), rebuilds.sum(), columns.sum(), reused.sum(), count,
                nanos.sum() / Math.max(1, count) / 1000, percentile, particleRate, packetRate);
    }
}
