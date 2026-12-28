/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.network;

import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 把一次提交编码成要同步给其他服务器的消息。在写线程上、提交的事务里调用。
@FunctionalInterface
public interface CommitEncoder {

    /// 没有开启群组服。
    CommitEncoder NONE = (_, _) -> null;

    default @Nullable UUID instanceId() {
        return null;
    }

    default void committed(OutboxMessage message) {
    }

    /// @return 写进发件箱的消息；不需要同步时为空
    @Nullable OutboxMessage encode(DomainSnapshot before, Commit commit);
}
