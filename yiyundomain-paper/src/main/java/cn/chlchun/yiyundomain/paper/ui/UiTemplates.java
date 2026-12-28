package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

final class UiTemplates {
    private UiTemplates() { }

    record Line(String when, String text) {
        boolean visible(Map<String, Component> variables) {
            if (when.isEmpty()) { return true; }
            boolean inverse = when.startsWith("!");
            Component value = variables.get(inverse ? when.substring(1) : when);
            return inverse != (value != null && !value.equals(Component.empty()) && !value.equals(Component.text(false)));
        }
    }

    static @Nullable List<Line> lines(String file, ConfigurationNode node) throws ConfigException {
        if (node.virtual()) { return null; }
        if (node.rawScalar() instanceof String text) { return List.of(new Line("", text)); }
        if (!node.isList()) { throw new ConfigException(file, ConfigFiles.path(node), "必须是文本或行列表"); }
        List<Line> result = new ArrayList<>();
        for (var row : node.childrenList()) {
            if (row.rawScalar() instanceof String text) {
                result.add(new Line("", text));
                continue;
            }
            String condition = row.node("when").getString("");
            if (!condition.matches("!?[a-z][a-z0-9_]*") || row.node("text").virtual() == row.node("lines").virtual()) {
                throw new ConfigException(file, ConfigFiles.path(row), "请使用 when 和 text 或 lines");
            }
            if (row.node("text").rawScalar() instanceof String text) {
                result.add(new Line(condition, text));
            } else if (row.node("lines").isList()) {
                for (var line : row.node("lines").childrenList()) {
                    if (!(line.rawScalar() instanceof String text)) { throw new ConfigException(file, ConfigFiles.path(line), "必须是文本"); }
                    result.add(new Line(condition, text));
                }
            } else {
                throw new ConfigException(file, ConfigFiles.path(row), "text 应为字符串，lines 应为列表");
            }
        }
        return List.copyOf(result);
    }

    static void inherit(String file, ConfigurationNode section, ConfigurationNode components) throws ConfigException {
        if (!section.virtual() && section.raw() != null && !section.isMap()) {
            throw new ConfigException(file, ConfigFiles.path(section), "必须是组件映射");
        }
        for (var item : section.childrenMap().values()) {
            resolve(file, item, components, new HashSet<>());
        }
    }

    private static void resolve(String file, ConfigurationNode item, ConfigurationNode components, Set<String> path) throws ConfigException {
        if (!item.node("states").virtual() && !item.node("states").isMap()) {
            throw new ConfigException(file, ConfigFiles.path(item.node("states")), "必须是状态映射");
        }
        var parent = item.node("extends");
        if (!parent.virtual()) {
            String name = parent.getString("");
            if (!path.add(name) || path.size() > 16 || components.node(name).virtual()) {
                throw new ConfigException(file, ConfigFiles.path(parent), "组件不存在、循环引用或超过 16 层：" + name);
            }
            var source = components.node(name).copy();
            resolve(file, source, components, path);
            ConfigFiles.fill(item, source);
            path.remove(name);
        }
        for (var state : item.node("states").childrenMap().values()) {
            if (state.key() instanceof Boolean) {
                throw new ConfigException(file, ConfigFiles.path(state), "状态 on 和 off 必须加引号");
            }
            if (!state.node("states").virtual()) { throw new ConfigException(file, ConfigFiles.path(state), "状态不能嵌套"); }
            if (!state.node("extends").virtual()) { throw new ConfigException(file, ConfigFiles.path(state), "请在按钮上指定 extends"); }
        }
    }
}
