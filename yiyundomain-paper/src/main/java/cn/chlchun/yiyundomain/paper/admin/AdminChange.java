/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.lifecycle.Holds;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

/// 管理员对领地状态的操作。单块、批量、代理发来的命令和管理页面都用这里的定义，条件和做法不会各写各的。
public enum AdminChange {

    FREEZE("admin.frozen", false) {
        @Override
        public boolean applies(DomainSnapshot snapshot, Domain domain) {
            return domain.state().isInWorld() && !Holds.isLocked(domain);
        }

        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> apply(YiyunDomainPlatform platform, Actor admin, Domain domain) {
            return platform.service().freeze(admin.withBypass(), domain.id());
        }
    },

    /// 不管是什么原因冻结的都解除；随父领地冻结的要在父领地上解除。
    UNFREEZE("admin.unfrozen", false) {
        @Override
        public boolean applies(DomainSnapshot snapshot, Domain domain) {
            return domain.state() == DomainState.FROZEN && !Holds.isInherited(snapshot, domain);
        }

        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> apply(YiyunDomainPlatform platform, Actor admin, Domain domain) {
            return platform.service().unfreeze(admin.withBypass(), domain.id());
        }
    },

    ARCHIVE("admin.archive_done", false) {
        @Override
        public boolean applies(DomainSnapshot snapshot, Domain domain) {
            return domain.state().isInWorld();
        }

        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> apply(YiyunDomainPlatform platform, Actor admin, Domain domain) {
            return platform.service().archive(admin.withBypass(), domain.id());
        }
    },

    RESTORE("admin.restored", false) {
        @Override
        public boolean applies(DomainSnapshot snapshot, Domain domain) {
            return domain.state() == DomainState.ARCHIVED;
        }

        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> apply(YiyunDomainPlatform platform, Actor admin, Domain domain) {
            WorldBounds height = platform.network().height(domain);
            return height != null ? platform.service().restore(admin.withBypass(), domain.id(), height)
                    : CompletableFuture.completedFuture(Result.err(List.of(new Failure.InvalidRequest("yiyundomain.failure.world_missing"))));
        }
    },

    /// 归档的领地没有保护，删除就是永久清除它的数据。
    DELETE("delete.done", true) {
        @Override
        public boolean applies(DomainSnapshot snapshot, Domain domain) {
            return true;
        }

        @Override
        public CompletableFuture<Result<Domain, List<Failure>>> apply(YiyunDomainPlatform platform, Actor admin, Domain domain) {
            return domain.state() == DomainState.ARCHIVED ? platform.service().purge(admin.withBypass(), domain.id())
                    : platform.service().delete(admin.withBypass(), domain.id());
        }
    };

    private final String done;
    private final boolean irreversible;

    AdminChange(String done, boolean irreversible) {
        this.done = done;
        this.irreversible = irreversible;
    }

    /// 命令里的名称，也是翻译键 `admin.bulk.<名称>` 的后缀。
    public String command() {
        return name().toLowerCase(Locale.ROOT);
    }

    /// 成功后提示的翻译键，参数是 `domain`。
    public String done() {
        return done;
    }

    /// 不能撤销，要先确认。
    public boolean isIrreversible() {
        return irreversible;
    }

    public abstract boolean applies(DomainSnapshot snapshot, Domain domain);

    public abstract CompletableFuture<Result<Domain, List<Failure>>> apply(YiyunDomainPlatform platform, Actor admin, Domain domain);

    public static @Nullable AdminChange of(String command) {
        for (AdminChange change : values()) {
            if (change.command().equals(command)) {
                return change;
            }
        }
        return null;
    }
}
