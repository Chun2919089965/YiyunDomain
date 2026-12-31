/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.editor;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.button;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.DomainPlayers.Selection;
import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.paper.event.DomainClaimConfirmedEvent;
import cn.chlchun.yiyundomain.api.paper.event.DomainSelectionChangedEvent;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.FaceLimits;
import cn.chlchun.yiyundomain.core.edit.FaceStop;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.View;
import cn.chlchun.yiyundomain.paper.ui.page.ConfirmPage;
import cn.chlchun.yiyundomain.paper.ui.page.CreatePage;
import cn.chlchun.yiyundomain.paper.ui.page.EditPage;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import cn.chlchun.yiyundomain.paper.ui.page.RegionsPage;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 选区与编辑会话：开始、修改、提交、取消。命令、界面和按键共用这里的操作。
///
/// 按键在 [WandInput]，看到的东西在 [EditorView]，限制和价格在 [EditRules]。
/// 除了注明的方法，全部在玩家所在的线程上调用。
public final class Editor {

    private final YiyunDomainPlatform platform;
    private final EditRules rules;
    private final EditorView view;
    private final WandInput input;

    public Editor(YiyunDomainPlatform platform) {
        this.platform = platform;
        this.rules = new EditRules(platform);
        this.view = new EditorView(platform, rules);
        this.input = new WandInput(platform, rules);
    }

    /// 圈地工具的按键监听器。
    public WandInput input() {
        return input;
    }

    /// 每 2 tick 一次。
    public void tick(Player player, PlayerSession session) {
        var state = session.editor();
        if (state.authorizedResize != null) { checkResizeGrant(player, state); }
        settle(session.editor());
        view.tick(player, session);
        var events = platform.extensions().events();
        boolean bukkit = DomainSelectionChangedEvent.getHandlerList().getRegisteredListeners().length != 0;
        boolean observed = bukkit || events.observesSelection();
        session.editor().observeSelection(observed && session.editor().flat(platform.service()), observed ? (previous, current) -> {
            if (bukkit) { new DomainSelectionChangedEvent(player, previous, current).callEvent(); }
            events.selectionChanged(player.getUniqueId(), previous, current);
        } : null);
    }

    public @Nullable Selection selection(Player player) {
        var state = platform.sessions().of(player).editor();
        return state.snapshot(state.flat(platform.service()));
    }

    public static WorldBounds height(World world) {
        return new WorldBounds(world.getMinHeight(), world.getMaxHeight() - 1);
    }

    // ———————————————————————— 草稿 ————————————————————————

    /// 上线后恢复草稿；读回之前玩家已经开始新的编辑时，以新的为准。
    public void restore(Player player, PlayerSession session, List<Draft> drafts) {
        EditorState state = session.editor();
        DomainSnapshot snapshot = platform.snapshot();
        if (state.regions != null || state.binding != null || state.requested != null) { return; }
        for (Draft draft : drafts) {
            if (draft.workspace() != null) {
                if (draft.domain() == null && state.edit == null && state.selection == null && state.pending == null) {
                    state.regions = RegionDraft.restore(draft);
                    platform.messages().send(player, "wand.regions_restored");
                    return;
                }
                continue;
            }
            if (draft.domain() == null) {
                if (state.selection == null) {
                    state.selection = EditSession.selection(draft.world(), draft.bounds());
                }
                continue;
            }
            Domain domain = snapshot.domain(draft.domain());
            if (domain == null || state.edit != null) {
                continue;
            }
            state.edit = EditSession.resume(domain, draft.bounds(), draft.baseVersion());
            platform.messages().send(player, "edit.resumed", arg("domain", Texts.domain(domain)));
            checkStale(player, state.edit);
        }
    }

    // ———————————————————————— 供界面和命令使用 ————————————————————————

    /// 正在进行的编辑或选区，以及它目前的问题。
    public View.@Nullable Draft draft(Player player) {
        EditorState state = platform.sessions().of(player).editor();
        EditSession active = state.active();
        World world = active == null ? null : rules.world(active);
        if (active == null || world == null) { return null; }
        boolean staged = state.regions != null || state.isRequested(active) && active.domain() == null;
        return new View.Draft(active, rules.faces(player, active),
                staged ? List.of() : rules.check(player, world, rules.domain(active), active.draft()), staged);
    }

    public boolean around(Player player, int radius) {
        Location at = player.getLocation();
        Cuboid area = new Cuboid(at.getBlockX() - radius, at.getBlockY(), at.getBlockZ() - radius,
                at.getBlockX() + radius, at.getBlockY(), at.getBlockZ() + radius);
        return select(player, rules.around(player, player.getWorld(), area));
    }

    /// 在世界中显示一块领地的边界。
    public void inspect(Player player, Domain domain) {
        if (!platform.borders().isInReach(player, domain)) {
            platform.messages().fail(player, text("ui.domain.border.far", arg("domain", Texts.domain(domain)),
                    arg("range", platform.settings().borders().manual().viewDistance())));
            return;
        }
        platform.messages().send(player, "ui.domain.border.shown", arg("domain", Texts.domain(domain)));
        platform.borders().show(platform.sessions().of(player), Stream.concat(Stream.of(domain),
                platform.snapshot().children(domain.id()).stream()).map(Domain::id).toList());
    }

    /// 回到世界里选点、调整：显示线框，手里没有圈地工具时说明需要什么。
    ///
    /// @param reopen 玩家没有改动就按潜行 + Q 时，回到刚才的页面；为空表示不是从页面来的
    public void focus(Player player, @Nullable Runnable reopen) {
        PlayerSession session = platform.sessions().of(player);
        session.editor().touch();
        session.editor().leave(reopen);
        if (platform.wand().isHeldBy(player, session)) {
            return;
        }
        if (player.hasPermission(Permissions.WAND) && !platform.wand().isCarriedBy(player)) {
            giveWand(player);
        } else {
            platform.messages().send(player, text(session.editor().previewing() ? "wand.pick.needed" : "wand.needed",
                    arg("wand", platform.wand().name(player))));
        }
    }

    /// 只给管理员：金锄头能烧成金粒，谁都能领就等于白送金子。
    public void giveWand(Player player) {
        boolean full = !player.getInventory().addItem(platform.wand().create(platform.messages(), player)).isEmpty();
        platform.messages().send(player, full ? text("wand.inventory_full") : text("wand.given", arg("wand", platform.wand().name(player))));
    }

    /// 还没有选地时的提示，说清楚用什么圈。
    public Component nothingSelected(Player player) {
        return text("create.no_selection", arg("wand", platform.wand().name(player)));
    }

    private Component nothingToAdjust(Player player) {
        return text("edit.none", arg("wand", platform.wand().name(player)));
    }

    /// 开始编辑一块领地。
    ///
    /// @return 是否已经处于这块领地的编辑中
    public boolean begin(Player player, Domain domain) {
        return begin(player, domain, false);
    }

    public boolean beginArrival(Player player, Domain domain, boolean adminTicket) {
        boolean scoped = adminTicket
                && player.hasPermission(Permissions.ADMIN_BYPASS) && Permissions.administers(platform, player, domain)
                && !Role.of(platform.snapshot(), domain, player.getUniqueId()).atLeast(Role.OWNER)
                && !platform.sessions().actor(player).bypassChecks();
        return begin(player, domain, scoped);
    }

    private boolean begin(Player player, Domain domain, boolean scoped) {
        PlayerSession session = platform.sessions().of(player);
        EditorState state = session.editor();
        if (state.regions != null || state.binding != null || state.floorParent != null || scoped && state.requested != null) {
            platform.messages().fail(player, text("ui.regions.busy"));
            return false;
        }
        if (!scoped && !platform.sessions().actor(player).bypassChecks()
                && (domain.isTopLevel() || !cn.chlchun.yiyundomain.core.permission.ManagementAccess.allows(platform.snapshot(), domain,
                        player.getUniqueId(), cn.chlchun.yiyundomain.api.Management.CHILD_EDIT))
                && !Role.of(platform.snapshot(), domain, player.getUniqueId()).atLeast(Role.OWNER)) {
            platform.messages().fail(player, platform.failures(List.of(new Failure.NoPermission(domain.id(), true))));
            return false;
        }
        List<Failure> failures = platform.service().rules().checkEditable(platform.snapshot(), domain.id());
        if (!failures.isEmpty() && !scoped && !platform.sessions().actor(player).bypassChecks()) {
            platform.messages().fail(player, platform.failures(failures));
            return false;
        }
        if (domain.shape().regions().size() > 1) {
            if (scoped) {
                if (state.selection != null || !track(player, RegionDraft.edit(domain))) {
                    platform.messages().fail(player, text("ui.regions.busy"));
                    return false;
                }
                authorizeResize(player, state, domain);
            }
            platform.ui().open(player, new RegionsPage(domain.id()));
            return false;
        }
        if (state.edit == null || !domain.id().equals(state.edit.domain())) {
            state.edit = EditSession.of(domain);
            platform.messages().send(player, "edit.started", arg("domain", Texts.domain(domain)));
        }
        if (scoped) { authorizeResize(player, state, domain); }
        state.touch();
        return true;
    }

    private void authorizeResize(Player player, EditorState state, Domain domain) {
        state.authorizedResize = new EditorState.ResizeGrant(domain.id(), domain.version(), state.edit, state.regions,
                System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(5));
        platform.journal().record(player.getUniqueId().toString(), "resize.temporary", domain.id().toString());
    }

    private @Nullable Domain checkResizeGrant(Player player, EditorState state) {
        var grant = state.authorizedResize;
        if (grant == null) { return null; }
        Domain current = platform.snapshot().domain(grant.domain());
        if (current == null || !grant.matches(state, current, System.nanoTime())
                || !player.hasPermission(Permissions.ADMIN_BYPASS) || !Permissions.administers(platform, player, current)) {
            state.authorizedResize = null;
            platform.journal().record(player.getUniqueId().toString(), "resize.ended", String.valueOf(grant.domain()));
            return null;
        }
        return current;
    }

    public Actor resizeActor(Player player, @Nullable Domain domain) {
        Actor actor = platform.sessions().actor(player);
        if (domain == null || actor.bypassChecks()) { return actor; }
        Domain allowed = checkResizeGrant(player, platform.sessions().of(player).editor());
        return allowed != null && domain.id().equals(allowed.id()) && domain.version() == allowed.version() ? actor.withBypass() : actor;
    }

    /// 附属插件请求玩家编辑一块领地。回调在玩家线程上执行一次。
    public void request(Player player, Domain domain, Consumer<Optional<Cuboid>> done) {
        EditorState state = platform.sessions().of(player).editor();
        if (platform.network().isRemote(domain) || !begin(player, domain)) {
            done.accept(Optional.empty());
            return;
        }
        state.finish(null);
        state.requested = new EditorState.Requested(Objects.requireNonNull(state.edit), done);
        focus(player, null);
        panel(player);
    }

    /// 附属插件请求玩家调整一个范围，确认后不创建领地。
    public void request(Player player, Cuboid draft, Consumer<Optional<Cuboid>> done) {
        request(player, null, draft, done);
    }

    public void request(Player player, @Nullable Domain regionOwner, Cuboid draft, Consumer<Optional<Cuboid>> done) {
        EditorState state = platform.sessions().of(player).editor();
        if (state.regions != null || state.binding != null || state.floorParent != null
                || regionOwner != null && (platform.network().isRemote(regionOwner) || !player.getWorld().getUID().equals(regionOwner.world()))) {
            done.accept(Optional.empty());
            return;
        }
        state.finish(null);
        state.edit = null;
        state.selection = EditSession.selection(player.getWorld().getUID(), draft);
        state.requested = new EditorState.Requested(state.selection, done, regionOwner);
        focus(player, null);
        panel(player);
    }

    /// 附属请求的编辑被取消、取代时通知它。
    private static void settle(EditorState state) {
        if (state.requested != null && state.requested.session() != state.edit && state.requested.session() != state.selection) {
            state.finish(null);
        }
    }

    /// 玩家下线。
    public void abandon(PlayerSession session) {
        EditorState state = session.editor();
        if (state.requested != null) {
            if (state.isRequested(state.selection)) {
                state.selection = null;
            }
            state.finish(null);
        }
    }

    /// 对当前草稿执行一次操作，并显示停住的原因。没有草稿或世界没有加载时返回 `false`。
    public boolean modify(Player player, Operation operation) {
        EditorState state = platform.sessions().of(player).editor();
        EditSession active = state.active();
        FaceLimits limits = active == null ? null : rules.faces(player, active);
        if (active == null || limits == null) {
            platform.messages().fail(player, nothingToAdjust(player));
            return false;
        }
        FaceStop stop = active.step(() -> operation.apply(active, limits));
        if (stop != null) {
            state.notice(Texts.stop(platform.snapshot(), stop));
        }
        state.touch();
        return true;
    }

    @FunctionalInterface
    public interface Operation {
        @Nullable FaceStop apply(EditSession session, FaceLimits limits);
    }

    public boolean bind(Player player, Domain parent, @Nullable Cuboid selected) {
        EditorState state = platform.sessions().of(player).editor();
        if (!player.hasPermission(Permissions.CREATE) || state.requested != null || state.edit != null || state.regions != null
                || state.binding != null || !parent.world().equals(player.getWorld().getUID())
                || platform.network().isRemote(parent)) { return false; }
        state.discard();
        state.binding = Draft.Parent.of(parent);
        state.boundFlat = parent.isFlat() && platform.service().mode(parent.world()) == ClaimMode.FLAT;
        if (selected != null) { select(player, selected); }
        return true;
    }

    public boolean track(Player player, RegionDraft draft) {
        EditorState state = platform.sessions().of(player).editor();
        if (state.requested != null || state.floorParent != null || state.edit != null || !player.getWorld().getUID().equals(draft.world())
                || state.binding != null && !state.binding.equals(draft.parent())
                || state.regions != null && state.regions != draft) { return false; }
        state.clearSelection();
        state.binding = null;
        state.regions = draft;
        state.rendered = null;
        state.touch();
        return true;
    }

    public boolean pick(Player player, RegionDraft draft, RegionDraft.Operation operation, int part) {
        if (draft.operation() != null || !track(player, draft)) { return false; }
        draft.start(operation, part);
        if (operation == RegionDraft.Operation.RESIZE) { select(player, draft.shape().region(part).bounds()); }
        return true;
    }

    public void consumeSelection(Player player, EditSession session, Cuboid bounds) {
        EditorState state = platform.sessions().of(player).editor();
        if (state.selection == session && session.draft().equals(bounds) && state.regions == null && state.binding == null
                && state.requested == null && state.edit == null) { state.clearSelection(); }
    }

    public void endRegions(Player player, RegionDraft draft) {
        EditorState state = platform.sessions().of(player).editor();
        if (state.regions == draft) {
            draft.stop();
            state.discard();
        }
    }

    public void acceptRegion(Player player, boolean apply) {
        acceptRegion(player, apply, null);
    }

    public void acceptRegion(Player player, boolean apply, @Nullable View menu) {
        EditorState state = platform.sessions().of(player).editor();
        var draft = state.regions;
        if (draft == null) { return; }
        if (apply && draft.domain() != null) {
            if (draft.operation() == RegionDraft.Operation.RESIZE) { platform.ui().open(player, new EditPage()); }
            else { showRegions(player, state, draft); }
            return;
        }
        if (draft.operation() != null && !finishRegion(player, draft, apply, menu == null ? state::notice : menu::fail)) { return; }
        if (menu != null) { menu.refresh(); }
        else { showRegions(player, state, draft); }
    }

    public boolean finishRegion(Player player, RegionDraft draft, boolean apply, Consumer<Component> failure) {
        EditorState state = platform.sessions().of(player).editor();
        if (state.regions != draft || draft.operation() == null || apply && draft.domain() != null) {
            failure.accept(text("ui.regions.stale"));
            return false;
        }
        DomainShape proposed = null;
        if (apply) {
            if (state.selection == null || !draft.world().equals(state.selection.world()) || !draft.world().equals(player.getWorld().getUID())) {
                failure.accept(text("ui.regions.selection"));
                return false;
            }
            try {
                if (!platform.service().rules().safe(state.selection.draft(), 0)) { throw new IllegalArgumentException(); }
                proposed = draft.preview(state.selection.draft());
                if (!platform.service().rules().safe(proposed, 0)) { throw new IllegalArgumentException(); }
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                failure.accept(text("ui.regions.invalid"));
                return false;
            }
        }
        state.finishRegion(proposed);
        if (draft.domain() != null) { state.regions = null; }
        return true;
    }

    void showRegions(Player player, EditorState state, RegionDraft draft) {
        if (!state.returnToPage()) {
            platform.ui().open(player, draft.domain() == null ? new CreatePage() : new RegionsPage(draft.domain()));
        }
    }

    public void selectBounded(Player player, Cuboid bounds) {
        var world = player.getWorld().getUID();
        if (!platform.service().rules().safe(bounds, 0)) { platform.messages().fail(player, text("failure.unsafe_selection")); return; }
        var parent = DomainService.enclosing(platform.snapshot(), world, bounds);
        if (parent == null || !parent.isFlat()) { platform.messages().fail(player, text("failure.flat_parent")); return; }
        var work = new RegionDraft(world, null, 0, DomainShape.of(bounds), Draft.Parent.of(parent));
        if (!track(player, work)) { platform.messages().fail(player, text("ui.regions.busy")); return; }
        platform.messages().send(player, text("panel.selection", arg("size", Texts.extent(bounds, ClaimMode.CUBOID))));
    }

    public boolean select(Player player, Cuboid bounds) {
        EditorState state = platform.sessions().of(player).editor();
        UUID world = player.getWorld().getUID();
        if (!rules.canSelect(state, world)) {
            platform.messages().fail(player, text("ui.regions.busy"));
            return false;
        }
        if (state.selection == null || !state.selection.world().equals(world)) {
            state.selection = EditSession.selection(world, bounds);
        } else {
            state.selection.set(bounds);
        }
        state.edit = null;
        state.pending = null;
        state.touch();
        return true;
    }

    /// 取消编辑；没有编辑时清除选区。
    public void cancel(Player player) {
        EditorState state = platform.sessions().of(player).editor();
        if (state.regions != null && state.regions.operation() != null) {
            acceptRegion(player, false);
            return;
        }
        if (state.regions != null) {
            RegionDraft work = state.regions;
            DomainShape shape = work.shape();
            platform.ui().open(player, new ConfirmPage(text("ui.draft_exit.discard"), List.of(text("ui.draft_exit.all")),
                    text("ui.draft_exit.discard"), next -> {
                        if (next.regions() != work || work.operation() != null || !shape.equals(work.shape())) {
                            next.fail(text("ui.regions.stale"));
                            return;
                        }
                        endRegions(player, work);
                        next.close();
                        platform.messages().send(player, "edit.cancelled");
                    }));
            return;
        }
        if (state.edit == null && state.requested == null && state.binding != null) {
            state.discard();
            platform.messages().send(player, "edit.cancelled");
            return;
        }
        if (state.active() == null) {
            platform.messages().fail(player, nothingToAdjust(player));
            return;
        }
        if (state.edit != null) {
            state.edit = null;
        } else {
            state.clearSelection();
        }
        platform.messages().send(player, "edit.cancelled");
    }

    /// 在别人修改后的边界上继续编辑。
    public void rebase(Player player) {
        EditSession edit = platform.sessions().of(player).editor().edit;
        Domain domain = edit == null || edit.domain() == null ? null : platform.snapshot().domain(edit.domain());
        if (edit == null || domain == null) {
            platform.messages().fail(player, nothingToAdjust(player));
            return;
        }
        edit.rebase(domain);
        platform.messages().send(player, "edit.rebased");
    }

    /// 编辑期间领地被改过时：边界没有变就自动跟上版本号，边界变了就让玩家选择。
    ///
    /// @return 是否需要玩家处理
    private boolean checkStale(Player player, EditSession edit) {
        Domain domain = edit.domain() == null ? null : platform.snapshot().domain(edit.domain());
        if (domain == null || !edit.isStale(domain)) {
            return false;
        }
        // 从数据库恢复的草稿只记录了版本号，不知道当时的边界，无法判断边界是否变过，一律询问。
        if (!edit.isResumed() && domain.bounds().equals(edit.original())) {
            edit.rebase(domain);
            return false;
        }
        platform.messages().send(player, text("edit.stale", arg("domain", Texts.domain(domain)),
                arg("current", Texts.size(domain.shape())), arg("draft", Texts.size(edit.draft())))
                .append(Component.space()).append(button("button.rebase", "/yd resize rebase"))
                .append(Component.space()).append(button("button.cancel", "/yd resize cancel")));
        return true;
    }

    public boolean requestedSelection(Player player) {
        EditorState state = platform.sessions().of(player).editor();
        return state.edit == null && state.isRequested(state.selection);
    }

    public void commit(Player player) {
        var work = platform.sessions().of(player).editor().regions;
        if (work != null && work.operation() != null) {
            acceptRegion(player, true);
            return;
        }
        commit(player, (domain, refund) -> platform.messages().send(player, text("edit.committed", arg("domain", Texts.domain(domain)),
                arg("size", Texts.size(domain.shape()))).append(refund)), message -> platform.messages().fail(player, message));
    }

    /// 提交扩缩。写线程会再做一次权威校验，失败时草稿保留。
    ///
    /// @param success 调整后的领地，和接在结果后面、说明退了多少钱的一句
    public void commit(Player player, BiConsumer<Domain, Component> success, Consumer<Component> failure) {
        commit(player, null, success, failure);
    }

    public void commit(Player player, @Nullable BigDecimal expected, BiConsumer<Domain, Component> success, Consumer<Component> failure) {
        PlayerSession session = platform.sessions().of(player);
        EditorState state = session.editor();
        EditSession edit = state.edit;
        if (edit == null && state.isRequested(state.selection)) {
            Cuboid chosen = Objects.requireNonNull(state.selection).draft();
            state.clearSelection();
            state.finish(chosen);
            return;
        }
        World world = edit == null ? null : rules.world(edit);
        if (edit == null || edit.domain() == null || world == null) {
            failure.accept(nothingToAdjust(player));
            return;
        }
        if (checkStale(player, edit)) {
            return;
        }
        if (!edit.isChanged()) {
            failure.accept(text("edit.unchanged"));
            return;
        }
        Cuboid submitted = edit.draft();
        Domain before = platform.snapshot().domain(edit.domain());
        BigDecimal price = before == null ? BigDecimal.ZERO : rules.price(player, edit.world(), before, submitted);
        Component refund = Texts.refunded(price.negate(), platform::money);
        platform.respond(player, platform.service().resize(resizeActor(player, before), edit.domain(), submitted,
                edit.baseVersion(), rules.limits(player, before), height(world), expected == null ? price : expected), domain -> {
            if (state.edit == edit) {
                state.edit = null;
            }
            platform.borders().celebrate(player, session, domain);
            success.accept(domain, refund);
            if (state.isRequested(edit)) {
                state.finish(domain.bounds());
            }
        }, failure);
    }

    public void create(Player player, String name) {
        create(player, name, RuleSet.EMPTY, domain -> platform.messages().send(player, text("create.done",
                arg("domain", Texts.domain(domain)), arg("size", Texts.size(domain.shape()))).append(Component.newline())
                .append(Component.join(JoinConfiguration.spaces(), platform.ui().button("button.members", () -> Pages.of("members", domain.id())),
                        platform.ui().button("button.permissions", () -> Pages.of("rules", domain.id())),
                        platform.ui().button("button.manage", () -> Pages.of("domain", domain.id()))))),
                message -> platform.messages().fail(player, message));
    }

    /// 用当前选区创建领地。
    public void create(Player player, String name, RuleSet guestRules, Consumer<Domain> success, Consumer<Component> failure) {
        create(player, name, guestRules, null, success, failure);
    }

    public void create(Player player, String name, RuleSet guestRules, @Nullable BigDecimal expected,
                       Consumer<Domain> success, Consumer<Component> failure) {
        create(player, name, guestRules, expected, null, null, success, failure);
    }

    public void create(Player player, String name, RuleSet guestRules, @Nullable BigDecimal expected,
                       @Nullable DomainShape confirmed, Draft.@Nullable Parent binding,
                       Consumer<Domain> success, Consumer<Component> failure) {
        PlayerSession session = platform.sessions().of(player);
        EditorState state = session.editor();
        EditSession selection = state.selection;
        RegionDraft draft = state.regions;
        World world = draft != null ? player.getWorld() : selection == null ? null : rules.world(selection);
        if (!player.hasPermission(Permissions.CREATE)) { failure.accept(text("ui.need.permission")); return; }
        if (world == null || !world.equals(player.getWorld()) || state.requested != null || draft != null && (draft.domain() != null || draft.operation() != null
                || !world.getUID().equals(draft.world()))) {
            failure.accept(nothingSelected(player));
            return;
        }
        if (draft == null && !platform.service().rules().safe(Objects.requireNonNull(selection).draft(), 0)) {
            failure.accept(text("failure.unsafe_selection"));
            return;
        }
        DomainShape submitted = draft == null ? platform.service().selection(platform.snapshot(), world.getUID(), selection.draft()) : draft.shape();
        var locked = state.binding();
        if (confirmed != null && (!confirmed.equals(submitted) || locked != null && !locked.equals(binding))) {
            failure.accept(text("ui.regions.stale"));
            return;
        }
        if (DomainClaimConfirmedEvent.getHandlerList().getRegisteredListeners().length > 0) {
            new DomainClaimConfirmedEvent(player, world.getUID(), submitted, name).callEvent();
        }
        var parent = platform.snapshot().strictlyEnclosing(world.getUID(), submitted);
        var owner = parent == null ? player.getUniqueId() : parent.owner();
        var parentLock = locked != null ? locked : binding != null ? binding : Draft.Parent.of(parent);
        platform.respond(player, platform.service().create(platform.sessions().actor(player), name, owner,
                world.getUID(), submitted, guestRules, rules.limits(player, parent), height(world), true, expected, parentLock), domain -> {
            if (state.regions == draft && state.selection == selection && (draft == null ? selection.draft().equals(submitted.envelope())
                    : draft.shape().equals(submitted))) { state.discard(); }
            platform.borders().celebrate(player, session, domain);
            success.accept(domain);
        }, failure);
    }

    /// 聊天栏里的草稿面板，用命令调整时显示。
    public void panel(Player player) {
        EditorState state = platform.sessions().of(player).editor();
        EditSession active = state.active();
        if (active == null) {
            platform.messages().fail(player, nothingToAdjust(player));
            return;
        }
        boolean flat = state.flat(platform.service());
        platform.messages().send(player, EditPanel.summary(platform.snapshot(), active, flat ? ClaimMode.FLAT : ClaimMode.CUBOID));
        platform.messages().line(player, EditPanel.buttons(active.domain() == null && state.regions == null && !state.isRequested(active), flat));
    }

    /// 高度拉满。
    public static @Nullable FaceStop fullHeight(EditSession session, FaceLimits limits) {
        if (limits.flat()) { return new FaceStop.Constraint("yiyundomain", "yiyundomain.failure.claim_dimension"); }
        session.moveTo(Face.DOWN, limits.height().minY(), limits);
        session.moveTo(Face.UP, limits.height().maxY(), limits);
        return session.draft().size(Axis.Y) == limits.height().maxY() - limits.height().minY() + 1 ? null
                : limits.reach(session.draft(), Face.UP, limits.height().maxY()).stop();
    }
}
