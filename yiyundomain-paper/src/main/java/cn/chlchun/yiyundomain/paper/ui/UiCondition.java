package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

record UiCondition(List<String> variables, List<String> permissions) {
    static final UiCondition ALWAYS = new UiCondition(List.of(), List.of());

    static UiCondition load(String file, ConfigurationNode node) throws ConfigException {
        List<String> variables = new ArrayList<>();
        List<String> permissions = new ArrayList<>();
        var conditions = node.node("conditions");
        if (!conditions.virtual() && !conditions.isList()) { throw new ConfigException(file, ConfigFiles.path(conditions), "条件必须为列表"); }
        var when = node.node("visible-when");
        if (!when.virtual()) { variables.add(variable(file, when)); }
        for (var clause : conditions.childrenList()) {
            if (clause.childrenMap().size() == 1 && !clause.node("permission").virtual()) {
                String permission = clause.node("permission").getString("");
                if (!permission.matches("[a-zA-Z0-9_.-]{1,128}")) { throw new ConfigException(file, ConfigFiles.path(clause), "无效权限节点"); }
                permissions.add(permission);
            } else { variables.add(variable(file, clause)); }
        }
        return new UiCondition(List.copyOf(variables), List.copyOf(permissions));
    }

    private static String variable(String file, ConfigurationNode node) throws ConfigException {
        String value = node.getString("");
        if (!value.matches("!?[a-z][a-z0-9_]*")) { throw new ConfigException(file, ConfigFiles.path(node), "无效显示条件"); }
        return value;
    }

    boolean visible(Map<String, Component> context, @Nullable Element element, Predicate<String> allowed) {
        for (String permission : permissions) { if (!allowed.test(permission)) { return false; } }
        for (String condition : variables) {
            if (!matches(condition, context, element)) { return false; }
        }
        return true;
    }

    static boolean matches(String condition, Map<String, Component> context, @Nullable Element element) {
        boolean inverse = condition.startsWith("!");
        String name = inverse ? condition.substring(1) : condition;
        if (element != null && name.equals("blocked")) { return inverse != (element instanceof Element.Button button && button.blocked() != null); }
        if (element != null && name.equals("is_" + element.state())) { return !inverse; }
        Component value = element == null ? context.get(name) : element.arguments().getOrDefault(name, context.get(name));
        return inverse != (value != null && !value.equals(Component.empty()) && !value.equals(Component.text(false)));
    }
}
