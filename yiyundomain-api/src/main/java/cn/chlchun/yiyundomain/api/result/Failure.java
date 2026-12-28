/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.result;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import java.math.BigDecimal;
import java.util.List;

/// 结构化的失败原因。调用方据此自己决定怎么提示玩家，插件不会替调用方发送消息。
///
/// 按具体失败类型处理业务分支，不要依赖本地化后的提示文字。
public sealed interface Failure {

    /// 名称不合法。`reason` 是说明原因的翻译键。
    record NameInvalid(String name, String reason) implements Failure {}

    /// 名称已被占用（全网唯一，不区分大小写，包括归档的领地）。
    record NameTaken(String name, DomainId holder) implements Failure {}

    /// 某个方向的尺寸超出限额档案的上下限。
    record SizeOutOfRange(Axis axis, int value, int min, int max) implements Failure {}

    /// 高度超出世界边界或限额档案允许的范围。
    record HeightOutOfRange(int minY, int maxY, int allowedMinY, int allowedMaxY) implements Failure {}

    /// 子领地不在父领地内部（或不在同一个世界）。
    record OutsideParent(DomainId parent) implements Failure {}

    /// 与同一层级的兄弟领地重叠。
    record Overlap(List<DomainId> conflicts) implements Failure {
        public Overlap {
            conflicts = List.copyOf(conflicts);
        }
    }

    /// 与其他人的顶层领地距离过近（水平方向）。
    record TooClose(List<DomainId> conflicts, int requiredDistance) implements Failure {
        public TooClose {
            conflicts = List.copyOf(conflicts);
        }
    }

    /// 嵌套深度超过上限。
    record DepthExceeded(int depth, int maxDepth) implements Failure {}

    /// 缩小后会把这些子领地切到外面。
    record WouldOrphanChildren(List<DomainId> children) implements Failure {
        public WouldOrphanChildren {
            children = List.copyOf(children);
        }
    }

    /// 数量、面积预算等限额不满足。
    record LimitExceeded(Limit limit, long current, long max) implements Failure {

        /// 限额种类。
        public enum Limit {
            DOMAIN_COUNT,
            DOMAINS_IN_WORLD,
            AREA_BUDGET,
            SUBDOMAINS_PER_DOMAIN,
            MEMBERS_PER_DOMAIN,
            ROLES
        }
    }

    /// 与出生点保护区或外部保护区（如 WorldGuard 区域）冲突。
    record ProtectedArea(String source) implements Failure {}

    /// 附属注册的领地约束不满足。`reasonKey` 是附属提供的翻译键。
    record ConstraintViolated(String namespace, String reasonKey) implements Failure {}

    /// 领地不存在。
    record NotFound(DomainId domain) implements Failure {}

    /// 领地当前状态不允许这个操作，例如冻结中不能扩缩。
    record InvalidState(DomainId domain, DomainState state) implements Failure {}

    /// 操作者没有权限。`ownerOnly` 为真表示只有主人可以，管理者也不行。
    record NoPermission(DomainId domain, boolean ownerOnly) implements Failure {}

    /// 领地在此期间被别人修改过，当前版本号和提交时基于的版本号不一致。
    record Stale(DomainId domain, long expected, long actual) implements Failure {}

    /// 提交的参数不成立，例如把主人加为成员。`reasonKey` 是说明原因的翻译键。
    record InvalidRequest(String reasonKey) implements Failure {}

    /// 写队列已满或正在关闭，请稍后再试。
    record ServerBusy() implements Failure {}

    /// 领地所在的服务器离线，修改请求没有执行。
    record ServerOffline(String server) implements Failure {}

    /// 领地所在的服务器没有在限定时间内回应。修改**可能已经执行**，稍后刷新可以看到结果。
    record NoResponse(String server) implements Failure {}

    /// 被其他插件取消。`reasonKey` 是说明原因的翻译键；为空表示没有给出原因。
    record Cancelled(String reasonKey) implements Failure {}

    /// 写入数据库失败，修改没有生效。详细原因在服务器日志里。
    record StorageError() implements Failure {}

    /// 余额不足。
    record InsufficientFunds(BigDecimal required, BigDecimal balance) implements Failure {}

    /// 服务器没有安装经济插件，收费的操作不可用。
    record EconomyUnavailable() implements Failure {}

    /// 领地正在出租中，出租人不能修改。
    record Leased(DomainId domain) implements Failure {}
}
