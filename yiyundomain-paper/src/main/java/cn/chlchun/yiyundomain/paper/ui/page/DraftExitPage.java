package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

final class DraftExitPage extends Page.Prompt {
    private final Component detail;
    private final Component saveLabel;
    private final @Nullable Consumer<View> save;
    private final Component warning;
    private final Consumer<View> discard;

    DraftExitPage(Component detail, Component saveLabel, @Nullable Consumer<View> save, Component warning, Consumer<View> discard) {
        this.detail = detail;
        this.saveLabel = saveLabel;
        this.save = save;
        this.warning = warning;
        this.discard = discard;
    }

    @Override public String id() { return "draft_exit"; }

    @Override
    public Screen render(View view) {
        var screen = Screen.of(this, text("ui.draft_exit.title"), Icons.EDIT).info(supplied(detail));
        screen.button("save", Icons.SAVE).label(supplied(saveLabel)).primary().blocked(save == null ? text("ui.draft_exit.unavailable") : null)
                .on((next, _) -> { if (save != null) { save.accept(next); } });
        screen.button("keep", Icons.LEAVE).desc().on((next, _) -> next.keepDraft());
        screen.button("discard", Icons.DELETE).danger().on((next, _) -> confirmDiscard(next, supplied(warning), discard));
        screen.button("continue", Icons.EDIT).on((next, _) -> next.back());
        return screen.build();
    }

    static void confirmDiscard(View view, Component warning, Consumer<View> discard) {
        view.open(new ConfirmPage(text("ui.draft_exit.discard"), List.of(warning), text("ui.draft_exit.discard"), discard));
    }
}
