/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.text.Titles;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 创建领地：没有选区时提供快速圈地，有选区时确认名称、价格和用途。
public final class CreatePage extends Page implements Page.Editing {

    @Override
    public String id() {
        return "create";
    }

    @Override
    public Screen render(View view) {
        View.Draft draft = view.draft();
        Screen.Builder screen = Screen.of(this, text("ui.create.title"), view.wandIcon());
        RegionDraft work = view.regions();
        if (work != null && work.domain() != null) {
            screen.info(text("ui.regions.busy"));
            screen.button("regions", Icons.BORDER).opens(() -> new RegionsPage(work.domain()));
        } else if (work != null && work.operation() != null) {
            RegionsPage.pending(screen.variant("pending"), work);
        } else if (work != null) {
            confirm(view, work.world(), work.shape(), screen);
        } else if (draft == null || draft.session().domain() != null) {
            if (view.binding() != null) {
                Domain parent = view.binding().id() == null ? null : view.snapshot().domain(view.binding().id());
                if (parent != null) {
                    screen.info("ui.card.parent", Texts.domain(parent));
                    screen.info("ui.card.owner", Component.text(view.name(parent.owner())));
                }
                discard(screen);
            }
            start(view, screen.variant("start"));
        } else if (draft.staged() || !view.services().domains().rules().safe(draft.session().draft(), 0)) {
            screen.info(text("ui.regions.invalid"));
            discard(screen);
        } else {
            UUID world = draft.session().world();
            confirm(view, world, view.services().domains().selection(view.snapshot(), world, draft.session().draft()), screen);
        }
        return screen.build();
    }

    private void start(View view, Screen.Builder screen) {
        LimitProfile limits = view.limits();
        int largest = Math.clamp((Math.min(limits.sizeX().max(), limits.sizeZ().max()) - 1) / 2, 1, 128);
        int smallest = Math.min(largest, Math.max(1, Math.ceilDiv(Math.max(limits.sizeX().min(), limits.sizeZ().min()) - 1, 2)));
        screen.info(text("ui.create.start"));
        screen.info("ui.main.count", Usage.count(view));
        screen.fact(NearbyPage.nearest(view));
        screen.number("radius", Icons.HERE, Math.clamp(16, smallest, largest), smallest, largest, 1).desc();
        screen.button("around", Icons.MAXIMIZE).about(text(view.services().domains().mode(view.here().world()) == ClaimMode.CUBOID
                ? "ui.create.around.desc" : "ui.create.around.flat")).primary().on((v, _) -> {
            int radius = (int) form().number("radius");
            v.act((platform, player) -> {
                if (platform.editor().around(player, radius)) { v.refresh(); }
            });
        });
        screen.button("wand", view.wandIcon()).label(text("ui.create.wand", arg("wand", view.wand()))).desc().on((v, _) -> v.leave());
    }

    static void discount(View view, Screen.Builder screen, DomainService.Quote quote) {
        if (quote.saved().signum() > 0 && !view.actor().skips("economy")) {
            Component rate = text("format.percent", arg("value", quote.total().movePointRight(2).divide(quote.original(), 2,
                    java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()));
            screen.info(text("ui.price.discount", arg("original", view.money(quote.original())), arg("saved", view.money(quote.saved())),
                    arg("total", view.money(quote.total())), arg("rate", quote.promotion().isEmpty() ? rate :
                            text("format.promotion", arg("name", quote.promotion()), arg("rate", rate)))));
        }
    }

    private void confirm(View view, UUID world, DomainShape shape, Screen.Builder screen) {
        screen.variant("review");
        DomainSnapshot snapshot = view.snapshot();
        if (!view.here().world().equals(world)) {
            screen.info(text("network.on_site"));
            discard(screen);
            return;
        }
        Cuboid bounds = shape.envelope();
        var lock = view.binding() == null ? Draft.Parent.of(snapshot.strictlyEnclosing(world, shape)) : view.binding();
        Domain parent = lock.id() == null ? null : snapshot.domain(lock.id());
        DomainService domains = view.services().domains();
        UUID owner = parent == null ? view.player() : parent.owner();
        DomainService.Quote quote = domains.createQuote(snapshot, owner, world, shape);
        Money price = view.actor().skips("economy") ? Money.ZERO : new Money(quote.total());
        screen.argument("region_count", Component.text(shape.regions().size())).argument("size", Texts.size(shape))
                .argument("area", Component.text(shape.footprintArea())).argument("volume", Component.text(shape.volume()))
                .argument("is_flat", Component.text(shape.flat())).argument("has_cost", Component.text(!price.isZero()))
                .argument("price", price.isZero() ? text("ui.free") : view.money(price));
        screen.info(RegionsPage.summary(shape));
        String visibility = "ui.create.map." + view.mapVisibility(world, parent != null);
        if (view.hasText(id(), visibility)) { screen.info(text(visibility)); }
        var policy = domains.rules().regionPolicy();
        screen.info(text(shape.flat() ? "ui.create.flat" : "ui.create.cuboid",
                arg("limit", lock.id() == null ? policy.perDomain() : policy.perChild())));
        if (shape.regions().size() == 1) { screen.info("ui.card.size", Texts.extent(shape)); }
        if (!shape.flat()) { screen.info("ui.card.height", text("ui.card.from_to", arg("from", bounds.minY()), arg("to", bounds.maxY()))); }
        if (parent != null) {
            screen.info("ui.card.parent", Texts.domain(parent));
            screen.info("ui.card.owner", Component.text(view.name(owner)));
        }
        BigDecimal balance = view.balance();
        if (balance != null) {
            discount(view, screen, quote);
            screen.info("ui.create.price", price.isZero() ? text("ui.free") : view.money(price));
            screen.info("ui.main.balance", view.money(balance));
        }
        // 名称在下面填写，这里只看范围本身有没有问题。
        var bindingProblem = DomainService.checkParent(snapshot, world, shape, lock);
        List<Failure> problems = domains.assessCreate(snapshot, view.actor(), "", owner, world, shape, parent == null ? view.limits() : view.limits(parent), view.height(), true).failures().stream()
                .filter(failure -> !(failure instanceof Failure.NameInvalid) && !(failure instanceof Failure.NameTaken)).toList();
        if (bindingProblem != null) { problems = List.of(bindingProblem); }
        Component problem = problems.isEmpty() ? null : view.failures(problems);
        if (problem != null) {
            screen.info(text("ui.create.problem", arg("reason", problem)));
        }
        screen.input("name", Icons.EDIT, Titles.suggest(view.snapshot(), parent == null ? view.playerName() : parent.name()), 32).desc();
        List<Input.Option> uses = new ArrayList<>();
        uses.add(new Input.Option("none", text("ui.create.use.none")));
        if (parent == null || view.can(parent, cn.chlchun.yiyundomain.api.Management.RULE_GUEST)) {
            view.roleDefaults().presets().stream().filter(Presets.Preset::area).forEach(preset -> uses.add(new Input.Option(preset.id(), Roles.preset(view, preset))));
        }
        screen.choice("use", Icons.PRESET, "none", uses).desc();
        screen.button("create", Icons.CONFIRM).label(text(parent == null ? "ui.create.create" : "ui.subdomains.create")).desc().primary().blocked(problem).on((v, _) -> {
            Presets.Preset use = view.roleDefaults().presets().stream().filter(item -> item.area() && item.id().equals(form().text("use"))).findFirst().orElse(null);
            v.act((platform, player) -> platform.editor().create(player, form().text("name"), use == null ? RuleSet.EMPTY : use.rules(), price.amount(), shape, lock,
                    created -> {
                        v.replace(new ManagePage(created.id()));
                        v.celebrate(text("ui.create.done"));
                    }, v::fail));
        });
        RegionDraft work = view.regions() == null ? new RegionDraft(world, null, 0, shape, lock) : view.regions();
        if (parent != null && parent.isFlat()) { dimension(view, screen, work); }
        screen.button("add", Icons.ADD).on((next, _) -> RegionsPage.pick(next, work, RegionDraft.Operation.ADD, 0));
        screen.button("cut", Icons.REMOVE).on((next, _) -> RegionsPage.pick(next, work, RegionDraft.Operation.CUT, 0));
        screen.button("regions", Icons.BORDER).on((next, _) -> next.act((platform, player) -> {
            if (platform.editor().track(player, work)) { next.open(new RegionsPage(null)); }
            else { next.fail(text("ui.regions.busy")); }
        }));
        RegionsPage.history(screen, work);
        if (view.regions() == null) {
            screen.button("adjust", Icons.RESIZE).desc().opens(() -> new EditPage(true));
            if (view.binding() == null) { suggest(view, screen, world, bounds, parent); }
        } else if (shape.regions().size() == 1) {
            screen.button("adjust", Icons.RESIZE).desc().on((next, _) -> RegionsPage.pick(next, work,
                    RegionDraft.Operation.RESIZE, shape.regions().getFirst().id()));
        }
        if (parent != null && !parent.shape().covers(shape)) {
            screen.button("clip", Icons.LIMIT).on((next, _) -> next.act((platform, player) -> {
                try {
                    DomainShape clipped = RegionDraft.clip(shape, parent.shape());
                    if (!platform.editor().track(player, work)) { next.fail(text("ui.regions.busy")); return; }
                    work.stage(clipped);
                    next.refresh();
                } catch (IllegalArgumentException | ArithmeticException invalid) { next.fail(text("ui.regions.invalid")); }
            }));
        }
        discard(screen);
    }

    private void dimension(View view, Screen.Builder screen, RegionDraft work) {
        DomainShape shape = work.shape();
        int low = view.height().minY();
        int high = view.height().maxY();
        if (shape.flat()) {
            int bottom = Math.clamp(view.here().y(), low, high);
            screen.number("bottom", Icons.HEIGHT, bottom, low, high, 1);
            screen.number("top", Icons.HEIGHT, Math.min(high, bottom + 4), low, high, 1);
        }
        screen.button(shape.flat() ? "bounded" : "unbounded", Icons.HEIGHT).on((next, _) -> next.act((platform, player) -> {
            try {
                DomainShape changed = shape.flat() ? shape.bounded((int) form().number("bottom"), (int) form().number("top"))
                        : shape.asFlat(low, high);
                if (!work.shape().equals(shape) || !platform.editor().track(player, work)) { next.fail(text("ui.regions.stale")); return; }
                work.stage(changed);
                next.refresh();
            } catch (IllegalArgumentException | ArithmeticException invalid) { next.fail(text("ui.regions.invalid")); }
        }));
    }

    private static void suggest(View view, Screen.Builder screen, UUID world, Cuboid bounds, @Nullable Domain parent) {
        var options = parent == null ? view.snapshot().intersecting(world, bounds.expand(1, 1)) : List.of(parent);
        for (Domain target : options) {
            if (view.isRemote(target) || !view.role(target).atLeast(Role.OWNER)) { continue; }
            try {
                DomainShape changed = parent == null ? target.shape().addUncovered(bounds) : target.shape().subtract(bounds);
                if (changed.equals(target.shape()) || !view.services().domains().assessResize(view.snapshot(), view.actor(), target,
                        changed, view.limits(target), view.height()).failures().isEmpty()) { continue; }
                Component label = text(parent == null ? "ui.create.extend" : "ui.create.subtract", arg("domain", Texts.domain(target)));
                screen.button("extend", Icons.BORDER).label(label).on((next, _) ->
                        RegionChange.reviewSelection(next, target, changed, label, saved -> saved.replace(new RegionsPage(target.id()))));
                return;
            } catch (IllegalArgumentException | ArithmeticException ignored) { continue; }
        }
    }

    @Override
    public boolean interceptBack(View view, boolean closing) {
        var work = view.regions();
        var draft = view.draft();
        if (work != null ? work.domain() != null : draft == null || draft.session().domain() != null || draft.staged()) { return false; }
        view.open(new DraftExitPage(text("ui.draft_exit.create"), text("ui.regions.done"), View::back,
                text("ui.draft_exit.all"), discardAction(view, true)));
        return true;
    }

    private void discard(Screen.Builder screen) {
        screen.button("discard", Icons.RESET).desc().on((next, _) ->
                DraftExitPage.confirmDiscard(next, text("ui.draft_exit.all"), discardAction(next, false)));
    }

    private Consumer<View> discardAction(View view, boolean exit) {
        var work = view.regions();
        var draft = view.draft();
        var binding = view.binding();
        var shape = work == null ? null : work.shape();
        var bounds = draft == null ? null : draft.session().draft();
        return next -> next.act((platform, player) -> {
            var active = next.draft();
            if (next.regions() != work || !Objects.equals(binding, next.binding()) || work != null && !work.shape().equals(shape)
                    || (draft == null ? active != null : active == null || draft.session() != active.session() || !active.session().draft().equals(bounds))) {
                next.fail(text("ui.regions.stale"));
                return;
            }
            if (work != null) { platform.editor().endRegions(player, work); }
            else { platform.editor().cancel(player); }
            form().clear();
            if (exit) { next.backFrom(this); } else { next.back(); }
        });
    }
}
