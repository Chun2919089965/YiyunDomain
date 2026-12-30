package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.PvpMode;
import java.util.Optional;
import java.util.UUID;

/// 按当前快照和世界规则判断操作，不附加命令管理员旁路。玩家行为与环境行为使用不同种类的权限。
/// 批次固定创建时的快照，仅限同一线程的短任务，不应跨事件缓存。
public interface DomainPermissions {
    record ManagementDecision(boolean allowed, String source) { }

    ManagementDecision management(UUID player, DomainId domain, Management operation);

    boolean check(UUID player, UUID world, int east, int height, int south, FlagKey flag);
    boolean checkEnvironment(UUID world, int east, int height, int south, FlagKey flag);
    Decision decision(UUID player, UUID world, int east, int height, int south, FlagKey flag);
    Batch batch(UUID player, UUID world, FlagKey flag);
    Batch environmentBatch(UUID world, FlagKey flag);
    Crossing crossing(UUID world, int east, int height, int south, FlagKey flag);

    PvpDecision pvp(UUID attacker, UUID victim, Point origin, Point target);

    record Point(UUID world, int east, int height, int south) {}

    enum PvpDenial { NONE, ATTACKER, VICTIM, ZONE }

    record PvpDecision(PvpMode mode, PvpDenial denial, Optional<Point> deniedAt) {
        public boolean allowed() { return denial == PvpDenial.NONE; }
    }

    enum Reason {
        UNKNOWN_FLAG, FLAG_DISABLED, FORCED, WILDERNESS, OWNER, MANAGER, MEMBER_OVERRIDE,
        ROLE_RULE, PERSONAL, TEAM, EXTERNAL, GUEST_RULE, ENVIRONMENT_RULE, WORLD_DEFAULT, FLAG_DEFAULT
    }

    record Decision(boolean allowed, Reason reason, Optional<DomainId> domain, Optional<FlagKey> decidingFlag,
                    Optional<String> role, boolean landlordRestricted, java.util.List<String> sources) {
        public Decision { sources = java.util.List.copyOf(sources); }
    }

    @FunctionalInterface
    interface Batch {
        boolean check(int east, int height, int south);
    }

    @FunctionalInterface
    interface Crossing {
        boolean allows(int east, int height, int south);
    }
}
