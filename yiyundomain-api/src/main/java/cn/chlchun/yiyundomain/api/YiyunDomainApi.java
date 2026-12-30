/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

/// 平台无关的公共服务。在 Paper 或 Folia 插件的 `onEnable` 中获取：
///
/// ```java
/// YiyunDomainApi api = cn.chlchun.yiyundomain.api.paper.YiyunDomain.api();
/// ```
///
/// 快照查询可跨线程读取；批次和构建器仅供单线程短期使用。异步回调不保证在玩家线程，涉及 Bukkit 对象须遵循其线程约束。
public interface YiyunDomainApi {

    String BASELINE = "yiyundomain-v1";
    int API_LEVEL = 1;

    default String baseline() { return BASELINE; }

    default int apiLevel() { return API_LEVEL; }

    default java.util.Set<String> capabilities() {
        return java.util.Set.of("regions", "structure", "groups", "flight", "flags", "maps", "attachments",
                "permissions", "teams", "memberships", "market", "rentals", "upkeep", "history", "network", "storage",
                "presence", "protection");
    }

    @FunctionalInterface
    interface Presence {
        Registration onPresence(java.util.function.Consumer<DomainOperations.Presence> listener);
    }

    default Presence presence() { return events()::onPresence; }

    default DomainProtection protection() { throw new UnsupportedOperationException(); }

    DomainHistory history();

    /// 订阅执行节点的实时业务事件，不提供历史回放。调用方负责关闭注册。
    DomainOperations events();

    DomainPlayers players();

    DomainDiagnostics diagnostics();

    /// 查询只读领地快照。快照不是面向网页发布的公开数据。
    DomainQuery domains();

    /// 检查玩家或环境行为的最终权限，包括荒野规则。
    DomainPermissions permissions();

    DomainFlight flight();

    DomainFlags flags();

    DomainSpatial spatial();

    /// 查询与订阅经过隐私过滤的地图要素，不要求安装特定地图插件。
    cn.chlchun.yiyundomain.api.map.DomainMaps maps();

    /// 预览并提交同一领地的完整区域形状。
    default DomainRegions regions() { return editor(); }

    /// 合并或分离独立产权，不同于在同一领地内整理区域。
    default DomainStructure structure() { return editor(); }

    /// 管理领地分组。批量修改返回逐地结果，不保证跨领地原子性。
    DomainGroups groups();

    DomainTeams teams();

    /// 按命名空间读写随领地转移的扩展数据。
    DomainAttachments attachments();

    DomainPlanner planner();

    DomainUi ui();

    DomainInbox inbox();

    DomainExtensions extensions();

    /// 创建和修改领地。
    DomainEditor editor();

    DomainMemberships memberships();

    DomainRoles roles();

    DomainLimits limits();

    DomainEconomy.Pricing pricing();

    DomainEconomy.Market market();

    DomainEconomy.Rentals rentals();

    DomainEconomy.Maintenance upkeep();

    DomainEditSessions editSessions();

    DomainVisuals visuals();

    DomainNetwork network();

    DomainStorage storage();
}
