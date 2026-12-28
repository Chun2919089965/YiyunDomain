package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;

public interface DomainRoles {
    record Role(String id, String name, String icon, Map<FlagKey, TriState> rules) {
        public Role { rules = Map.copyOf(rules); }
    }

    List<Role> list(UUID owner);
    CompletionStage<Result<Role, List<Failure>>> create(UUID owner, UUID world, String name, String icon);
    CompletionStage<Result<List<Role>, List<Failure>>> rename(UUID owner, String role, String name);
    CompletionStage<Result<List<Role>, List<Failure>>> icon(UUID owner, String role, String icon);
    CompletionStage<Result<List<Role>, List<Failure>>> setRule(UUID owner, String role, FlagKey flag, TriState value);
    CompletionStage<Result<List<Role>, List<Failure>>> delete(UUID owner, String role);
    CompletionStage<Result<List<Role>, List<Failure>>> newcomer(UUID owner, String role);
}
