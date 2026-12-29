package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.core.edit.RegionDraft;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.math.BigDecimal;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

record RegionChange(Domain before, DomainShape after, WorldBounds height, BigDecimal price) {
    static @Nullable RegionChange selection(View view, RegionDraft work, Consumer<Component> failure) {
        Domain current = view.snapshot().domain(work.domain());
        if (current == null || current.version() != work.version() || !current.shape().equals(work.shape())
                || view.regions() != work || work.operation() == null) {
            failure.accept(text("ui.regions.stale"));
            return null;
        }
        var draft = view.draft();
        if (draft == null || !work.world().equals(draft.session().world()) || !work.world().equals(view.here().world()) || view.isRemote(current)) {
            failure.accept(text("ui.regions.selection"));
            return null;
        }
        try {
            var box = draft.session().draft();
            if (!view.services().domains().rules().safe(box, 0)) { throw new IllegalArgumentException(); }
            return assess(view, current, work.preview(box), view.height(), failure);
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            failure.accept(text("ui.regions.invalid"));
            return null;
        }
    }

    private static @Nullable RegionChange assess(View view, Domain current, DomainShape shape, WorldBounds height, Consumer<Component> failure) {
        var snapshot = view.snapshot();
        if (!current.equals(snapshot.domain(current.id()))) { failure.accept(text("ui.regions.stale")); return null; }
        var service = view.services().domains();
        if (!service.rules().safe(shape, 0)) { failure.accept(text("ui.regions.invalid")); return null; }
        var check = service.assessResize(snapshot, view.resizeActor(current), current, shape, view.limits(current), height);
        if (!check.failures().isEmpty()) { failure.accept(view.failures(check.failures())); return null; }
        return new RegionChange(current, check.shape(), height, check.price());
    }

    List<Component> summary(View view) {
        return List.of(text("ui.regions.change", arg("label", text("ui.edit.before")), arg("summary", RegionsPage.summary(before.shape()))),
                text("ui.regions.change", arg("label", text("ui.edit.now")), arg("summary", RegionsPage.summary(after))),
                text("ui.regions.cost", arg("price", view.money(price))));
    }

    static void reviewSelection(View view, Domain current, DomainShape shape, Component label, Consumer<View> saved) {
        var draft = view.draft();
        if (draft == null || draft.staged() || draft.session().domain() != null || view.isRemote(current)
                || !draft.session().world().equals(current.world())) { view.fail(text("ui.regions.selection")); return; }
        var box = draft.session().draft();
        review(view, current, shape, label, true, next -> {
            next.act((platform, player) -> platform.editor().consumeSelection(player, draft.session(), box));
            saved.accept(next);
        });
    }

    static void review(View view, Domain current, DomainShape shape, Component label, boolean confirm, Consumer<View> saved) {
        view.act((platform, player) -> {
            var height = platform.network().height(current);
            if (height == null) { view.fail(text("network.on_site")); return; }
            RegionChange change = assess(view, current, shape, height, view::fail);
            if (change == null) { return; }
            if (current.shape().equals(change.after)) { view.fail(text("edit.unchanged")); return; }
            if (!confirm && change.price.signum() == 0) {
                change.submit(view, _ -> saved.accept(view));
                return;
            }
            view.open(new ConfirmPage(label, change.summary(view), label, next -> change.submit(next, _ -> {
                next.back();
                saved.accept(next);
            })));
        });
    }

    void saveSelection(View view, RegionDraft work, Consumer<Domain> saved) {
        if (after.equals(before.shape())) { view.fail(text("edit.unchanged")); return; }
        var draft = view.draft();
        if (draft == null || view.regions() != work) { view.fail(text("ui.regions.stale")); return; }
        var session = draft.session();
        var box = session.draft();
        submit(view, updated -> {
            var active = view.draft();
            if (view.regions() != work || active == null || active.session() != session || !session.draft().equals(box)) { return; }
            view.act((platform, player) -> platform.editor().endRegions(player, work));
            saved.accept(updated);
        });
    }

    private void submit(View view, Consumer<Domain> saved) {
        if (!before.equals(view.snapshot().domain(before.id()))) { view.fail(text("ui.regions.stale")); return; }
        view.run(() -> view.services().domains().reshape(view.resizeActor(before), before.id(), after, before.version(),
                view.limits(before), height, price), saved);
    }
}
