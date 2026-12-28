/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.List;

/// 校验通过之后、提交之前的最后一步：可以取消修改，或者换成调整过的内容（例如附属插件改了价格）。
///
/// 在写线程上调用，必须快速，不能访问世界。
@FunctionalInterface
public interface CommitGate {

    /// @return 要提交的内容；失败时整个修改取消
    Result<Commit, List<Failure>> review(DomainSnapshot before, Commit commit);
}
