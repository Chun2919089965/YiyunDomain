/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.FaceLimits;
import cn.chlchun.yiyundomain.core.mail.Mailbox;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.query.DomainSearch;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.Services;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.network.Peer;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.BorderConfig;
import cn.chlchun.yiyundomain.paper.config.MainConfig;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 页面读取数据和执行操作的入口。
///
/// 页面不直接接触 Bukkit：预览时换成示例数据，单元测试里换成内存实现。
public interface View {

    // ———————————————————————— 数据 ————————————————————————

    default boolean dialog() { return false; }

    UUID player();

    String playerName();

    DomainSnapshot snapshot();

    Mailbox mailbox();

    Services services();

    Instant now();

    boolean has(String permission);

    default boolean allowMapHide() { return true; }
    default boolean allowMapColors() { return true; }
    default boolean privateMap() { return false; }
    default String mapVisibility(UUID world, boolean child) { return "off"; }
    default Icon wandIcon() { return Icon.of("GOLDEN_HOE"); }
    default boolean hasButton(String page, String action) { return true; }
    default boolean hasText(String page, String key) { return true; }
    record AdminHealth(String state, boolean network, boolean sqlite, boolean backupFailed, int warnings, int fallback,
                       int queue, long commitMillis, List<String> disabled, int offline) { }
    default @Nullable AdminHealth adminHealth() { return null; }

    default boolean automaticBackups() { return false; }
    default boolean queueWarning(AdminHealth health) { return false; }

    /// 能不能使用管理页面。
    boolean isAdmin();

    /// 能不能以管理员身份管理这块领地：本服的看本服权限，其他服的看远程管理的范围。
    boolean administers(Domain domain);

    // ———————————————————————— 群组服 ————————————————————————

    /// 群组里的服务器；没有加入群组服时为空列表。
    List<Peer> servers();

    /// 服务器的显示名。
    String server(ServerId server);

    boolean isRemote(Domain domain);

    /// 其他服领地的标注；本服的为空。
    @Nullable Component remote(Domain domain);

    /// 玩家最近一次在线的时刻；不知道时为空。
    @Nullable Instant lastSeen(UUID player);

    /// 按条件查找时需要的名称。
    default DomainSearch.Directory directory() {
        return new DomainSearch.Directory() {
            @Override
            public String name(UUID player) {
                return View.this.name(player);
            }

            @Override
            public @Nullable String world(UUID world) {
                return View.this.world(world);
            }

            @Override
            public @Nullable Instant lastSeen(UUID player) {
                return View.this.lastSeen(player);
            }
        };
    }

    /// 是否处于绕过模式。
    boolean isBypassing();

    default cn.chlchun.yiyundomain.paper.session.BypassState.@Nullable Grant bypassGrant() { return null; }

    default cn.chlchun.yiyundomain.paper.session.AccessSettings accessSettings() {
        return cn.chlchun.yiyundomain.paper.session.AccessSettings.DEFAULT;
    }

    default cn.chlchun.yiyundomain.paper.config.RoleDefaults roleDefaults() { return cn.chlchun.yiyundomain.paper.config.RoleDefaults.BUILTIN; }
    default cn.chlchun.yiyundomain.core.rules.AccessLimits accessLimits() { return cn.chlchun.yiyundomain.core.rules.AccessLimits.MAX; }
    default boolean allowUiSwitch() { return true; }

    Preferences preferences();

    default BorderConfig.TerrainOutline terrainOutline() { return BorderConfig.TerrainOutline.DEFAULT; }

    default FlagMenus flagMenus() {
        return FlagMenus.EMPTY;
    }

    MainConfig config();

    String name(UUID player);

    Component money(BigDecimal amount);

    default Component failures(List<Failure> failures) {
        return Texts.failures(snapshot(), failures, this::money);
    }

    default Component money(Money amount) {
        return money(amount.amount());
    }

    /// 圈地工具叫什么。
    Component wand();

    /// 余额；没有经济插件时为空。
    @Nullable BigDecimal balance();

    /// 玩家自己的限额档案。
    LimitProfile limits();

    /// 领地适用的成员数等上限，按主人的档案计算。
    LimitProfile limits(Domain domain);

    /// 玩家语言下的纯文本，用于搜索。
    String plain(Component component);

    @Nullable String world(UUID world);

    /// 玩家所在的位置。
    Spot here();

    /// 在线的其他玩家，近的在前。
    List<UUID> online();

    /// 按名字查找见过的玩家。
    @Nullable UUID find(String name);

    List<String> names(String prefix, int limit);

    /// 正在进行的编辑或选区；没有时为空。
    @Nullable Draft draft();

    default cn.chlchun.yiyundomain.core.edit.@Nullable RegionDraft regions() { return null; }
    default cn.chlchun.yiyundomain.core.model.Draft.@Nullable Parent binding() { return null; }
    default cn.chlchun.yiyundomain.core.rules.WorldBounds height() {
        return cn.chlchun.yiyundomain.core.rules.WorldBounds.OVERWORLD;
    }

    /// 附属插件加进这个页面的按钮。
    void extend(String page, @Nullable DomainId domain, Screen.Builder screen);

    record Spot(UUID world, int x, int y, int z, float yaw) {
    }

    /// 草稿和它目前的问题。
    ///
    /// @param limits 每个面还能推多远；世界没有加载时为空
    record Draft(EditSession session, @Nullable FaceLimits limits, List<Failure> problems, boolean staged) {
        public Draft(EditSession session, @Nullable FaceLimits limits, List<Failure> problems) {
            this(session, limits, problems, false);
        }
    }

    /// 操作者。对其他服领地的管理范围也写在里面。
    Actor actor();

    default Actor resizeActor(Domain domain) { return actor(); }

    /// 在领地中的身份。绕过模式下、或者远程管理其他服的领地时视为主人。
    default boolean manages(Domain domain) {
        return java.util.Arrays.stream(cn.chlchun.yiyundomain.api.Management.values()).anyMatch(operation -> can(domain, operation));
    }

    default boolean can(Domain domain, cn.chlchun.yiyundomain.api.Management operation) {
        return (isRemote(domain) ? administers(domain) : actor().manages(domain))
                || cn.chlchun.yiyundomain.core.permission.ManagementAccess.allows(snapshot(), domain, player(), operation);
    }

    default Role role(Domain domain) {
        return (isRemote(domain) ? administers(domain) : actor().bypassChecks()) ? Role.OWNER : Role.of(snapshot(), domain, player());
    }

    // ———————————————————————— 导航 ————————————————————————

    void open(Page page);

    /// 换掉当前页面，返回时回到更早的页面。
    void replace(Page page);

    void back();

    void backFrom(Page page);

    void refresh();

    void prompt(Component label, String initial, int maxLength, Consumer<String> answer);

    void close();

    default void keepDraft() { close(); }

    /// 回到世界里选点、调整。没有改动时，玩家按潜行 + Q 回到这个页面。
    void leave();

    /// 刷新当前页面并在页首显示一条结果。
    void notice(Component message);

    /// 同上，用于创建领地、成交这样的大事，会播放成功音效。
    void celebrate(Component message);

    void fail(Component message);

    // ———————————————————————— 操作 ————————————————————————

    /// 提交修改，成功后在玩家线程上执行 `success`，失败时在页面上显示原因。预览时不执行。
    <T> void run(Supplier<CompletableFuture<Result<T, List<Failure>>>> change, Consumer<T> success);

    /// 需要玩家实体的操作，例如传送、开始圈地。预览时不执行。
    void act(BiConsumer<YiyunDomainPlatform, Player> action);
}
