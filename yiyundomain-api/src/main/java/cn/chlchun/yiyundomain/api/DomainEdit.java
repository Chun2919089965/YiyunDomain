package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

public final class DomainEdit {
    public record Rule(FlagKey flag, TriState value, boolean environment) {
        public Rule {
            Objects.requireNonNull(flag);
            Objects.requireNonNull(value);
        }
    }

    public record Patch(long expectedVersion, @Nullable String name, @Nullable UUID member, List<Rule> rules,
                        @Nullable UUID removedMember) {
        public Patch(long expectedVersion, @Nullable String name, @Nullable UUID member, List<Rule> rules) {
            this(expectedVersion, name, member, rules, null);
        }

        public Patch {
            rules = List.copyOf(rules);
            if (member != null && removedMember != null) { throw new IllegalArgumentException("一次最多修改一名成员"); }
            if (expectedVersion < 1 || name == null && member == null && removedMember == null && rules.isEmpty()) {
                throw new IllegalArgumentException("必须指定有效的领地版本和至少一项修改");
            }
        }
    }

    private final Function<Patch, CompletionStage<Result<DomainView, List<Failure>>>> submit;
    private final List<Rule> rules = new ArrayList<>();
    private long version;
    private @Nullable String name;
    private @Nullable UUID member;
    private @Nullable UUID removedMember;

    public DomainEdit(Function<Patch, CompletionStage<Result<DomainView, List<Failure>>>> submit) { this.submit = submit; }
    public DomainEdit expectedVersion(long value) { version = value; return this; }
    public DomainEdit rename(String value) { name = Objects.requireNonNull(value); return this; }
    public DomainEdit addMember(UUID player) {
        if (member != null || removedMember != null) { throw new IllegalStateException("一次最多修改一名成员"); }
        member = Objects.requireNonNull(player);
        return this;
    }
    public DomainEdit removeMember(UUID player) {
        if (member != null || removedMember != null) { throw new IllegalStateException("一次最多修改一名成员"); }
        removedMember = Objects.requireNonNull(player);
        return this;
    }
    public DomainEdit setGuestRule(FlagKey flag, TriState value) { rules.add(new Rule(flag, value, false)); return this; }
    public DomainEdit setEnvironmentRule(FlagKey flag, TriState value) { rules.add(new Rule(flag, value, true)); return this; }
    public CompletionStage<Result<DomainView, List<Failure>>> commit() {
        return submit.apply(new Patch(version, name, member, rules, removedMember));
    }
}
