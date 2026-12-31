package cn.chlchun.yiyundomain.paper.config;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Collectors;
import org.spongepowered.configurate.ConfigurationNode;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

public final class UpdateConfig {
    private static final String MAIN = ConfigFiles.MAIN;

    private UpdateConfig() { }

    static void validateSection(String file, ConfigurationNode node, String prefix) throws ConfigException {
        if (!node.isMap()) { throw new ConfigException(file, "updates", "更新设置应为配置节"); }
        for (String option : List.of("enabled", "notify-admins")) {
            var value = node.node(option);
            if (!value.virtual() && !(value.rawScalar() instanceof Boolean)) {
                throw new ConfigException(file, prefix + option, "必须填写 true 或 false");
            }
        }
        var ignore = node.node("ignore");
        if (!ignore.virtual() && (!ignore.isList() || ignore.childrenList().stream().anyMatch(item -> !(item.rawScalar() instanceof String)))) {
            throw new ConfigException(file, prefix + "ignore", "请填写版本列表，不忽略任何版本时写 []");
        }
    }

    public static void saveIgnore(ConfigFiles files, UpdatePolicy expected, UpdatePolicy updated) throws ConfigException, IOException {
        updated.validate(MAIN, "updates.");
        String original = Files.readString(files.checkedPath(MAIN));
        var node = checked(MAIN, original);
        boolean missing = node.node("updates", "ignore").virtual();
        var defaults = files.loadBundled(MAIN);
        ConfigFiles.fill(node, defaults);
        if (!expected.equals(ConfigFiles.map(MAIN, node.node("updates"), UpdatePolicy.class))) {
            throw new ConfigException(MAIN, "updates", "磁盘设置已变化，请先执行 /yd admin reload");
        }
        String source = original;
        if (missing) {
            var merge = ConfigText.addMissing(original, "updates:\n  ignore: []\n");
            if (merge != null) { source = merge.text(); }
        }
        String text = replaceIgnore(source, list(updated));
        var result = checked(MAIN, text);
        ConfigFiles.fill(result, defaults);
        node.node("updates", "ignore").raw(updated.ignore());
        if (!node.raw().equals(result.raw())) { throw new ConfigException(MAIN, "updates.ignore", "无法安全修改列表，请手动编辑"); }
        var plan = new ConfigUpgrade(files.directory());
        plan.replace(MAIN, original, text, "updates.ignore");
        plan.apply();
    }

    private static ConfigurationNode checked(String file, String text) throws ConfigException {
        var lines = ConfigText.parse(file, text);
        if (!lines.duplicates().isEmpty()) { throw new ConfigException(file, lines.duplicates().getFirst(), "重复的配置项"); }
        var node = ConfigFiles.parse(file, text);
        if (!node.isMap()) { throw new ConfigException(file, "", "文件应为配置映射"); }
        ConfigUpgrade.validate(file, node);
        return node;
    }

    private static String list(UpdatePolicy policy) {
        return policy.ignore().stream().map(tag -> "\"" + tag + "\"").collect(Collectors.joining(", ", "[", "]"));
    }

    private static String replaceIgnore(String source, String replacement) throws ConfigException {
        Node root = new Yaml(new LoaderOptions()).compose(new StringReader(source));
        if (root instanceof MappingNode mapping) {
            for (var pair : mapping.getValue()) {
                if (!(pair.getKeyNode() instanceof ScalarNode key) || !key.getValue().equals("updates")
                        || !(pair.getValueNode() instanceof MappingNode section)) { continue; }
                for (var entry : section.getValue()) {
                    if (!(entry.getKeyNode() instanceof ScalarNode name) || !name.getValue().equals("ignore")) { continue; }
                    Node value = entry.getValueNode();
                    int end = value.getEndMark().getIndex();
                    if (value instanceof SequenceNode sequence && sequence.getFlowStyle() == DumperOptions.FlowStyle.BLOCK) {
                        end = sequence.getValue().getLast().getEndMark().getIndex();
                    }
                    return new StringBuilder(source).replace(source.offsetByCodePoints(0, value.getStartMark().getIndex()),
                            source.offsetByCodePoints(0, end), replacement).toString();
                }
            }
        }
        throw new ConfigException(MAIN, "updates", "请先补齐更新设置，再执行命令");
    }
}
