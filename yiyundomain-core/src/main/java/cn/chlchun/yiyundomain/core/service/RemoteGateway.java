/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.model.ServerId;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/// 把对其他服领地的修改转发给它的归属服。
///
/// 由群组服模块实现。没有开启群组服时用 [RemoteGateway#NONE]，所有领地都在本服修改。
public interface RemoteGateway {

    RemoteGateway NONE = new RemoteGateway() {
        @Override
        public boolean isOnline(ServerId server) {
            return false;
        }

        @Override
        public CompletableFuture<Result<Object, List<Failure>>> forward(ServerId home, Actor actor, DomainAction action) {
            return CompletableFuture.completedFuture(Result.err(List.of(new Failure.ServerOffline(home.value()))));
        }
    };

    boolean isOnline(ServerId server);

    /// 在归属服上执行，返回和本地执行相同的结果。成功时本服的副本已经更新。
    CompletableFuture<Result<Object, List<Failure>>> forward(ServerId home, Actor actor, DomainAction action);
}
