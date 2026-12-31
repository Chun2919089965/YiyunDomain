package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.spongepowered.configurate.ConfigurationNode;

public final class Limits {
    private static final String DEFAULT = "default";
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_+-]{0,63}", Pattern.CASE_INSENSITIVE);
    private static final KnownKeys RANGE = KnownKeys.of("min", "max");
    private static final KnownKeys SIZE = KnownKeys.of("min-distance").with("x", RANGE).with("y", RANGE)
            .with("z", RANGE).with("y-range", RANGE);
    static final KnownKeys WORLD_KEYS = KnownKeys.of("max-domains").with("size", SIZE)
            .with("subdomains", KnownKeys.of("max-count", "max-depth")).with("members", KnownKeys.of("max-members"));

    private static final KnownKeys MAX = KnownKeys.of("max");
    static final KnownKeys CAPS = KnownKeys.of("max-domains").with("size", KnownKeys.ANY.with("x", MAX).with("y", MAX).with("z", MAX))
            .with("subdomains", KnownKeys.of("max-count", "max-depth")).with("members", KnownKeys.of("max-members"));

    private Limits() {
    }

    public static String id(String name) {
        return NAME.matcher(name).matches() ? name.toLowerCase(Locale.ROOT) : "";
    }

    public static boolean validName(String name) {
        return NAME.matcher(name).matches() && !DEFAULT.equalsIgnoreCase(name);
    }

    static Map<String, ConfigurationNode> overrides(String file, ConfigurationNode section) throws ConfigException {
        Map<String, ConfigurationNode> result = new LinkedHashMap<>();
        for (var entry : section.childrenMap().entrySet()) {
            String name = id(entry.getKey().toString());
            var node = entry.getValue();
            Settings.require(!name.isEmpty(), file, ConfigFiles.path(node), "档案名无效");
            var previous = result.putIfAbsent(name, node);
            if (previous != null) {
                throw new ConfigException(file, ConfigFiles.path(node), "档案名不区分大小写，与 " + ConfigFiles.path(previous) + " 重复");
            }
        }
        return result;
    }

    static List<String> strings(String file, ConfigurationNode node) throws ConfigException {
        Settings.require(node.isList() && !node.childrenList().isEmpty(), file, ConfigFiles.path(node), "要写成非空列表，每行以 - 开头");
        List<String> result = new ArrayList<>();
        for (ConfigurationNode item : node.childrenList()) {
            Settings.require(item.rawScalar() instanceof String, file, ConfigFiles.path(item), "应为名称");
            String text = item.getString("").trim();
            Settings.require(!text.isEmpty(), file, ConfigFiles.path(item), "名称不能为空");
            result.add(text);
        }
        return List.copyOf(result);
    }

    private record Layer(String file, ConfigurationNode node) {
        boolean appliesTo(String path) {
            if (!file.startsWith("rules/worlds/")) {
                return !path.equals("max-domains");
            }
            return path.equals("max-domains") || path.startsWith("size.") || path.startsWith("subdomains.")
                    || path.equals("members.max-members");
        }

        Layer child(String path) {
            return new Layer(file, node.node((Object[]) path.split("[.]")));
        }

        void require(boolean valid, String reason) throws ConfigException {
            Settings.require(valid, file, ConfigFiles.path(node), reason);
        }

        <T> T as(Class<T> type) throws ConfigException {
            return ConfigFiles.map(file, node, type);
        }

        int distance() throws ConfigException {
            int distance = number(0, false);
            require(distance <= 4096, "间隔不能超过 4096 格");
            return distance;
        }

        int number(int min, boolean unlimited) throws ConfigException {
            int value = as(Integer.class);
            if (unlimited && value == -1) {
                return Integer.MAX_VALUE;
            }
            require(value >= min, "不能小于 " + min + (unlimited ? "，不限制请写 -1" : ""));
            return value;
        }

    }

    private record Values(List<Layer> layers, List<Layer> caps, Map<String, String> sources, Map<String, String> paths, String world) {
        private void remember(String path, Layer value) {
            sources.put(world + ":" + path, value.file());
            paths.put(world + ":" + path, ConfigFiles.path(value.node()));
        }

        Layer find(String path) throws ConfigException {
            for (Layer layer : layers) {
                if (!layer.appliesTo(path)) {
                    continue;
                }
                Layer value = layer.child(path);
                if (!value.node().virtual()) {
                    remember(path, value);
                    return value;
                }
            }
            throw new ConfigException(ConfigFiles.LIMITS, path, "缺少选项，请检查上级配置的缩进和类型");
        }

        int capped(String key, int maximum) throws ConfigException {
            var source = find(key);
            int amount = source.number(0, false);
            source.require(amount <= maximum, "不能超过系统安全上限 " + maximum);
            return amount;
        }

        cn.chlchun.yiyundomain.core.rules.AccessLimits access() throws ConfigException {
            return new cn.chlchun.yiyundomain.core.rules.AccessLimits(capped("teams.max", 64), capped("teams.max-members", 256),
                    capped("domain-groups.max", 64), capped("domain-groups.max-domains", 256), capped("grants.max", 1024),
                    capped("templates.max", 27), find("grants.allow-teams").as(Boolean.class),
                    find("grants.allow-identities").as(Boolean.class), find("grants.allow-permanent").as(Boolean.class), 43200);
        }

        int maximum(String key, int minimum) throws ConfigException {
            String base = key.equals("max-domains") && layers.stream().noneMatch(layer -> layer.appliesTo(key) && !layer.child(key).node().virtual())
                    ? "domains.per-world" : key;
            Layer winner = find(base);
            int maximum = winner.number(minimum, true);
            for (Layer cap : caps) {
                Layer candidate = cap.child(key);
                if (candidate.node().virtual()) { continue; }
                int bound = candidate.number(minimum, false);
                if (bound < maximum) {
                    maximum = bound;
                    winner = candidate;
                }
            }
            remember(key, winner);
            if (key.equals("max-domains")) { remember("domains.per-world", winner); }
            return maximum;
        }

        LimitProfile.Range axis(String axis) throws ConfigException {
            int min = find("size." + axis + ".min").number(1, false);
            Layer upper = find("size." + axis + ".max");
            int max = maximum("size." + axis + ".max", 1);
            upper.require(max >= min, "档案或世界 caps 的最大长度不能小于最小长度 " + min);
            return new LimitProfile.Range(min, max);
        }

        LimitProfile profile() throws ConfigException {
            Layer height = find("size.y-range");
            int bottom = Integer.MIN_VALUE;
            int top = Integer.MAX_VALUE;
            if (!"WORLD".equalsIgnoreCase(height.node().getString())) {
                height.require(height.node().isMap(), "请写 WORLD，或者分行填写 min 和 max");
                bottom = height.child("min").as(Integer.class);
                top = height.child("max").as(Integer.class);
                height.require(bottom <= top, "最低高度不能高于最高高度");
            }
            Layer budget = find("domains.max-total-area");
            long area = budget.as(Long.class);
            budget.require(area >= -1, "不能小于 0，不限制请写 -1");
            return new LimitProfile(axis("x"), axis("y"), axis("z"), bottom, top,
                    maximum("subdomains.max-depth", 0), maximum("subdomains.max-count", 0),
                    find("domains.max").number(0, true), maximum("max-domains", 0),
                    find("domains.scope").as(LimitProfile.CountScope.class), find("domains.count-subdomains").as(Boolean.class),
                    area == -1 ? Long.MAX_VALUE : area, find("size.min-distance").distance(),
                    maximum("members.max-members", 0), find("members.max-roles").number(0, true));
        }
    }

    static List<Tier> load(ConfigFiles files, Map<String, WorldConfig.Source> worlds) throws ConfigException {
        KnownKeys keys = KnownKeys.of(files.loadBundled(ConfigFiles.LIMITS)).with("size", SIZE);
        Map<String, Layer> profiles = new LinkedHashMap<>();
        profiles.put(DEFAULT, new Layer(ConfigFiles.LIMITS, files.load(ConfigFiles.LIMITS, keys)));
        for (String file : files.profiles(ConfigFiles.LIMITS)) {
            String name = id(ConfigFiles.profileName(file));
            Settings.require(!name.isEmpty(), file, "", "档案名须为 1 到 64 个英文字母、数字、下划线、加号或短横线，开头不能是符号");
            Layer previous = profiles.get(name);
            if (previous != null) {
                throw new ConfigException(file, "", "档案名不区分大小写，与 " + previous.file() + " 重复");
            }
            ConfigurationNode node = files.read(file, keys.with("permission", KnownKeys.ANY).with("permissions", KnownKeys.ANY)
                    .with("extends", KnownKeys.ANY).with("priority", KnownKeys.ANY));
            profiles.put(name, new Layer(file, node));
        }
        for (Layer profile : profiles.values()) {
            keys.validateSections(profile.file(), profile.node());
        }
        for (WorldConfig.Source world : worlds.values()) {
            for (var group : world.groups().entrySet()) {
                Settings.require(profiles.containsKey(group.getKey()), world.file(), ConfigFiles.path(group.getValue()), "rules/limitations/ 中没有这个档案");
            }
        }
        List<Tier> tiers = new ArrayList<>();
        for (String name : profiles.keySet()) {
            tiers.add(tier(name, profiles, worlds));
        }
        tiers.sort(Comparator.comparing((Tier tier) -> tier.permissions().isEmpty())
                .thenComparing(Comparator.comparingInt(Tier::priority).reversed()).thenComparing(Tier::name));
        return List.copyOf(tiers);
    }

    private static Tier tier(String name, Map<String, Layer> profiles, Map<String, WorldConfig.Source> worlds) throws ConfigException {
        List<String> ancestry = new ArrayList<>();
        List<Layer> chain = new ArrayList<>();
        String current = name;
        while (true) {
            Layer layer = profiles.get(current);
            ancestry.add(current);
            chain.add(layer);
            if (current.equals(DEFAULT)) {
                break;
            }
            Layer parent = layer.child("extends");
            parent.require(parent.node().virtual() || parent.node().rawScalar() instanceof String, "请填写父档案名");
            String reference = parent.node().virtual() ? DEFAULT : parent.node().getString("").trim();
            current = id(reference);
            parent.require(profiles.containsKey(current), "找不到父档案 " + reference);
            parent.require(!ancestry.contains(current), "循环继承：" + String.join(" → ", ancestry) + " → " + current);
        }
        Layer own = chain.getFirst();
        Layer permission = own.child("permission");
        Layer multiple = own.child("permissions");
        multiple.require(permission.node().virtual() || multiple.node().virtual(), "permission 和 permissions 只需填写一个");
        permission.require(permission.node().virtual() || permission.node().rawScalar() instanceof String, "请填写单个权限，多个权限请用 permissions");
        List<String> permissions = name.equals(DEFAULT) ? List.of() : multiple.node().virtual()
                ? List.of(permission.node().getString("yiyundomain.limit." + name).trim()) : strings(own.file(), multiple.node());
        permission.require(permissions.stream().noneMatch(String::isBlank), "权限不能为空");
        Layer priority = own.child("priority");
        int rank = name.equals(DEFAULT) || priority.node().virtual() ? 0 : priority.as(Integer.class);
        Map<String, String> sources = new HashMap<>();
        Map<String, String> paths = new HashMap<>();
        Map<String, LimitProfile> resolved = new HashMap<>();
        for (var entry : worlds.entrySet()) {
            List<Layer> layers = new ArrayList<>();
            List<Layer> caps = new ArrayList<>();
            addWorld(layers, caps, entry.getValue(), ancestry);
            if (!entry.getKey().isEmpty()) {
                addWorld(layers, caps, worlds.get(""), ancestry);
            }
            layers.addAll(chain);
            resolved.put(entry.getKey(), new Values(layers, caps, sources, paths, entry.getKey()).profile());
        }
        Values values = new Values(chain, List.of(), sources, paths, "");
        return new Tier(name, permissions, ancestry.reversed(), sources, paths, rank, resolved.remove(""), resolved, values.access(),
                new Tier.TeleportRule(values.find("teleport.enabled").as(Boolean.class),
                        values.find("teleport.cooldown").number(0, false), values.find("teleport.warmup").number(0, false)));
    }

    private static void addWorld(List<Layer> layers, List<Layer> caps, WorldConfig.Source world, List<String> ancestry) {
        caps.add(new Layer(world.file(), world.node().node("caps")));
        for (String name : ancestry) {
            ConfigurationNode group = world.groups().get(name);
            if (group != null) { layers.add(new Layer(world.file(), group)); }
        }
        layers.add(new Layer(world.file(), world.node().node("limits")));
    }
}
