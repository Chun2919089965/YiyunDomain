package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.RegionView;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.DomainAction;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

public final class RegionsPage extends Page implements Page.Editing {
    private final @Nullable DomainId domain;
    private RegionDraft work;
    private int selected;
    private boolean editable;

    public RegionsPage(@Nullable DomainId domain) { this.domain = domain; }

    @Override
    public String id() { return "regions"; }

    @Override
    public Screen render(View view) {
        editable = false;
        DomainRecord record = domain == null ? null : view.snapshot().record(domain);
        Domain current = record == null ? null : record.domain();
        var screen = Screen.of(this, text("ui.regions.title", arg("domain", current == null ? text("ui.create.title") : Texts.domain(current))), Icons.BORDER);
        var tracked = view.regions();
        if (tracked != null && !Objects.equals(tracked.domain(), domain)) {
            return screen.info(text("ui.regions.busy")).build();
        }
        if (tracked != null) { work = tracked; }
        if (domain != null && record == null || domain == null && view.regions() == null) {
            if (tracked != null) { stop(screen); }
            return screen.info(text("ui.gone.text")).build();
        }
        if (record != null) {
            DomainPage.describe(view, record, screen);
            Component blocked = !current.isTopLevel() && view.can(current, cn.chlchun.yiyundomain.api.Management.CHILD_EDIT)
                    ? DomainPage.uneditable(view, record) : DomainPage.denied(view, record,
                    view.resizeActor(current).bypassChecks() ? Role.OWNER : view.role(current), Role.OWNER);
            if (blocked != null) {
                if (tracked != null) { stop(screen); }
                return screen.info(blocked).build();
            }
            view.extend(id(), domain, screen);
        }
        if (tracked == null && current != null) {
            if (work != null && work.version() != current.version()) { form().clear(); }
            work = RegionDraft.edit(current);
        }
        if (current != null && work.version() != current.version()) {
            screen.info(text("ui.regions.stale"));
            stop(screen);
            return screen.build();
        }
        editable = true;
        fill(view, current, screen);
        return screen.build();
    }

    private void stop(Screen.Builder screen) {
        if (domain != null) {
            screen.button("stop", Icons.RESET).on((next, _) -> next.act((platform, player) -> {
                platform.editor().endRegions(player, work);
                next.refresh();
            }));
            return;
        }
        screen.button("discard", Icons.RESET).danger()
                .on((next, _) -> DraftExitPage.confirmDiscard(next, text("ui.draft_exit.all"), discardAction()));
    }

    private Consumer<View> discardAction() {
        RegionDraft draft = work;
        DomainShape shape = draft.shape();
        var operation = draft.operation();
        return view -> view.act((platform, player) -> {
            if (view.regions() != draft || work != draft || !shape.equals(work.shape()) || operation != work.operation()) {
                view.fail(text("ui.regions.stale"));
                return;
            }
            platform.editor().endRegions(player, draft);
            work = null;
            selected = 0;
            form().clear();
            view.backFrom(this);
        });
    }

    @Override
    public boolean interceptBack(View view, boolean closing) {
        if (!closing && selected != 0 && editable && work.operation() == null) {
            selected = 0;
            view.refresh();
            return true;
        }
        if (work == null || view.regions() != work) { return false; }
        if (domain != null) {
            view.act((platform, player) -> platform.editor().endRegions(player, work));
            if (!closing) { view.refresh(); }
            return !closing;
        }
        boolean pending = work.operation() != null;
        view.open(new DraftExitPage(pending ? text("ui.regions.staged") : summary(work.shape()), text("ui.regions.done"),
                !editable || pending ? null : next -> next.backFrom(this), text("ui.draft_exit.all"), discardAction()));
        return true;
    }

    private void fill(View view, @Nullable Domain current, Screen.Builder screen) {
        DomainShape shape = work.shape();
        screen.argument("region_count", Component.text(shape.regions().size())).argument("area", Component.text(shape.footprintArea()))
                .argument("volume", Component.text(shape.volume())).argument("is_flat", Component.text(shape.flat()));
        if (work.operation() != null && current != null) { reviewSelection(view, screen); return; }
        screen.info(summary(shape));
        if (work.operation() != null) { pending(screen, work); return; }
        if (selected != 0 && shape.regions().stream().noneMatch(part -> part.id() == selected)) { selected = 0; }
        screen.list(text("ui.regions.empty"));
        if (selected == 0) {
            for (RegionView part : shape.regions()) {
                Cuboid box = part.bounds();
                Component minimum = point(shape.flat(), box.minX(), box.minY(), box.minZ());
                Component maximum = point(shape.flat(), box.maxX(), box.maxY(), box.maxZ());
                Component size = shape.flat() ? Texts.footprint(box) : Texts.size(box);
                screen.entry("part_" + part.id(), Icons.BORDER, label(part))
                        .argument("id", part.id()).argument("name", part.name()).argument("has_name", !part.name().isBlank())
                        .argument("minimum", minimum).argument("maximum", maximum).argument("size", size)
                        .argument("length", box.sizeX()).argument("width", box.sizeZ()).argument("height", box.sizeY())
                        .argument("area", box.area()).argument("volume", box.volume())
                        .line(size).line(text("ui.regions.range", arg("minimum", minimum), arg("maximum", maximum)))
                        .on((next, _) -> { selected = part.id(); form().clear(); next.refresh(); });
            }
            if (current != null && view.draft() != null && view.regions() == null) {
                screen.button("add", Icons.ADD).on((next, _) -> selection(next, current, "ui.regions.add", shape::addUncovered));
                screen.button("cut", Icons.REMOVE).on((next, _) -> selection(next, current, "ui.regions.cut", shape::subtract));
            }
            screen.button("pick_add", Icons.WAND).on((next, _) -> pick(next, work, RegionDraft.Operation.ADD, 0));
            screen.button("pick_cut", Icons.REMOVE).on((next, _) -> pick(next, work, RegionDraft.Operation.CUT, 0));
            screen.button("optimize", Icons.EDIT).on((next, _) -> change(next, current, text("ui.regions.optimize"), shape::optimize));
            if (current == null) { history(screen, work); }
            screen.button("preview", Icons.BORDER).desc().blocked(work.world().equals(view.here().world())
                    && (current == null || !view.isRemote(current)) ? null : text("network.on_site")).on((next, _) ->
                    next.act((platform, player) -> {
                        platform.sessions().of(player).editor().previewRegions(work, region -> {
                            selected = region;
                            form().clear();
                        });
                        next.leave();
                    }));
            if (current == null) {
                screen.button("save", Icons.SAVE).label(text("ui.regions.done")).primary().on((next, _) -> next.back());
                stop(screen);
            } else {
                screen.input("source", Icons.HOME, "", 64);
                screen.button("combine", Icons.CREATE).on((next, _) -> combine(next, current));
            }
            return;
        }
        RegionView part = shape.region(selected);
        screen.info(text("ui.regions.selected", arg("region", label(part)), arg("size", shape.flat() ? Texts.footprint(part.bounds()) : Texts.size(part.bounds()))));
        var rename = screen.button("rename", Icons.EDIT).line(label(part)).on((next, click) -> {
            if (click.isRight()) {
                rename(next, current, shape, part, "");
                return;
            }
            next.prompt(text("ui.regions.rename_prompt", arg("id", part.id())), part.name(), 64, name -> {
                if (name.isBlank()) { next.fail(text("ui.regions.name_required")); return; }
                rename(next, current, shape, part, name);
            });
        });
        if (!view.dialog()) {
            rename.hint(text("ui.regions.rename_hint")).hint(text("ui.regions.clear_hint"));
        } else if (!part.name().isBlank()) {
            screen.button("clear_name", Icons.RESET).on((next, _) -> rename(next, current, shape, part, ""));
        }
        screen.button("resize", Icons.RESIZE).on((next, _) -> pick(next, work, RegionDraft.Operation.RESIZE, part.id()));
        screen.button("remove", Icons.DELETE).danger().on((next, _) -> change(next, current, text("ui.regions.remove"), () -> shape.remove(part.id())));
        screen.button("reset", Icons.RESET).on((next, _) -> { selected = 0; next.refresh(); });
        if (current != null) {
            screen.button("separate", Icons.CREATE).desc().on((next, _) ->
                    next.prompt(text("ui.regions.separate_prompt", arg("id", part.id())), "", 64, name -> separate(next, current, part, name)));
            screen.button("child", Icons.SUBDOMAIN).on((next, _) -> child(next, current, part));
        }
        for (Axis axis : Axis.values()) {
            if (axis == Axis.Y && shape.flat()) { continue; }
            screen.entry("split_" + axis.name(), Icons.WAND, text("ui.regions.split", arg("axis", axis.name())))
                    .on((next, _) -> {
                        var at = next.here();
                        if (!work.world().equals(at.world()) || current != null && next.isRemote(current)) { next.fail(text("network.on_site")); return; }
                        int coordinate = switch (axis) { case X -> at.x(); case Y -> at.y(); case Z -> at.z(); };
                        change(next, current, text("ui.regions.split", arg("axis", axis.name())), () -> shape.split(part.id(), axis, coordinate));
                    });
        }
        for (RegionView other : shape.regions()) {
            if (part.id() != other.id()) {
                screen.entry("merge_" + other.id(), Icons.ADD, text("ui.regions.merge", arg("id", other.id())))
                        .on((next, _) -> change(next, current, text("ui.regions.merge", arg("id", other.id())), () -> shape.merge(part.id(), other.id())));
            }
        }
    }

    private static Component label(RegionView part) {
        return text(part.name().isBlank() ? "ui.regions.part" : "ui.regions.named_part", arg("id", part.id()), arg("name", part.name()));
    }

    private static Component point(boolean flat, int east, int height, int south) {
        return text(flat ? "ui.regions.point_flat" : "ui.regions.point", arg("x", east), arg("y", height), arg("z", south));
    }

    static Component summary(DomainShape shape) {
        if (shape.flat()) { return Texts.size(shape); }
        return text("ui.regions.summary", arg("count", shape.regions().size()), arg("area", shape.footprintArea()),
                arg("volume", shape.volume()));
    }

    private void reset(Domain current) {
        work = RegionDraft.edit(current);
        selected = 0;
        form().clear();
    }

    private void selection(View view, Domain current, String label, java.util.function.Function<Cuboid, DomainShape> action) {
        var draft = view.draft();
        if (draft == null) { view.fail(text("ui.regions.selection")); return; }
        try {
            RegionChange.reviewSelection(view, current, action.apply(draft.session().draft()), text(label), View::refresh);
        } catch (IllegalArgumentException | ArithmeticException invalid) { view.fail(text("ui.regions.invalid")); }
    }

    private void rename(View view, @Nullable Domain current, DomainShape shape, RegionView part, String name) {
        if (selected != part.id() || !work.shape().equals(shape) || work.operation() != null
                || (current == null ? view.regions() != work : !current.equals(view.snapshot().domain(domain)))) {
            view.fail(text("ui.regions.stale"));
            return;
        }
        if (part.name().equals(name)) {
            view.fail(text(name.isEmpty() ? "ui.regions.unnamed" : "ui.regions.name_unchanged"));
            return;
        }
        DomainShape renamed;
        try {
            renamed = shape.rename(part.id(), name);
        } catch (IllegalArgumentException invalid) {
            view.fail(text("ui.regions.name_invalid"));
            return;
        }
        Component notice = name.isEmpty() ? text("ui.regions.cleared", arg("name", part.name()))
                : text("ui.regions.renamed", arg("id", part.id()), arg("name", name));
        RegionDraft draft = work;
        view.act((platform, player) -> {
            if (current == null) {
                if (!platform.editor().track(player, draft)) { view.fail(text("ui.regions.busy")); return; }
                draft.stage(renamed);
                view.notice(notice);
                return;
            }
            var height = platform.network().height(current);
            if (height == null) { view.fail(text("network.on_site")); return; }
            view.run(() -> view.services().domains().reshape(view.resizeActor(current), current.id(), renamed, current.version(),
                    view.limits(current), height, BigDecimal.ZERO), _ -> {
                if (view.regions() == draft && draft.operation() == null) { platform.editor().endRegions(player, draft); }
                view.notice(notice);
            });
        });
    }

    private void change(View view, @Nullable Domain current, Component label, Supplier<DomainShape> change) {
        try {
            DomainShape proposed = change.get();
            if (work.shape().equals(proposed)) { view.fail(text("edit.unchanged")); return; }
            if (current != null) {
                RegionChange.review(view, current, proposed, label, next -> {
                    form().clear();
                    next.refresh();
                });
                return;
            }
            view.act((platform, player) -> {
                if (!platform.service().rules().safe(proposed, 0)) { view.fail(text("ui.regions.invalid")); return; }
                if (!platform.editor().track(player, work)) { view.fail(text("ui.regions.busy")); return; }
                work.stage(proposed);
                selected = 0;
                view.refresh();
            });
        } catch (IllegalArgumentException | ArithmeticException error) {
            view.fail(text("ui.regions.invalid"));
        }
    }

    static void pick(View view, RegionDraft draft, RegionDraft.Operation operation, int part) {
        view.act((platform, player) -> {
            if (!platform.editor().pick(player, draft, operation, part)) { view.fail(text("ui.regions.busy")); return; }
            if (operation == RegionDraft.Operation.RESIZE) { view.open(new EditPage()); }
            else { view.leave(); }
        });
    }

    static void history(Screen.Builder screen, RegionDraft draft) {
        screen.button("undo", Icons.UNDO).label(text("ui.regions.undo")).blocked(draft.canUndo() ? null : text("edit.undo_empty"))
                .on((next, _) -> { draft.undo(); next.refresh(); });
        screen.button("redo", Icons.REDO).label(text("ui.regions.redo")).blocked(draft.canRedo() ? null : text("edit.redo_empty"))
                .on((next, _) -> { draft.redo(); next.refresh(); });
    }

    static void pending(Screen.Builder screen, RegionDraft work) {
        screen.info(text("ui.regions.staged"));
        if (work.operation() == RegionDraft.Operation.RESIZE) {
            screen.button("resume", Icons.RESIZE).label(text("ui.regions.resize")).opens(EditPage::new);
        } else {
            screen.button("resume", Icons.WAND).label(text("ui.regions.resume")).on((next, _) -> next.leave());
            screen.button("apply", Icons.CONFIRM).label(text("ui.regions.apply")).on((next, _) ->
                    next.act((platform, player) -> platform.editor().acceptRegion(player, true, next)));
        }
        screen.button("stop", Icons.RESET).label(text("ui.regions.stop")).on((next, _) ->
                next.act((platform, player) -> platform.editor().acceptRegion(player, false, next)));
    }

    private void reviewSelection(View view, Screen.Builder screen) {
        if (work.operation() == RegionDraft.Operation.RESIZE) {
            screen.button("resume", Icons.RESIZE).label(text("ui.regions.resize")).opens(EditPage::new);
        } else {
            RegionChange change = RegionChange.selection(view, work, screen::info);
            screen.button("resume", Icons.WAND).on((next, _) -> next.leave());
            if (change != null) {
                change.summary(view).forEach(screen::info);
                boolean adding = work.operation() == RegionDraft.Operation.ADD;
                screen.button("apply", Icons.CONFIRM).primary().label(text(adding ? "ui.regions.add" : "ui.regions.cut"))
                        .blocked(change.after().equals(change.before().shape()) ? text("edit.unchanged") : null)
                        .on((next, _) -> {
                            RegionChange actual = RegionChange.selection(next, work, next::fail);
                            if (actual == null) { return; }
                            if (!change.equals(actual)) { next.fail(text("ui.edit.updated")); return; }
                            change.saveSelection(next, work, updated -> { reset(updated); next.refresh(); });
                        });
            }
        }
        stop(screen);
    }

    private void combine(View view, Domain target) {
        Domain source = view.snapshot().byName(form().text("source").strip()).orElse(null);
        if (source == null || !source.owner().equals(view.player()) || source.id().equals(domain)) {
            view.fail(text("failure.structure_blocked")); return;
        }
        view.act((platform, player) -> {
            var height = platform.network().height(target);
            if (height == null) { view.fail(text("network.on_site")); return; }
            view.open(new ConfirmPage(text("ui.regions.combine"), List.of(text("ui.regions.combine_warning",
                    arg("source", source.name()), arg("target", target.name())), summary(source.shape())),
                    text("ui.regions.combine"), next -> next.run(() -> next.services().domains().merge(next.actor(),
                    new DomainAction.MergeDomains(domain, target.version(), source.id(), source.version(), next.limits(target), height)),
                    updated -> { reset(updated); next.back(); })));
        });
    }

    private void separate(View view, Domain current, RegionView part, String name) {
        if (name.isBlank()) { view.fail(text("ui.regions.domain_required")); return; }
        if (selected != part.id() || !current.equals(view.snapshot().domain(domain))) { view.fail(text("ui.regions.stale")); return; }
        view.act((platform, player) -> {
            var height = platform.network().height(current);
            if (height == null) { view.fail(text("network.on_site")); return; }
            view.open(new ConfirmPage(text("ui.regions.separate"), List.of(Component.text(name), current.isFlat() ? Texts.footprint(part.bounds()) : Texts.size(part.bounds()),
                    text("ui.regions.separate_warning")), text("ui.regions.separate"), next -> next.run(() ->
                    next.services().domains().separate(next.actor(), new DomainAction.SeparateDomain(domain, current.version(),
                            part.id(), name, next.limits(current), height)), created -> next.replace(new ManagePage(created.id())))));
        });
    }

    private void child(View view, Domain current, RegionView part) {
        if (view.isRemote(current) || !current.world().equals(view.here().world()) || current.shape().regions().size() == 1
                || !current.equals(DomainService.enclosing(view.snapshot(), current.world(), part.bounds()))) {
            view.fail(text("ui.regions.invalid")); return;
        }
        view.act((platform, player) -> {
            if (!platform.editor().bind(player, current, part.bounds())) { view.fail(text("ui.regions.busy")); return; }
            view.open(new CreatePage());
        });
    }
}
