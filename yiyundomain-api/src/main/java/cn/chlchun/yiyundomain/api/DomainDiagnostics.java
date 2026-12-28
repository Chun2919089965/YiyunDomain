package cn.chlchun.yiyundomain.api;

import java.time.Duration;
import java.util.Set;

public record DomainDiagnostics(String version, int domains, int flags, int pendingWrites, Duration lastCommit,
                                long borderPackets, long borderParticles, long droppedParticles, long borderP99Micros,
                                Set<String> addons, boolean network, boolean sharedStorage) {
    public DomainDiagnostics { addons = Set.copyOf(addons); }
}
