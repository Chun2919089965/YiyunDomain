package cn.chlchun.yiyundomain.paper.config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

public final class ConfigSnapshot {
    private record Value(String file, String path, int line, String value) {
        String location() { return file + (line > 0 ? ":" + line : "（内置默认）") + " → " + path; }
        boolean restart() {
            return file.equals(ConfigFiles.ADVANCED) && (path.startsWith("logging.") || path.startsWith("downloads."))
                    || file.equals(ConfigFiles.PROTECTION) && path.startsWith("protection.modules.");
        }
        boolean risk() {
            return path.startsWith("grants.") || file.equals(ConfigFiles.ADDONS) || file.equals(ConfigFiles.ECONOMY) || file.equals("rules/access.yml")
                    || file.equals("rules/roles.yml") || file.equals(ConfigFiles.INTERACTIONS) || file.equals(ConfigFiles.PROTECTION)
                    || file.startsWith("rules/flags/") && (path.endsWith(".enabled") || path.endsWith(".force") || path.endsWith(".default"))
                    || file.startsWith("rules/worlds/") || file.startsWith("rules/limitations/") || path.startsWith("privacy.") || path.startsWith("inactive.");
        }
        boolean weakensProtection() {
            return file.equals(ConfigFiles.PROTECTION) && (path.equals("protection.observe-only") && value.equals("true")
                    || path.startsWith("protection.modules.") && value.equals("false"))
                    || file.equals(ConfigFiles.INTERACTIONS) && value.equals("none")
                    || file.startsWith("rules/flags/") && path.endsWith(".enabled") && value.equals("false")
                    || file.equals("rules/access.yml") && path.equals("bypass.default-enabled") && value.equals("true");
        }
        String label() {
            if (restart()) { return "【重启】"; }
            if (file.equals(ConfigFiles.ECONOMY)) { return "【收费】"; }
            if (path.startsWith("grants.") || file.equals("rules/roles.yml") || file.equals("rules/access.yml") || file.equals(ConfigFiles.ADDONS)) { return "【授权】"; }
            if (file.startsWith("rules/limitations/") || path.startsWith("caps.")) { return "【额度】"; }
            return risk() ? "【核对】" : "【重载】";
        }
        String printable() {
            if (path.matches("(?i).*(secret|password|token|credential|repositories|fingerprint).*")) { return "[已隐藏]"; }
            String safe = value.replaceAll("[\\p{Cntrl}]", " ");
            return safe.length() > 100 ? safe.substring(0, 100) + "…" : safe;
        }
    }

    private final Map<String, Value> values;
    private final Map<String, String> texts;

    private ConfigSnapshot(Map<String, Value> values, Map<String, String> texts) {
        this.values = Map.copyOf(values);
        this.texts = Map.copyOf(texts);
    }

    static final class Capture {
        private final Map<String, Value> values = new HashMap<>();
        private final Map<String, String> texts = new HashMap<>();
        private final java.util.Set<String> loaded = new java.util.HashSet<>();
        void read(String file, String text, ConfigurationNode root, ConfigText source) {
            if (file.equals(ConfigFiles.STORAGE)) { return; }
            if (file.startsWith("ui/") || file.startsWith("lang/")) { texts.put(file, text); return; }
            if (!loaded.add(file)) { values.values().removeIf(value -> value.file.equals(file)); }
            visit(file, root, source);
        }
        private void visit(String file, ConfigurationNode node, ConfigText source) {
            if (node.isMap()) {
                node.childrenMap().values().forEach(child -> visit(file, child, source));
            } else {
                String path = ConfigFiles.path(node);
                values.put(file + ":" + path, new Value(file, path, source.exactLine(path), String.valueOf(node.raw())));
            }
        }
        ConfigSnapshot freeze() { return new ConfigSnapshot(values, texts); }
    }

    public ConfigSnapshot refresh(ConfigSnapshot other, String prefix) {
        var refreshed = new HashMap<>(texts);
        refreshed.keySet().removeIf(name -> name.startsWith(prefix));
        refreshed.putAll(other.texts);
        var next = new HashMap<>(values);
        if (prefix.equals("lang/")) {
            String section = ConfigFiles.MAIN + ":presentation.";
            next.keySet().removeIf(key -> key.startsWith(section));
            other.values.forEach((key, value) -> { if (key.startsWith(section)) { next.put(key, value); } });
        }
        return new ConfigSnapshot(next, refreshed);
    }

    public List<String> explain(String path, @Nullable Tier tier, String world) {
        var report = new ArrayList<String>();
        String source = "";
        if (tier != null) {
            String prefix = tier.worlds().containsKey(world) ? world + ":" : ":";
            String key = tier.sources().containsKey(prefix + path) ? prefix + path : ":" + path;
            source = tier.sources().getOrDefault(key, "");
            report.add("档案：" + String.join(" → ", tier.ancestry()) + (world.isBlank() ? "" : " · " + world));
            path = tier.sourcePaths().getOrDefault(key, path);
            if (path.startsWith("caps.")) { report.add("已按世界硬上限收紧，档案无法放宽此值。"); }
        }
        for (var entry : new java.util.TreeMap<>(values).entrySet()) {
            var item = entry.getValue();
            if (entry.getKey().equals(path) || (source.isEmpty() || source.equals(item.file))
                    && (item.path.equals(path) || item.path.equals(path + ".default") && path.startsWith("flags."))) {
                describe(report, item);
            }
        }
        if (report.size() == (tier == null ? 0 : 1)) { report.add("未找到该配置项；可用 文件.yml:选项路径 精确查询。存储与凭据不提供查询。"); }
        return report;
    }

    private static List<String> describe(List<String> report, Value item) {
        report.add(item.location() + " = " + item.printable() + (item.restart() ? "【重启】" : "【重载】"));
        return report;
    }

    public List<String> changes(ConfigSnapshot next, boolean storage, boolean definitions) {
        var report = new ArrayList<String>();
        if (storage) { report.add("【重启】storage.yml 已变更，凭据不显示；整次热重载将被拒绝"); }
        if (definitions) { report.add("【重启】权限定义发生变化，整次热重载将被拒绝"); }
        var paths = new TreeSet<>(values.keySet());
        paths.addAll(next.values.keySet());
        var important = new ArrayList<String>();
        var normal = new ArrayList<String>();
        boolean modules = false;
        for (String key : paths) {
            var before = values.get(key);
            var after = next.values.get(key);
            if (before != null && after != null && before.value.equals(after.value)) { continue; }
            var item = Objects.requireNonNullElse(after, before);
            boolean weaker = after != null && after.weakensProtection();
            modules |= item.file.equals(ConfigFiles.PROTECTION) && item.path.startsWith("protection.modules.");
            String row = (weaker ? "【可能放宽保护】" : "") + item.label() + item.location() + "："
                    + (before == null ? "未配置" : before.printable()) + " → " + (after == null ? "移除" : after.printable());
            if (weaker || item.restart()) { report.add(row); }
            else if (item.risk()) { important.add(row); }
            else { normal.add(row); }
        }
        report.addAll(important);
        report.addAll(normal);
        var content = new TreeSet<>(texts.keySet());
        content.addAll(next.texts.keySet());
        for (String file : content) {
            if (!Objects.equals(texts.get(file), next.texts.get(file))) { report.add("【界面或语言】" + file); }
        }
        int count = report.size();
        if (modules) { report.addFirst("【重启】监听模块发生变化，整次热重载将被拒绝。"); }
        report.addFirst("配置预览：" + count + " 项变化，未应用。降低额度不会删除已有数据。");
        return List.copyOf(report);
    }
}
