package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.api.flag.FlagCategory;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.core.flag.FlagOverride;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.paper.craftengine.CraftEngineBridge;
import cn.chlchun.yiyundomain.paper.ui.FlagMenus;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.spongepowered.configurate.ConfigurationNode;

final class FlagDirectory {
    private static final KnownKeys ENTRY = KnownKeys.of("name", "description", "default", "enabled", "admin-only", "force",
            "material", "dialog-icon", "item-model", "custom-model-data", "glint", "states", "grant-owner");
    private static final KnownKeys CATEGORY = KnownKeys.of("id", "name", "description", "order", "visible", "batch-edit",
            "material", "dialog-icon", "item-model", "custom-model-data", "glint", "states");
    private static final KnownKeys KEYS = KnownKeys.of("include").with("category", CATEGORY).with("flags", KnownKeys.each(ENTRY));
    private static final String SETTINGS = ConfigFiles.PERMISSIONS;
    private final ConfigFiles files;
    private final Map<String, Section> sections = new LinkedHashMap<>();
    private final Map<FlagKey, String> owners = new HashMap<>();
    private final Map<FlagKey, FlagKind> custom = new HashMap<>();
    private final Map<FlagKey, FlagOverride> overrides = new HashMap<>();
    private final Map<FlagKey, Icon> icons = new HashMap<>();
    private final Map<FlagKey, String> names = new HashMap<>();
    private final Map<FlagKey, List<String>> descriptions = new HashMap<>();
    private final Map<String, String> sources = new HashMap<>();

    private record Section(String file, String id, FlagKind kind, ConfigurationNode root, List<FlagKey> keys) {}
    private record Ordered(FlagMenus.Group group, int order, String file) {}

    FlagDirectory(ConfigFiles files) { this.files = files; }

    PermissionsConfig.Resolved load(FlagTable table) throws ConfigException {
        ConfigurationNode settings = files.load(SETTINGS, KnownKeys.of(files.loadBundled(SETTINGS)).with("uncategorized", CATEGORY));
        for (String field : List.of("batch-edit", "hide-empty-categories")) {
            ConfigFiles.map(SETTINGS, settings.node(field), Boolean.class);
        }
        for (String field : List.of("append-missing-flags", "generate-missing-categories")) {
            ConfigFiles.map(SETTINGS, settings.node("updates", field), Boolean.class);
        }
        for (FlagKind kind : FlagKind.values()) {
            for (String file : files.categories("rules/flags/" + kind.name().toLowerCase(Locale.ROOT))) {
                read(file, kind, table);
            }
        }
        for (String file : files.categories("rules/flags/addons")) {
            String[] parts = file.split("/");
            if (parts.length != 5 || table.keys().stream().noneMatch(key -> key.namespace().equals(parts[3]) && addon(key))) { continue; }
            read(file, parts[4].startsWith("environment-") ? FlagKind.ENVIRONMENT : FlagKind.PRIVILEGE, table);
        }
        if (!files.restoringFlags()) {
            defaults(settings, table);
            addons(settings, table);
        }
        FlagTable effective = table.withCustom(custom, overrides);
        FlagMenus menus = menus(settings, effective);
        files.commitCategories();
        return new PermissionsConfig.Resolved(effective, menus);
    }

    private static boolean addon(FlagKey key) {
        return !key.namespace().equals(FlagKey.BUILTIN_NAMESPACE) && !key.namespace().equals("custom");
    }

    private void read(String file, FlagKind kind, FlagTable table) throws ConfigException {
        ConfigurationNode root = files.read(file, KEYS);
        KEYS.validateSections(file, root);
        ConfigurationNode category = root.node("category");
        String id = category.node("id").getString(file.substring(file.lastIndexOf('/') + 1, file.length() - 4));
        for (String option : List.of("visible", "batch-edit")) {
            if (!category.node(option).virtual()) { ConfigFiles.map(file, category.node(option), Boolean.class); }
        }
        Settings.require(id.matches("[a-z0-9_-]{1,72}") && !id.equals("other"), file, "category.id", "分类标识应为小写字母、数字、短横线或下划线，other 为保留名");
        String previous = sources.putIfAbsent(kind + ":" + id, file);
        Settings.require(previous == null || previous.equals(file), file, "category.id", "分类重复，首次定义于 " + previous);
        List<FlagKey> members = new ArrayList<>();
        for (var item : root.node("flags").childrenMap().entrySet()) {
            ConfigurationNode node = item.getValue();
            FlagKey key = parse(file, node, item.getKey().toString());
            if (file.startsWith("rules/flags/addons/")) {
                Settings.require(addon(key) && key.namespace().equals(file.split("/")[3]), file, ConfigFiles.path(node), "附属权限命名空间与目录不一致");
            }
            String first = owners.putIfAbsent(key, file);
            Settings.require(first == null || first.equals(file) && !members.contains(key), file, ConfigFiles.path(node),
                    "权限重复，首次定义于 " + first + "，仅展示时请用 include");
            if (key.namespace().equals("custom")) {
                custom.put(key, kind);
            } else if (!valid(file, key, kind, table)) { continue; }
            int index = table.id(key);
            Settings.require(node.isMap(), file, ConfigFiles.path(node), "请分行填写权限配置");
            Settings.require(node.node("grant-owner").virtual() || index >= 0 && table.spec(index).grant(), file,
                    ConfigFiles.path(node), "grant-owner 仅用于授予型权限");
            overrides.put(key, PermissionsConfig.override(file, node));
            if (!node.node("material").virtual() || !node.node("states").virtual() || !node.node("dialog-icon").virtual()) {
                icons.put(key, FlagMenus.icon(files, file, node));
            }
            String name = node.node("name").getString();
            if (name != null) { names.put(key, name); }
            descriptions.put(key, description(node));
            members.add(key);
        }
        sections.put(file, new Section(file, id, kind, root, members));
    }

    private static FlagKey parse(String file, ConfigurationNode node, String raw) throws ConfigException {
        FlagKey key = Settings.parseFlag(raw);
        if (key == null) { throw new ConfigException(file, ConfigFiles.path(node), "无效权限：" + raw); }
        return key;
    }

    private static boolean valid(String file, FlagKey key, FlagKind kind, FlagTable table) throws ConfigException {
        int index = table.id(key);
        if (index < 0 && (addon(key) || key.equals(CraftEngineBridge.FURNITURE))) { return false; }
        if (index < 0) {
            String near = KnownKeys.nearest(key.path(), table.keys().stream().map(FlagKey::path).toList());
            throw new ConfigException(file, "flags." + key.path(), "未注册的权限 " + key + (near == null ? "" : "，是不是想写 " + near + "？"));
        }
        Settings.require(table.kind(index) == kind && !table.isCategory(index), file, "flags." + key.path(), "只能使用本类具体权限：" + key);
        return true;
    }

    private void defaults(ConfigurationNode settings, FlagTable table) throws ConfigException {
        for (String bundled : files.bundled("rules/flags/categories.txt")) {
            String text = files.bundledText(bundled);
            FlagKind kind = bundled.startsWith("rules/flags/privilege/") ? FlagKind.PRIVILEGE : FlagKind.ENVIRONMENT;
            String id = bundled.substring(bundled.lastIndexOf('/') + 1, bundled.length() - 4);
            String target = sources.getOrDefault(kind + ":" + id, bundled);
            ConfigText.FlagTemplate template = ConfigText.flagTemplate(bundled, text);
            StringBuilder missing = new StringBuilder();
            template.entries().forEach((path, block) -> {
                if (!owners.containsKey(FlagKey.builtin(path))) { missing.append(block); }
            });
            if (missing.isEmpty()) { continue; }
            merge(target, kind, table, settings, template.header(), missing.toString());
        }
    }

    private void merge(String file, FlagKind kind, FlagTable table, ConfigurationNode settings, String header, String additions) throws ConfigException {
        boolean exists = sections.containsKey(file);
        if (!settings.node("updates", exists ? "append-missing-flags" : "generate-missing-categories").getBoolean(true)) { return; }
        String text = header + additions;
        if (exists) {
            String merged = ConfigText.appendFlags(files.categoryText(file), additions);
            if (merged == null) {
                files.warn(file, "flags", "无法安全补写，请使用分行格式；缺失权限使用注册默认值");
                return;
            }
            text = merged;
        }
        files.stageCategory(file, text);
        read(file, kind, table);
    }

    private void addons(ConfigurationNode settings, FlagTable table) throws ConfigException {
        Map<String, List<FlagSpec>> groups = new LinkedHashMap<>();
        for (int index = 0; index < table.size(); index++) {
            FlagSpec spec = table.spec(index);
            FlagKey key = spec.key();
            if (!addon(key) || table.isCategory(index) || owners.containsKey(key)) { continue; }
            Settings.require(key.namespace().matches("[a-z0-9_-][a-z0-9_.-]*[a-z0-9_-]|[a-z0-9_-]"), SETTINGS, "addons", "无效命名空间 " + key);
            String id = spec.category() == null ? "default" : spec.category().id();
            String file = "rules/flags/addons/" + key.namespace() + "/" + spec.kind().name().toLowerCase(Locale.ROOT) + "-" + id + ".yml";
            groups.computeIfAbsent(file, ignored -> new ArrayList<>()).add(spec);
        }
        for (var entry : groups.entrySet()) {
            FlagSpec first = entry.getValue().getFirst();
            String namespace = first.key().namespace();
            FlagCategory category = first.category() == null ? new FlagCategory("default", namespace, "PAPER", 500) : first.category();
            String id = "addon_" + namespace.replace('.', '_') + "_" + category.id();
            if (id.length() > 72 || namespace.contains(".") || namespace.contains("_") || category.id().contains("_")) {
                String suffix = java.util.UUID.nameUUIDFromBytes(entry.getKey().getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
                id = id.substring(0, Math.min(35, id.length())) + "_" + suffix;
            }
            String header = "schema-version: 1\ncategory:\n  id: " + id + "\n  name: " + quote(category.name())
                    + "\n  material: " + quote(category.icon()) + "\n  order: " + category.order() + "\nflags:\n";
            StringBuilder entries = new StringBuilder();
            for (FlagSpec spec : entry.getValue()) {
                entries.append("  '").append(spec.key()).append("':\n    enabled: true\n    default: ")
                        .append(spec.defaultValue() ? "allow" : "deny").append("\n    admin-only: ")
                        .append(spec.visibility() == FlagVisibility.ADMIN).append("\n    force: none\n    material: ")
                        .append(quote(spec.icon() == null ? "minecraft:paper" : spec.icon())).append("\n");
            }
            merge(entry.getKey(), first.kind(), table, settings, header, entries.toString());
        }
    }

    private static String quote(String value) { return "'" + value.replace("'", "''").replaceAll("\\R", " ") + "'"; }

    private static List<String> description(ConfigurationNode node) {
        ConfigurationNode text = node.node("description");
        return text.isList() ? text.childrenList().stream().map(line -> line.getString("")).toList()
                : text.virtual() ? List.of() : List.of(text.getString(""));
    }

    private FlagMenus menus(ConfigurationNode settings, FlagTable table) throws ConfigException {
        String mode = choice(settings, "flag-display", "ICON", "STATE");
        String order = choice(settings, "category-sort", "ORDER", "NAME", "FILE");
        boolean sortFlags = choice(settings, "flag-sort", "CONFIG", "NAME").equals("NAME");
        List<Ordered> groups = new ArrayList<>();
        Set<FlagKey> assigned = new HashSet<>();
        for (Section section : sections.values()) {
            var members = new LinkedHashSet<>(section.keys());
            ConfigurationNode include = section.root().node("include");
            Settings.require(include.virtual() || include.isList(), section.file(), "include", "请填写权限列表");
            for (ConfigurationNode reference : include.childrenList()) {
                FlagKey key = parse(section.file(), reference, reference.getString(""));
                if (valid(section.file(), key, section.kind(), table)) { members.add(key); }
            }
            assigned.addAll(members);
            if (members.isEmpty() && section.file().startsWith("rules/flags/addons/")) { continue; }
            group(groups, section.file(), section.id(), section.kind(), section.root().node("category"),
                    new ArrayList<>(members), settings, sortFlags);
        }
        for (FlagKind kind : FlagKind.values()) {
            List<FlagKey> rest = new ArrayList<>();
            for (FlagKey key : table.keys()) {
                int index = table.requireId(key);
                if (table.kind(index) == kind && !table.isCategory(index) && !assigned.contains(key)) { rest.add(key); }
            }
            if (!rest.isEmpty()) { group(groups, SETTINGS, "other", kind, settings.node("uncategorized"), rest, settings, sortFlags); }
        }
        Comparator<Ordered> byFile = Comparator.comparing(Ordered::file);
        groups.sort(switch (order) {
            case "FILE" -> byFile;
            case "NAME" -> Comparator.<Ordered, String>comparing(item -> item.group().name() == null ? item.group().id() : item.group().name()).thenComparing(byFile);
            default -> Comparator.comparingInt(Ordered::order).thenComparing(byFile);
        });
        return new FlagMenus(FlagMenus.index(groups.stream().map(Ordered::group).toList()), icons, mode.equals("STATE"),
                names, descriptions, settings.node("hide-empty-categories").getBoolean(true));
    }

    private void group(List<Ordered> groups, String file, String id, FlagKind kind, ConfigurationNode category,
                       List<FlagKey> members, ConfigurationNode settings, boolean sort) throws ConfigException {
        if (!category.node("visible").getBoolean(true)) { return; }
        if (sort) { members.sort(Comparator.comparing(key -> names.getOrDefault(key, key.asString()))); }
        boolean batch = settings.node("batch-edit").getBoolean(true) && category.node("batch-edit").getBoolean(true);
        var group = new FlagMenus.Group(id, kind, category.node("name").getString(), FlagMenus.icon(files, file, category),
                members, batch, description(category));
        groups.add(new Ordered(group, category.node("order").virtual() ? 1000 : ConfigFiles.map(file, category.node("order"), Integer.class), file));
    }

    private static String choice(ConfigurationNode node, String key, String... options) throws ConfigException {
        String value = node.node(key).getString("").toUpperCase(Locale.ROOT);
        Settings.require(List.of(options).contains(value), SETTINGS, key, "可选值：" + String.join("、", options));
        return value;
    }
}
