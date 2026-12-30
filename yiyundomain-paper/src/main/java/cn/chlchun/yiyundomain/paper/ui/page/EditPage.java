/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.edit.EditSession;
import cn.chlchun.yiyundomain.core.edit.FaceLimits;
import cn.chlchun.yiyundomain.core.edit.FaceStop;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.paper.editor.Editor;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 调整范围：六个面、快捷操作、差价，确认后一次提交。选区草稿和已有领地用同一页。
public final class EditPage extends Page implements Page.Editing {
    private final boolean fromCreate;
    private EditSession session;
    private EditSession.Checkpoint checkpoint;
    private @Nullable RegionDraft work;
    private @Nullable Domain domain;
    private Cuboid rendered;
    private BigDecimal expected;

    public EditPage() { this(false); }

    EditPage(boolean fromCreate) { this.fromCreate = fromCreate; }

    @Override
    public boolean resume(View view) {
        var draft = view.draft();
        return draft != null && draft.session() == session && view.regions() == work;
    }

    private boolean current(View view) {
        if (resume(view) && session.draft().equals(rendered)) { return true; }
        view.fail(text("ui.regions.stale"));
        return false;
    }

    @Override
    public String id() {
        return "edit";
    }

    @Override
    public Screen render(View view) {
        View.Draft draft = view.draft();
        if (draft == null || session != null && (draft.session() != session || view.regions() != work)) {
            return Screen.of(this, text("ui.edit.title"), Icons.RESIZE).info(text("ui.edit.none")).build();
        }
        if (session == null) {
            session = draft.session();
            checkpoint = session.checkpoint();
            work = view.regions();
        }
        Cuboid box = rendered = session.draft();
        domain = session.domain() == null ? null : view.snapshot().domain(session.domain());
        if (session.domain() != null && domain == null) {
            return Screen.of(this, text("ui.edit.title"), Icons.RESIZE).info(text("ui.gone.text")).build();
        }
        var region = work == null ? null : work.resizing();
        Component title = region != null ? text("ui.edit.region", arg("id", region.id()))
                : domain == null ? text("ui.edit.selection") : text("ui.edit.title_of", arg("domain", Texts.domain(domain)));
        Screen.Builder screen = Screen.of(this, title, Icons.RESIZE);
        expected = info(view, draft, domain, screen);
        boolean flat = draft.limits() != null && draft.limits().flat();
        screen.argument("length", Component.text(box.sizeX())).argument("height", Component.text(box.sizeY()))
                .argument("width", Component.text(box.sizeZ())).argument("area", Component.text(box.area()))
                .argument("volume", Component.text(box.volume())).argument("is_flat", Component.text(flat))
                .argument("is_region", Component.text(region != null)).argument("size", flat ? Texts.footprint(box) : Texts.size(box))
                .argument("has_cost", Component.text(expected.signum() > 0)).argument("has_refund", Component.text(expected.signum() < 0))
                .argument("price", expected.signum() == 0 ? text("ui.free") : view.money(expected.abs()));
        if (domain != null) { screen.argument("domain", Texts.domain(domain)); }
        if (region != null) { screen.argument("region_id", Component.text(region.id())); }
        for (Face face : Face.values()) {
            if (flat && face.axis() == Axis.Y) { continue; }
            String name = face.name().toLowerCase(Locale.ROOT);
            int here = box.coordinate(face);
            Screen.Builder.Item item = screen.button("push_" + name, Icons.FACE).label(text("face." + name))
                    .argument("coordinate", here).argument("face", text("face." + name))
                    .line("ui.edit.coordinate", Component.text(here));
            if (draft.limits() != null) {
                FaceLimits.Reach reach = draft.limits().reach(box, face, here + face.direction() * 512);
                int room = Math.abs(reach.coordinate() - here);
                item.line(reach.stop() == null ? text("ui.edit.room_plenty") : text("ui.edit.room", arg("count", room),
                        arg("reason", Texts.stop(view.snapshot(), reach.stop()))));
            }
            item.hint(text("ui.edit.push_hint")).on((v, click) -> change(v, (edit, limits) -> edit.push(face, click.step(), limits)));
            // 对话框里直接填坐标；每次都显示草稿的当前值。
            form().set(name, Integer.toString(here));
            screen.number(name, Icons.FACE, here, -30_000_000, 30_000_000, 1).label(text("face." + name));
        }
        screen.button("max", Icons.MAXIMIZE).desc().on((v, _) -> change(v, (edit, limits) -> {
            edit.fit(limits);
            return null;
        }));
        if (!flat) {
            screen.button("height", Icons.HEIGHT).desc().on((v, _) -> change(v, Editor::fullHeight));
        }
        screen.button("undo", Icons.UNDO).blocked(session.canUndo() ? null : text("edit.undo_empty")).on((next, _) -> modify(next, (edit, _) -> {
            edit.undo();
            return null;
        }));
        screen.button("redo", Icons.REDO).blocked(session.canRedo() ? null : text("edit.redo_empty")).on((next, _) -> modify(next, (edit, _) -> {
            edit.redo();
            return null;
        }));
        screen.button("world", Icons.WAND).desc().on((next, _) -> applyInputs(next, _ -> next.leave()));
        screen.button("cancel", Icons.DELETE).desc().danger().on((next, _) -> cancel(next));
        boolean saving = domain != null || editingRegion();
        screen.button("confirm", Icons.CONFIRM).primary().label(text(saving ? "ui.edit.save" : "ui.edit.confirm"))
                .about(text(saving ? "ui.edit.confirm.desc" : work != null ? "ui.edit.staged"
                        : draft.staged() ? "ui.edit.requested" : "ui.edit.next"))
                .on((next, _) -> applyInputs(next, moved -> {
                    if (moved && domain != null && next.balance() != null && !next.resizeActor(domain).skips("economy")
                            && (expected.signum() != 0 || next.services().domains().resizePrice(next.snapshot(), next.resizeActor(domain), domain, rendered).signum() != 0)) {
                        next.notice(text("ui.edit.updated"));
                    } else { confirm(next); }
                }));
        return screen.build();
    }

    private boolean editingRegion() { return work != null && work.domain() != null; }

    private BigDecimal info(View view, View.Draft draft, @Nullable Domain domain, Screen.Builder screen) {
        Cuboid box = draft.session().draft();
        var region = view.regions() == null ? null : view.regions().resizing();
        Cuboid original = region == null ? draft.session().original() : region.bounds();
        ClaimMode mode = draft.limits() != null && draft.limits().flat() ? ClaimMode.FLAT : ClaimMode.CUBOID;
        if (original != null && !original.equals(box)) {
            screen.info("ui.edit.before", mode == ClaimMode.FLAT ? Texts.footprint(original) : Texts.size(original));
        }
        screen.info("ui.edit.now", Texts.extent(box, mode));
        if (editingRegion()) {
            RegionChange change = RegionChange.selection(view, work, screen::info);
            if (change == null) { return BigDecimal.ZERO; }
            screen.info(RegionsPage.summary(change.after()));
            BigDecimal price = change.price();
            if (view.balance() != null) {
                screen.info(price.signum() < 0 ? "ui.edit.refund" : "ui.edit.difference",
                        price.signum() == 0 ? text("ui.free") : view.money(price.abs()));
                screen.info("ui.main.balance", view.money(view.balance()));
            }
            return price;
        }
        if (view.regions() != null || draft.staged()) {
            screen.info(text(view.regions() != null ? "ui.edit.staged" : "ui.edit.requested"));
            return BigDecimal.ZERO;
        }
        if (original != null) {
            long change = mode.measure(box) - mode.measure(original);
            screen.info(mode == ClaimMode.CUBOID ? "ui.edit.volume" : "ui.edit.area",
                    text(change < 0 ? "format.decrease" : "format.increase", arg("value", Math.abs(change))));
        }
        BigDecimal balance = view.balance();
        var service = view.services().domains();
        var actor = domain == null ? view.actor() : view.resizeActor(domain);
        var quote = domain != null ? service.resizeQuote(view.snapshot(), actor, domain, box)
                : service.createQuote(view.snapshot(), view.player(), draft.session().world(), box);
        BigDecimal price = actor.skips("economy") ? BigDecimal.ZERO : quote.total();
        if (balance != null) {
            CreatePage.discount(view, screen, quote);
            screen.info(domain == null ? "ui.create.price" : price.signum() < 0 ? "ui.edit.refund" : "ui.edit.difference",
                    price.signum() == 0 ? text("ui.free") : view.money(price.abs()));
            screen.info("ui.main.balance", view.money(balance));
        }
        if (!draft.problems().isEmpty()) {
            List<Failure> problems = draft.problems().stream()
                    .filter(failure -> !(failure instanceof Failure.NameInvalid) && !(failure instanceof Failure.NameTaken)).toList();
            if (!problems.isEmpty()) {
                screen.info(text("ui.create.problem", arg("reason", view.failures(problems))));
            }
        }
        return price;
    }

    /// 按输入框里的坐标移动各个面；没有改过的不动。先外扩再内收，整体平移时不会被最小尺寸挡住。
    private @Nullable FaceStop typed(EditSession edit, FaceLimits limits) {
        FaceStop stop = null;
        for (boolean outward : new boolean[] {true, false}) {
            for (Face face : Face.values()) {
                if (limits.flat() && face.axis() == Axis.Y) { continue; }
                int target = (int) form().number(face.name().toLowerCase(Locale.ROOT));
                if ((target - edit.draft().coordinate(face)) * (long) face.direction() > 0 == outward) {
                    FaceStop reached = edit.moveTo(face, target, limits);
                    stop = reached == null ? stop : reached;
                }
            }
        }
        return stop;
    }

    /// 先应用填写的坐标，再提交。坐标刚改过而且要花钱或退款时，先让玩家看到新的价格。
    private void applyInputs(View view, Consumer<Boolean> success) {
        if (!current(view)) { return; }
        if (!hasTypedCoordinates()) {
            success.accept(false);
            return;
        }
        view.act((platform, player) -> {
            FaceStop[] stop = {null};
            boolean done = platform.editor().modify(player, (edit, limits) -> stop[0] = typed(edit, limits));
            if (!done) {
                view.refresh();
            } else if (stop[0] != null) {
                view.fail(Texts.stop(view.snapshot(), stop[0]));
            } else {
                boolean moved = !rendered.equals(session.draft());
                rendered = session.draft();
                success.accept(moved);
            }
        });
    }

    private void confirm(View view) {
        if (!current(view)) { return; }
        if (editingRegion()) {
            RegionChange change = RegionChange.selection(view, work, view::fail);
            if (change == null) { return; }
            if (change.price().compareTo(expected) != 0) { view.notice(text("ui.edit.updated")); return; }
            change.saveSelection(view, work, updated -> {
                view.backFrom(this);
                view.notice(text("ui.edit.done", arg("domain", Texts.domain(updated)), arg("size", Texts.size(updated.shape()))));
            });
            return;
        }
        view.act((platform, player) -> {
            if (work != null) {
                if (platform.editor().finishRegion(player, work, true, view::fail)) { view.backFrom(this); }
            } else if (domain == null && platform.editor().requestedSelection(player)) {
                view.close();
                platform.editor().commit(player);
            } else if (domain == null) {
                if (fromCreate) { view.backFrom(this); }
                else { view.replace(new CreatePage()); }
            } else {
                platform.editor().commit(player, expected, (changed, refund) -> {
                    view.backFrom(this);
                    view.notice(text("ui.edit.done", arg("domain", Texts.domain(changed)), arg("size", Texts.size(changed.shape()))).append(refund));
                }, view::fail);
            }
        });
    }

    private void cancel(View view) {
        if (!current(view)) { return; }
        view.act((platform, player) -> {
            if (work != null) {
                if (!platform.editor().finishRegion(player, work, false, view::fail)) { return; }
            } else if (session.domain() != null || platform.editor().requestedSelection(player)) {
                platform.editor().cancel(player);
            } else {
                checkpoint.restore();
            }
            view.backFrom(this);
        });
    }

    private boolean hasTypedCoordinates() {
        return Arrays.stream(Face.values()).anyMatch(face -> {
            String field = face.name().toLowerCase(Locale.ROOT);
            return !form().text(field).isEmpty() && form().number(field) != rendered.coordinate(face);
        });
    }

    @Override
    public boolean interceptBack(View view, boolean closing) {
        if (!resume(view) || session.domain() != null && domain == null) { return false; }
        if (!current(view)) { return true; }
        if (editingRegion()) {
            view.act((platform, player) -> platform.editor().endRegions(player, work));
            return false;
        }
        if (view.dialog() && hasTypedCoordinates()) {
            applyInputs(view, _ -> {
                if (domain != null) {
                    var actor = view.resizeActor(domain);
                    expected = actor.skips("economy") ? BigDecimal.ZERO
                            : view.services().domains().resizePrice(view.snapshot(), actor, domain, rendered);
                }
                ask(view);
            });
            return true;
        }
        boolean changed = work != null ? !work.isUnchangedResize(rendered) : domain != null ? session.isChanged() : checkpoint.changed();
        if (changed) {
            ask(view);
            return true;
        }
        if (work != null) {
            view.act((platform, player) -> {
                if (platform.editor().finishRegion(player, work, false, view::fail)) {
                    if (closing) { view.close(); } else { view.back(); }
                }
            });
            return true;
        }
        return false;
    }

    private void ask(View view) {
        Component detail = work != null ? text("ui.edit.staged") : domain != null
                ? text("ui.regions.cost", arg("price", view.money(expected)))
                : text(view.draft().staged() ? "ui.edit.requested" : "ui.edit.next");
        view.open(new DraftExitPage(detail, text(domain != null ? "ui.draft_exit.save" : "ui.edit.confirm"), next -> {
            if (!current(next)) { return; }
            if (domain == null && work == null && !fromCreate) { next.back(); }
            confirm(next);
        }, text("ui.edit.cancel.desc"), this::cancel));
    }

    /// 一个操作。对话框里填了坐标还没有确认时，先应用坐标再操作。停住时说明原因，草稿停在能到的最远位置。
    private void change(View view, Editor.Operation operation) {
        modify(view, (edit, limits) -> {
            FaceStop stop = typed(edit, limits);
            FaceStop next = operation.apply(edit, limits);
            return next == null ? stop : next;
        });
    }

    /// 停住时说明原因，草稿停在能到的最远位置。
    private void modify(View view, Editor.Operation operation) {
        if (!current(view)) { return; }
        view.act((platform, player) -> {
            FaceStop[] stop = {null};
            boolean done = platform.editor().modify(player, (edit, limits) -> stop[0] = operation.apply(edit, limits));
            View.Draft draft = view.draft();
            if (draft != null) {
                // 停住时页面不重画，输入框仍要跟上，否则下一次操作会把面拉回去。
                for (Face face : Face.values()) {
                    form().set(face.name().toLowerCase(Locale.ROOT), Integer.toString(draft.session().draft().coordinate(face)));
                }
            }
            if (done && stop[0] != null) {
                view.fail(Texts.stop(view.snapshot(), stop[0]));
            } else {
                view.refresh();
            }
        });
    }
}
