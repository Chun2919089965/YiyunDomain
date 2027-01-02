package cn.chlchun.yiyundomain.core.config;

import java.io.StringReader;
import java.util.HashSet;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.DumperOptions.FlowStyle;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.CollectionNode;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

public final class BlockYaml {
    private static final Pattern POSSIBLE_FLOW = Pattern.compile("\\[[^\\]]|\\{[^}]");

    private final int[] source;
    private final String newline;
    private final StringBuilder output = new StringBuilder();
    private int cursor;

    private BlockYaml(String text) {
        source = text.codePoints().toArray();
        newline = text.contains("\r\n") ? "\r\n" : "\n";
    }

    public static String expand(String text) {
        if (!POSSIBLE_FLOW.matcher(text).find()) { return text; }
        try {
            var options = new LoaderOptions();
            options.setAllowDuplicateKeys(false);
            var yaml = new Yaml(new SafeConstructor(options));
            Node root = yaml.compose(new StringReader(text));
            if (!(root instanceof MappingNode) || !supported(root)) { return text; }
            var writer = new BlockYaml(text);
            writer.visit(root, null);
            if (writer.cursor == 0) { return text; }
            String expanded = writer.output.append(writer.slice(writer.cursor, writer.source.length)).toString();
            return Objects.equals(yaml.load(text), yaml.load(expanded)) ? expanded : text;
        } catch (YAMLException invalid) {
            return text;
        }
    }

    private static boolean supported(Node node) {
        if (node.getAnchor() != null || node.isTwoStepsConstruction()) { return false; }
        if (node instanceof MappingNode map) {
            var keys = new HashSet<String>();
            for (var entry : map.getValue()) {
                if (!(entry.getKeyNode() instanceof ScalarNode key) || key.getAnchor() != null || !keys.add(key.getValue())
                        || !supported(entry.getValueNode())) { return false; }
            }
        } else if (node instanceof SequenceNode list) {
            for (Node item : list.getValue()) {
                if (!supported(item)) { return false; }
            }
        }
        return true;
    }

    private void visit(Node node, @Nullable Node key) {
        if (!(node instanceof CollectionNode<?> collection) || collection.getValue().isEmpty()) { return; }
        if (collection.getFlowStyle() == FlowStyle.FLOW) {
            replace(collection, key);
        } else if (node instanceof MappingNode map) {
            for (var entry : map.getValue()) { visit(entry.getValueNode(), entry.getKeyNode()); }
        } else if (node instanceof SequenceNode list) {
            for (Node item : list.getValue()) { visit(item, null); }
        }
    }

    private void replace(CollectionNode<?> node, @Nullable Node key) {
        var mark = node.getStartMark();
        int start = mark.getIndex();
        int end = node.getEndMark().getIndex();
        if (source[start] != '[' && source[start] != '{') { return; }
        if (mark.getLine() != node.getEndMark().getLine() && slice(start, end).contains("#")) { return; }
        int indent = mark.getColumn();
        if (key != null && key.getEndMark().getLine() == mark.getLine()) {
            int colon = start - 1;
            while (colon >= cursor && (source[colon] == ' ' || source[colon] == '\t')) { colon--; }
            if (colon < cursor || source[colon] != ':') { return; }
            indent = key.getStartMark().getColumn() + 2;
            int tail = end;
            while (tail < source.length && source[tail] != '\r' && source[tail] != '\n') { tail++; }
            output.append(slice(cursor, colon + 1)).append(slice(end, tail)).append(newline).append(" ".repeat(indent));
            end = tail;
        } else {
            output.append(slice(cursor, start));
        }
        output.append(render(node, indent));
        cursor = end;
    }

    private String render(Node node, int indent) {
        if (!(node instanceof CollectionNode<?> collection) || collection.getValue().isEmpty()) {
            return slice(node.getStartMark().getIndex(), node.getEndMark().getIndex());
        }
        var lines = new StringJoiner(newline + " ".repeat(indent));
        if (node instanceof MappingNode map) {
            for (var entry : map.getValue()) {
                Node value = entry.getValueNode();
                String gap = value instanceof CollectionNode<?> child && !child.getValue().isEmpty()
                        ? newline + " ".repeat(indent + 2) : " ";
                lines.add(render(entry.getKeyNode(), indent) + ":" + gap + render(value, indent + 2));
            }
        } else if (node instanceof SequenceNode list) {
            for (Node item : list.getValue()) { lines.add("- " + render(item, indent + 2)); }
        }
        return lines.toString();
    }

    private String slice(int start, int end) {
        return new String(source, start, end - start);
    }
}
