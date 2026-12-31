package cn.chlchun.yiyundomain.paper.session;

import cn.chlchun.yiyundomain.api.paper.IdentityProvider;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.KnownKeys;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.spongepowered.configurate.ConfigurationNode;

public record AccessSettings(Map<String, Display> sources, Map<String, Preset> presets, boolean enabled,
                             boolean onLogin, int minutes, int maximum, String scope, boolean permanent,
                             boolean custom, int grantMinutes, java.util.List<Integer> durations) {
    private static final String FILE = "rules/access.yml";
    public static final List<String> CATEGORY_ORDER = List.of("build", "interact", "entity", "movement", "container", "combat",
            "vehicle", "farming", "item", "projectile", "redstone", "management", "limit", "economy", "protected-area");
    public static final Set<String> CATEGORIES = Set.copyOf(CATEGORY_ORDER);
    private static final Set<String> SERVER = Set.of("economy", "limit", "protected-area");
    private static final Set<String> SCOPES = Set.of("domain", "world", "server");
    public static final AccessSettings DEFAULT = new AccessSettings(Map.of(), Map.of(), true, false, 15, 120, "domain",
            true, true, 43200, List.of(60, 1440, 10080, 0));
    public record Display(String name, String icon, List<String> description, int order) { }
    public record Preset(Display display, Set<String> categories, Set<String> scopes, String scope, int minutes, boolean confirm) {
        public Preset { confirm = confirm || categories.stream().anyMatch(SERVER::contains); }
    }

    public Set<String> identities() { return sources.keySet(); }
    public String label(String identity) {
        var display = sources.get(identity);
        return display == null ? identity.substring(identity.indexOf(':') + 1) : display.name();
    }

    public Preset resolve(String id) {
        var preset = presets.get(id);
        if (preset != null) { return preset; }
        var categories = Set.of(id.split(",", -1));
        if (!CATEGORIES.containsAll(categories)) { throw new IllegalArgumentException(); }
        boolean global = categories.stream().anyMatch(SERVER::contains);
        return new Preset(new Display(id, "", List.of(), 100), categories, global ? Set.of("server") : SCOPES,
                global ? "server" : scope, minutes, false);
    }

    public static AccessSettings load(ConfigFiles files) throws ConfigException {
        try { return parse(files); } catch (ConfigException invalid) { throw files.locate(invalid); }
    }

    private static AccessSettings parse(ConfigFiles files) throws ConfigException {
        var display = KnownKeys.of("name", "icon", "description", "order");
        var scheme = display.with("categories", KnownKeys.ANY).with("default-duration", KnownKeys.ANY)
                .with("default-scope", KnownKeys.ANY).with("allowed-scopes", KnownKeys.ANY).with("require-confirmation", KnownKeys.ANY);
        var keys = KnownKeys.ANY.with("identities", KnownKeys.each(display.with("source", KnownKeys.ANY).with("enabled", KnownKeys.ANY)))
                .with("bypass", KnownKeys.of("enabled", "default-enabled", "default-duration", "max-duration", "default-scope")
                        .with("presets", KnownKeys.each(scheme)));
        var root = files.load(FILE, keys);
        keys.validateSections(FILE, root);
        var sources = new HashMap<String, Display>();
        var names = new java.util.HashSet<String>();
        var identities = root.node("identities");
        check(identities.isMap() && identities.childrenMap().size() <= 128, identities, "请按示例分行配置，最多 128 项");
        for (var node : identities.childrenMap().values()) {
            String key = node.node("source").getString("");
            check(key.matches("(?!team:|player:)[a-z0-9_-]+:[a-zA-Z0-9_.+-]{1,96}"), node, "身份来源格式不正确");
            var item = display(node);
            if (node.node("enabled").virtual() || bool(node.node("enabled"))) {
                check(sources.put(key, item) == null && names.add(item.name()), node, "身份来源或显示名重复");
            }
        }
        var bypass = root.node("bypass");
        int max = duration(bypass.node("max-duration"), 120);
        int minutes = duration(bypass.node("default-duration"), max);
        String scope = scope(bypass.node("default-scope"), "domain");
        var presets = new HashMap<String, Preset>();
        for (var node : bypass.node("presets").childrenMap().values()) {
            String id = node.key().toString();
            check(id.matches("[a-z][a-z0-9_-]{0,31}") && !Set.of("off", "true", "false").contains(id) && !CATEGORIES.contains(id), node, "方案名无效或与类别冲突");
            var categories = Set.copyOf(strings(node.node("categories")));
            check(!categories.isEmpty() && CATEGORIES.containsAll(categories), node, "未知或空的旁路类别");
            boolean global = categories.stream().anyMatch(SERVER::contains);
            Set<String> allowed = node.node("allowed-scopes").virtual() ? (global ? Set.of("server") : SCOPES)
                    : strings(node.node("allowed-scopes")).stream().map(value -> value.toLowerCase(java.util.Locale.ROOT)).collect(java.util.stream.Collectors.toUnmodifiableSet());
            String selected = scope(node.node("default-scope"), global ? "server" : scope);
            check(SCOPES.containsAll(allowed) && allowed.contains(selected) && (!global || allowed.equals(Set.of("server"))), node, "默认范围不在允许列表中或该方案仅支持 server");
            presets.put(id, new Preset(display(node), categories, allowed, selected, node.node("default-duration").virtual() ? minutes
                    : duration(node.node("default-duration"), max), !node.node("require-confirmation").virtual() && bool(node.node("require-confirmation"))));
        }
        var grants = files.mainSection("grants");
        int limit = duration(grants.node("max-duration"), 43200);
        boolean permanent = bool(grants.node("allow-permanent"));
        boolean custom = bool(grants.node("allow-custom-duration"));
        var options = new java.util.LinkedHashSet<Integer>();
        check(grants.node("durations").isList(), grants.node("durations"), "请填写时长列表");
        for (var node : grants.node("durations").childrenList()) {
            int value = "permanent".equals(node.getString()) ? 0 : duration(node, limit);
            if (value != 0 || permanent) { check(options.add(value), node, "重复的快捷时长"); }
        }
        check(custom || options.stream().anyMatch(value -> value > 0), grants, "关闭手填时须保留至少一个非永久时长，供禁止永久授权的档案使用");
        check(bool(bypass.node("enabled")) || !bool(bypass.node("default-enabled")), bypass, "关闭绕过后不能启用登录自动绕过");
        return new AccessSettings(Map.copyOf(sources), Map.copyOf(presets), bool(bypass.node("enabled")), bool(bypass.node("default-enabled")),
                minutes, max, scope, permanent, custom, limit, List.copyOf(options));
    }

    private static Display display(ConfigurationNode node) throws ConfigException {
        String name = node.node("name").getString(node.key().toString()).strip();
        String icon = node.node("icon").getString("");
        check(!name.isEmpty() && name.length() <= 48 && name.chars().noneMatch(Character::isISOControl), node, "请填写 1～48 字的名称");
        check(icon.isEmpty() || cn.chlchun.yiyundomain.paper.config.ItemSource.parse(icon) != null, node, "无效图标");
        return new Display(name, icon, node.node("description").virtual() ? List.of() : strings(node.node("description")),
                node.node("order").virtual() ? 100 : ConfigFiles.map(FILE, node.node("order"), Integer.class));
    }

    private static List<String> strings(ConfigurationNode node) throws ConfigException {
        check(node.isList(), node, "必须填写列表");
        return node.childrenList().stream().map(item -> item.getString("")).toList();
    }
    private static String source(ConfigurationNode node) {
        return ConfigFiles.path(node).startsWith("grants") ? "config.yml" : FILE;
    }
    private static boolean bool(ConfigurationNode node) throws ConfigException { return ConfigFiles.map(source(node), node, Boolean.class); }
    private static int duration(ConfigurationNode node, int max) throws ConfigException {
        return cn.chlchun.yiyundomain.paper.config.Durations.read(source(node), node, 60000, 1, max);
    }
    private static String scope(ConfigurationNode node, String fallback) throws ConfigException {
        String value = node.getString(fallback).toLowerCase(java.util.Locale.ROOT);
        check(SCOPES.contains(value), node, "请填写 domain、world 或 server");
        return value;
    }
    private static void check(boolean valid, ConfigurationNode node, String reason) throws ConfigException {
        if (!valid) { throw new ConfigException(source(node), ConfigFiles.path(node), reason); }
    }

    public Map<String, Boolean> sample(Player player) {
        Map<String, Boolean> result = new HashMap<>();
        for (String source : identities()) {
            String[] parts = source.split(":", 2);
            switch (parts[0]) {
                case "permission" -> result.put(source, player.hasPermission(parts[1]));
                case "luckperms" -> {
                    if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
                        result.put(source, player.hasPermission("group." + parts[1]));
                    }
                }
                default -> {
                    for (var registration : Bukkit.getServicesManager().getRegistrations(IdentityProvider.class)) {
                        try {
                            var provider = registration.getProvider();
                            if (registration.getPlugin().isEnabled() && provider.namespace().equals(parts[0])) {
                                result.put(source, provider.includes(player, parts[1]));
                                break;
                            }
                        } catch (RuntimeException | LinkageError unavailable) { break; }
                    }
                }
            }
        }
        return result;
    }
}
