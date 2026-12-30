package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.spongepowered.configurate.ConfigurationNode;

final class MenuActions {
    private MenuActions() { }

    static Map<String, List<String>> parse(String file, ConfigurationNode node, boolean dialog) throws ConfigException {
        Map<String, List<String>> result = new HashMap<>();
        if (!node.virtual() && !node.isMap()) { throw new ConfigException(file, ConfigFiles.path(node), "actions 必须是点击映射"); }
        for (var pair : node.childrenMap().entrySet()) {
            String click = pair.getKey().toString();
            var value = pair.getValue();
            if (dialog ? !click.equals("click") : !Set.of("any", "left", "right", "shift-left", "shift-right").contains(click)) {
                throw new ConfigException(file, ConfigFiles.path(value), "未知点击类型");
            }
            var steps = value.isList() ? value.childrenList().stream().map(step -> step.getString("")).toList() : List.of(value.getString(""));
            if (steps.isEmpty() || steps.size() > 8) { throw new ConfigException(file, ConfigFiles.path(value), "单次点击需要 1～8 个动作"); }
            for (int index = 0; index < steps.size(); index++) {
                String step = steps.get(index);
                boolean effect = step.matches("message:.+") || step.startsWith("sound:") && net.kyori.adventure.key.Key.parseable(step.substring(6));
                boolean jump = !dialog && Set.of("home", "first", "last").contains(step);
                if (step.length() > 512 || !effect && (index != steps.size() - 1 || !jump && !step.matches(
                        "back|close|refresh|previous|next|open:[a-z0-9_.-]+|action:[a-z0-9_.-]+|player:[^/\\s].*"))) {
                    throw new ConfigException(file, ConfigFiles.path(value), "无效动作或终止动作不在最后: " + step);
                }
            }
            result.put(click, steps);
        }
        return Map.copyOf(result);
    }

    static void validate(String file, String path, List<String> steps, Set<String> pages, Set<String> buttons, boolean self) throws ConfigException {
        for (String step : steps) {
            if (step.startsWith("open:")) {
                String target = step.substring(5);
                if (!pages.contains(target) || Pages.find(target) != null && !Pages.menuTarget(target)) {
                    throw new ConfigException(file, path, "未知页面或需要业务上下文: " + target);
                }
            }
            if (step.startsWith("action:")) {
                String target = step.substring(7);
                if (target.equals("self") ? !self : !buttons.contains(target)) {
                    throw new ConfigException(file, path, "必须引用本页未隐藏的业务按钮: " + target);
                }
            }
        }
    }
}
