/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.network;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.mail.DomainRequest;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.DomainSummary;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.network.Ticket;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainAction;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 服务器之间的消息。
public sealed interface Message {

    record AddonRequest(String channel, int version, String payload) implements Message {
        public AddonRequest {
            if (!channel.matches("[a-z0-9_.-]{1,64}:[a-z0-9_.-]{1,64}") || version < 1 || payload.length() > 16384) {
                throw new IllegalArgumentException("附属频道、协议版本或消息长度不合法");
            }
        }
    }

    record AddonReply(UUID request, @Nullable String payload) implements Message {
        public AddonReply {
            if (payload != null && payload.length() > 16384) { throw new IllegalArgumentException("附属回复过长"); }
        }
    }

    /// 已经提交的修改，带完整数据。
    ///
    /// @param removed 删除的领地和删除时的版本号
    /// @param roles   改动过的身份
    record Changed(List<DomainRecord> changed, Map<DomainId, Long> removed, List<RoleBook> roles, SideEffects effects,
                   Map<UUID, String> worlds) implements Message {
        public Changed {
            worlds = worlds == null ? Map.of() : Map.copyOf(worlds);
        }

        public Changed(List<DomainRecord> changed, Map<DomainId, Long> removed, List<RoleBook> roles, SideEffects effects) {
            this(changed, removed, roles, effects, Map.of());
        }
    }

    /// 已经提交的修改，因为太大只说明哪些变了，接收方自己从数据库读取。
    ///
    /// @param roles 身份有变化的玩家
    /// @param mail  收件箱、申请、模板或额度是否也变了
    record Invalidated(List<DomainId> domains, List<UUID> roles, boolean mail) implements Message {
    }

    /// 请归属服执行一项修改。信封的标识就是请求的标识。
    record ActionRequest(Actor actor, DomainAction action) implements Message {
    }

    /// @param value    成功时的结果
    /// @param failures 失败原因；成功时为空
    record ActionReply(UUID request, @Nullable Value value, List<Failure> failures) implements Message {
    }

    /// 修改的结果。
    sealed interface Value {
        record OfDomain(Domain domain) implements Value {
        }

        record OfRequest(DomainRequest request) implements Value {
        }

        record OfNumber(int number) implements Value {
        }
    }

    /// 玩家进入或离开了一台服务器。
    ///
    /// @param tier 适用的限额档案
    record PlayerSeen(UUID player, String name, String locale, @Nullable String tier, Instant at, boolean online)
            implements Message {
    }

    /// 玩家修改了个人偏好。
    record PreferencesChanged(UUID player, Preferences preferences) implements Message {
    }

    /// 有玩家要传送过来，提前准备。
    record TicketOffered(Ticket ticket) implements Message {
    }

    /// 票据已经处理完。
    ///
    /// @param reason 没有成功时的原因，是语言文件的键；成功时为空
    record TicketClosed(UUID ticket, UUID player, @Nullable String reason) implements Message {
    }

    enum Health { STARTING, RUNNING, DEGRADED, READ_ONLY, OBSERVE_ONLY, UNKNOWN }

    /// 定期通过总线发送，也写在数据库里。
    ///
    /// @param stopping 正在正常停止
    record Heartbeat(UUID instance, String displayName, int protocol, int players, boolean stopping, Health health) implements Message {
        public Heartbeat {
            if (health == null) { health = Health.UNKNOWN; }
        }

        public Heartbeat(UUID instance, String displayName, int protocol, int players, boolean stopping) {
            this(instance, displayName, protocol, players, stopping, Health.UNKNOWN);
        }
    }

    /// 代理请求全网领地目录。
    record DirectoryRequest() implements Message {
    }

    /// 目录的一部分。
    ///
    /// @param page  从 0 开始
    /// @param pages 总页数
    /// @param names 领地主人的名称
    /// @param worlds 世界的名称
    record DirectoryPage(UUID request, int page, int pages, List<Listing> listings, Map<UUID, String> names,
                         Map<UUID, String> worlds) implements Message {
    }

    /// 目录里的一块领地。
    record Listing(DomainId id, String name, @Nullable String displayName, UUID owner, ServerId server, UUID world,
                   DomainShape shape, @Nullable DomainId parent, DomainState state, long version) implements DomainSummary {

        @Override
        public boolean isTopLevel() {
            return parent == null;
        }

        public Listing(DomainId id, String name, @Nullable String displayName, UUID owner, ServerId server, UUID world,
                       Cuboid bounds, @Nullable DomainId parent, DomainState state, long version) {
            this(id, name, displayName, owner, server, world, DomainShape.of(bounds), parent, state, version);
        }

        public static Listing of(Domain domain) {
            return new Listing(domain.id(), domain.name(), domain.displayName(), domain.owner(), domain.server(),
                    domain.world(), domain.shape(), domain.parentId(), domain.state(), domain.version());
        }
    }

    /// 代理请一台后端服执行管理命令。
    ///
    /// @param line   `/yd admin domain` 后面的内容
    /// @param locale 执行者的语言
    record ConsoleRequest(Actor actor, String line, String locale) implements Message {
    }

    /// @param lines 要显示的内容，每行一个 JSON 文本组件
    record ConsoleReply(UUID request, List<String> lines) implements Message {
    }
}
