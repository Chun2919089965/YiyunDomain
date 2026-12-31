package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.permission.Presets.Preset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.spongepowered.configurate.ConfigurationNode;

public record RoleDefaults(RoleId newcomer, List<MemberRole> stock, Preset tenant, List<Preset> presets, Map<String, String> names) {
    private static final String FILE = "rules/roles.yml";
    public static final RoleDefaults BUILTIN = new RoleDefaults(new RoleId("builder"), Presets.STOCK, Presets.TENANT, Presets.all(), Map.of());

    static RoleDefaults load(ConfigFiles files, FlagTable flags) throws ConfigException {
        var fields = KnownKeys.of("name", "icon", "order", "extends", "permissions");
        var keys = KnownKeys.of("default-role").with("roles", KnownKeys.each(fields))
                .with("area-presets", KnownKeys.each(fields)).with("tenant", fields);
        var root = files.load(FILE, keys);
        keys.validateSections(FILE, root);
        var names = new HashMap<String, String>();
        var stock = new ArrayList<MemberRole>();
        var presets = new ArrayList<Preset>();
        presets.add(Presets.ROLES.getFirst());
        var ids = new HashSet<>(Set.of("tenant", "visitor", "none"));
        for (String section : List.of("roles", "area-presets")) {
            var group = root.node(section);
            Settings.require(group.isMap() && group.childrenMap().size() <= 64, FILE, section, "请按 ID 填写，最多 64 项");
            var ordered = new ArrayList<>(group.childrenMap().values());
            for (var node : ordered) {
                String id = node.key().toString();
                Settings.require(id.matches("[a-z][a-z0-9_-]{0,31}") && ids.add(id), FILE, ConfigFiles.path(node), "ID 不合法、重复或为保留名称");
                if (!node.node("order").virtual()) { ConfigFiles.map(FILE, node.node("order"), Integer.class); }
            }
            ordered.sort(Comparator.comparingInt(node -> node.node("order").getInt(100)));
            for (var node : ordered) {
                var preset = preset(node, flags, names, section.equals("area-presets"));
                presets.add(preset);
                if (!preset.area()) {
                    stock.add(new MemberRole(new RoleId(preset.id()), names.getOrDefault(preset.id(), MemberRole.stockName(preset.id())),
                            preset.icon(), preset.rules()));
                }
            }
        }
        var tenant = preset(root.node("tenant"), flags, names, false);
        presets.add(tenant);
        String id = root.node("default-role").getString("");
        Settings.require(id.equals("visitor") || stock.stream().anyMatch(role -> role.id().value().equals(id)), FILE, "default-role", "请选择 roles 中的角色或 visitor");
        return new RoleDefaults(new RoleId(id), List.copyOf(stock), tenant, List.copyOf(presets), Map.copyOf(names));
    }

    private static Preset preset(ConfigurationNode node, FlagTable flags, Map<String, String> names, boolean area) throws ConfigException {
        String id = node.key().toString();
        String name = node.node("name").getString("").strip();
        String path = ConfigFiles.path(node);
        Settings.require(!name.isEmpty() || Presets.find(id) != null, FILE, path + ".name", "自定义预设需要显示名称");
        if (!name.isEmpty()) {
            Settings.require(!MemberRole.isStockName(name) && name.length() <= 32 && name.chars().noneMatch(Character::isISOControl)
                    && names.values().stream().noneMatch(name::equalsIgnoreCase), FILE, path + ".name", "名称重复或不合法（最多 32 字）");
            names.put(id, name);
        }
        String icon = node.node("icon").getString("NAME_TAG").toLowerCase(Locale.ROOT);
        Settings.require(ItemSource.parse(icon) != null, FILE, path + ".icon", "无法识别物品");
        if (!icon.contains(":")) { icon = "minecraft:" + icon; }
        return new Preset(id, area, icon, rules(node, flags, new HashSet<>()));
    }

    private static RuleSet rules(ConfigurationNode node, FlagTable flags, Set<String> chain) throws ConfigException {
        String path = ConfigFiles.path(node);
        Settings.require(node.isMap() && chain.add(path), FILE, path, "预设不存在或循环继承");
        RuleSet base = RuleSet.EMPTY;
        if (!node.node("extends").virtual()) {
            String parent = node.node("extends").getString("");
            Settings.require(!path.equals("tenant") && !node.parent().node(parent).virtual(), FILE, path + ".extends", "需要同一节中已有的父预设");
            base = rules(node.parent().node(parent), flags, chain);
        }
        var rules = PermissionsConfig.rules(FILE, node.node("permissions"));
        for (var key : rules.values().keySet()) {
            int index = flags.id(key);
            Settings.require(index >= 0 && flags.kind(index) == FlagKind.PRIVILEGE && !flags.spec(index).grant()
                    && flags.spec(index).visibility() != FlagVisibility.ADMIN, FILE, path + ".permissions." + key.path(), "只能使用已注册的普通玩家行为权限");
        }
        var result = RuleSet.builder();
        base.values().forEach(result::set);
        for (var entry : flags.expand(rules).values().entrySet()) {
            var spec = flags.spec(flags.requireId(entry.getKey()));
            if (!spec.grant() && spec.visibility() != FlagVisibility.ADMIN) { result.set(entry.getKey(), entry.getValue()); }
        }
        return result.build();
    }
}
