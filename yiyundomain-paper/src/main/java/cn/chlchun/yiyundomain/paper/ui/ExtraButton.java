package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.spongepowered.configurate.ConfigurationNode;

record ExtraButton(String id, String action) {
    private static final Set<String> ACTIONS = Set.of("none", "refresh", "open:main", "open:domains", "open:preferences",
            "open:nearby", "open:inbox", "open:roles");

    static List<ExtraButton> load(String file, ConfigurationNode node) throws ConfigException {
        if (node.virtual()) { return List.of(); }
        if (!node.isMap() || node.childrenMap().size() > 36) { throw new ConfigException(file, "extras", "请填写至多 36 个自定义按钮"); }
        List<ExtraButton> extras = new ArrayList<>();
        for (var entry : node.childrenMap().entrySet()) {
            String id = entry.getKey().toString();
            String action = entry.getValue().getString("");
            if (!id.matches("extra_[a-z0-9_]{1,48}") || !ACTIONS.contains(action)) {
                throw new ConfigException(file, "extras." + id, "名称应以 extra_ 开头，动作可选：" + ACTIONS);
            }
            extras.add(new ExtraButton(id, action));
        }
        return List.copyOf(extras);
    }

    static Screen append(Screen screen, List<ExtraButton> extras) {
        if (extras.isEmpty()) { return screen; }
        var elements = new ArrayList<>(screen.elements());
        for (var extra : extras) {
            if (elements.stream().anyMatch(item -> item.id().equals(extra.id()))) { continue; }
            Element.Action action = switch (extra.action()) {
                case "none" -> null;
                case "refresh" -> (view, _) -> view.refresh();
                default -> (view, _) -> view.open(Pages.of(extra.action().substring(5)));
            };
            elements.add(new Element.Button(extra.id(), Icon.of("minecraft:paper"), "", Component.empty(), List.of(), List.of(),
                    List.of(), null, null, Element.Tone.NORMAL, 1, action, Map.of()));
        }
        return new Screen(screen.id(), screen.title(), screen.icon(), screen.info(), elements, screen.entries(), screen.empty(), screen.arguments());
    }
}
