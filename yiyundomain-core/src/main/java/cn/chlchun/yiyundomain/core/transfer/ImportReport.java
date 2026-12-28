package cn.chlchun.yiyundomain.core.transfer;

import cn.chlchun.yiyundomain.core.model.Domain;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public record ImportReport(int domains, int children, int regions, Set<UUID> owners, int skipped, int existing,
                           List<Issue> issues) {
    public ImportReport {
        owners = Set.copyOf(owners);
        issues = List.copyOf(issues);
    }

    public record Issue(Kind kind, String subject, String detail) { }

    public enum Kind {
        OVERLAP(true), PARENT(true), WORLD(true), REMAPPED(true), BROKEN(true), OWNER(true), LIMIT(true), REGIONS(true),
        RENAMED(false), TELEPORT(false), ECONOMY(false), PROFILE(false);

        private final boolean skipping;

        Kind(boolean skipping) { this.skipping = skipping; }
    }

    static final class Builder {
        private int domains;
        private int children;
        private int regions;
        private int existing;
        private final Set<UUID> owners = new HashSet<>();
        private final List<Issue> issues;

        Builder(ForeignData data) { issues = new ArrayList<>(data.issues()); }

        void issue(Kind kind, String subject, String detail) { issues.add(new Issue(kind, subject, detail)); }

        void existing() { existing++; }

        void imported(Domain domain) {
            domains++;
            if (!domain.isTopLevel()) { children++; }
            regions += domain.shape().regions().size();
            owners.add(domain.owner());
        }

        ImportReport build() {
            int skipped = (int) issues.stream().filter(issue -> issue.kind().skipping).count();
            return new ImportReport(domains, children, regions, owners, skipped, existing, issues);
        }
    }
}
