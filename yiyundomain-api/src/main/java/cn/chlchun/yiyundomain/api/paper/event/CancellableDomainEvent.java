/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper.event;

import cn.chlchun.yiyundomain.api.DomainOperations.Context;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.Objects;
import org.bukkit.event.Cancellable;

/// 校验已经通过、还没有提交的修改。取消后发起者会得到 [cn.chlchun.yiyundomain.api.result.Failure.Cancelled]。
public abstract class CancellableDomainEvent extends DomainEvent implements Cancellable {

    private boolean cancelled;
    private String reason = "";

    protected CancellableDomainEvent(DomainView domain, Context context) {
        super(domain, context);
    }

    @Override
    public final boolean isCancelled() {
        return cancelled;
    }

    @Override
    public final void setCancelled(boolean cancel) {
        cancelled = cancel;
    }

    /// 取消并说明原因。
    ///
    /// @param reasonKey 翻译键，显示给发起者
    public final void cancel(String reasonKey) {
        cancelled = true;
        reason = Objects.requireNonNull(reasonKey, "reasonKey");
    }

    /// 取消的原因；没有说明时为空字符串。
    public final String reason() {
        return reason;
    }
}
