package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

public interface DomainGroups {
    record Group(UUID id, UUID owner, String name, long version, Set<DomainId> domains) {
        public Group {
            Objects.requireNonNull(id);
            Objects.requireNonNull(owner);
            domains = Set.copyOf(domains);
            name = name.strip();
            if (name.isBlank() || name.length() > 64 || name.chars().anyMatch(Character::isISOControl)
                    || domains.size() > 256 || version < 1) { throw new IllegalArgumentException("Invalid group"); }
        }
    }

    CompletionStage<List<Group>> ownedBy(UUID owner);
    CompletionStage<Group> create(DomainActor actor, String name, Set<DomainId> domains);
    CompletionStage<Group> update(DomainActor actor, Group previous, String name, Set<DomainId> domains);
    CompletionStage<Boolean> delete(DomainActor actor, Group previous);
    CompletionStage<Map<DomainId, Result<DomainView, List<Failure>>>> apply(DomainActor actor, Group group,
            Map<DomainId, DomainEdit.Patch> edits);
}
