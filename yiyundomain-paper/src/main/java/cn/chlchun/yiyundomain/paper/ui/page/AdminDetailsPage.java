package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import java.util.List;
import net.kyori.adventure.text.Component;

final class AdminDetailsPage extends Page.Prompt {
    private final Component title;
    private final List<Component> lines;

    AdminDetailsPage(Component title, List<Component> lines) {
        this.title = title;
        this.lines = List.copyOf(lines);
    }

    @Override public String id() { return "admin_details"; }

    @Override public Screen render(View view) {
        var screen = Screen.of(this, text("ui.admin_details.title"), Icons.SEARCH);
        var denied = AdminReportPage.denied(view, false);
        if (denied != null) { return screen.info(denied).build(); }
        screen.info(supplied(title)).list(text("ui.admin_details.empty"));
        for (int index = 0; index < lines.size(); index++) {
            var line = supplied(lines.get(index));
            screen.entry("detail_" + index, Icons.HELP, line).line(line);
        }
        return screen.build();
    }
}
