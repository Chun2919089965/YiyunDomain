package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Layer;
import cn.chlchun.yiyundomain.api.map.DomainMaps.LayerStyle;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;

import static cn.chlchun.yiyundomain.paper.config.ConfigFiles.MAPS;

@ConfigSerializable
public record MapConfig(boolean enabled, Adapters adapters, Scope scope, List<Mapping> mappings, Display display, Privacy privacy,
                        Layers layers, Templates templates, int intervalMs, int batchSize, int queueCapacity, Divider regionDivider) {
    public enum Scope { LOCAL, NETWORK, CUSTOM }
    @ConfigSerializable public record Adapter(boolean enabled) { }
    @ConfigSerializable public record BlueMap(boolean enabled, DomainMaps.Mode mode, int planeY, boolean volumeDepthTest) { }
    @ConfigSerializable public record Adapters(BlueMap bluemap, Adapter squaremap, Adapter dynmap, Adapter pl3xmap) { }
    @ConfigSerializable public record Target(String adapter, String map) { }
    @ConfigSerializable public record Mapping(String server, UUID world, List<Target> targets) {
        public Mapping { targets = targets == null ? List.of() : List.copyOf(targets); }
    }
    public enum Visibility { PUBLIC, NORMAL, PRIVATE }
    @ConfigSerializable public record Privacy(Map<UUID, Map<String, Boolean>> worlds, Map<String, Boolean> frozen, Visibility mode) {
        public Privacy {
            if (mode == null) { mode = Visibility.PUBLIC; }
            worlds = worlds.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Map.copyOf(entry.getValue())));
            frozen = Map.copyOf(frozen);
        }
        public boolean allows(UUID world, boolean isFrozen, String field) {
            if (mode == Visibility.NORMAL && !field.equals("publish") && !field.equals("market")) { return false; }
            return (!isFrozen || frozen.getOrDefault(field, true)) && worlds.getOrDefault(world, Map.of()).getOrDefault(field, true);
        }
    }
    @ConfigSerializable public record Display(boolean subdomains, boolean frozen, boolean owner, boolean description,
                                              boolean memberCount, boolean market, boolean customColors, boolean allowHide) {}
    @ConfigSerializable public record Templates(String domain, String sale, String rent) {}
    @ConfigSerializable public record Divider(boolean enabled, String color, int width) {
        DomainMaps.Divider resolve() {
            if (color == null || !color.matches("#[0-9a-fA-F]{6}") || width < 1 || width > 32) {
                throw new IllegalArgumentException("region-divider 需要 #RRGGBB 颜色和 1~32 像素线宽");
            }
            return new DomainMaps.Divider(enabled, Integer.parseInt(color.substring(1), 16), width);
        }
    }
    @ConfigSerializable public record Layers(Style domain, Style subdomain, Style frozen, Style sale, Style rent, Style label) {}
    @ConfigSerializable public record Style(String title, boolean hidden, int priority, String fill, double opacity,
                                           String stroke, double strokeOpacity, int width) {
        LayerStyle resolve() {
            if (title.isBlank() || !fill.matches("#[0-9a-fA-F]{6}") || !stroke.matches("#[0-9a-fA-F]{6}")
                    || !(opacity >= 0 && opacity <= 1 && strokeOpacity >= 0 && strokeOpacity <= 1) || width < 0 || width > 32) {
                throw new IllegalArgumentException("图层需要标题、#RRGGBB 颜色、0~1 透明度和 0~32 边宽");
            }
            return new LayerStyle(title, hidden, priority, Integer.parseInt(fill.substring(1), 16), opacity,
                    Integer.parseInt(stroke.substring(1), 16), strokeOpacity, width);
        }
    }

    public MapConfig { mappings = List.copyOf(mappings); }

    public DomainMaps.Context context() {
        var styles = new EnumMap<Layer, LayerStyle>(Layer.class);
        styles.put(Layer.DOMAIN, layers.domain.resolve());
        styles.put(Layer.SUBDOMAIN, layers.subdomain.resolve());
        styles.put(Layer.FROZEN, layers.frozen.resolve());
        styles.put(Layer.SALE, layers.sale.resolve());
        styles.put(Layer.RENT, layers.rent.resolve());
        styles.put(Layer.LABEL, layers.label.resolve());
        Map<DomainMaps.World, List<String>> targets = new HashMap<>();
        for (var mapping : mappings) {
            var key = new DomainMaps.World(mapping.server(), mapping.world());
            var destinations = targets.computeIfAbsent(key, ignored -> new ArrayList<>());
            for (var target : mapping.targets()) {
                String name = target.adapter() + ":" + target.map();
                if (destinations.contains(name)) { throw new IllegalArgumentException("mappings 重复的目标：" + name); }
                destinations.add(name);
            }
        }
        return new DomainMaps.Context(styles, targets, scope == Scope.CUSTOM, adapters.bluemap.mode, adapters.bluemap.planeY,
                regionDivider.resolve(), adapters.bluemap.volumeDepthTest);
    }

    private static void validatePrivacy(org.spongepowered.configurate.ConfigurationNode node) throws ConfigException {
        Settings.require(node.isMap(), MAPS, ConfigFiles.path(node), "请填写隐私字段");
        for (var field : node.childrenMap().values()) {
            Settings.require(List.of("publish", "owner", "description", "member-count", "market").contains(field.key()) && field.rawScalar() instanceof Boolean,
                    MAPS, ConfigFiles.path(field), "未知隐私字段或不是 true/false");
        }
    }

    public static MapConfig load(ConfigFiles files) throws ConfigException {
        var node = files.load(MAPS);
        for (String section : List.of("adapters", "display", "layers", "templates", "region-divider")) {
            if (!node.node(section).isMap()) { throw new ConfigException(MAPS, section, "应为分行书写的配置项"); }
        }
        for (Layer layer : Layer.values()) {
            String key = layer.name().toLowerCase(java.util.Locale.ROOT);
            if (!node.node("layers", key).isMap()) { throw new ConfigException(MAPS, "layers." + key, "应为图层样式"); }
        }
        if (!node.node("mappings").isList()) { throw new ConfigException(MAPS, "mappings", "应为世界映射列表"); }
        for (var source : node.node("mappings").childrenList()) {
            String path = ConfigFiles.path(source);
            Settings.require(source.node("server").getString("").matches("[a-zA-Z0-9_.-]{1,64}"), MAPS, path + ".server", "请填写服务器标识");
            Settings.require(source.node("world").getString("").matches("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}"), MAPS, path + ".world", "请填写世界 UUID");
            Settings.require(!source.node("targets").childrenList().isEmpty(), MAPS, path + ".targets", "至少填写一个目标");
            for (var target : source.node("targets").childrenList()) {
                Settings.require(target.node("adapter").getString("").matches("[a-z0-9_-]+"), MAPS, ConfigFiles.path(target) + ".adapter", "适配器 ID 无效");
                Settings.require(target.node("map").getString("").matches("\\S+"), MAPS, ConfigFiles.path(target) + ".map", "地图名称不能为空或含空格");
            }
        }
        for (String adapter : List.of("bluemap", "squaremap", "dynmap", "pl3xmap")) {
            Settings.require(node.node("adapters", adapter).isMap(), MAPS, "adapters." + adapter, "请按示例分行填写 enabled");
        }
        var privacy = node.node("privacy");
        Settings.require(privacy.isMap() && privacy.node("worlds").isMap(), MAPS, "privacy", "请填写隐私策略映射");
        var policies = new ArrayList<>(privacy.node("worlds").childrenMap().values());
        for (var policy : privacy.node("worlds").childrenMap().values()) {
            try { UUID.fromString(policy.key().toString()); }
            catch (IllegalArgumentException invalid) { throw new ConfigException(MAPS, ConfigFiles.path(policy), "请用世界 UUID"); }
        }
        validatePrivacy(privacy.node("frozen"));
        for (var policy : policies) { validatePrivacy(policy); }
        var config = ConfigFiles.map(MAPS, node, MapConfig.class);
        Settings.between(MAPS, "interval-ms", config.intervalMs, 50, 60000);
        Settings.between(MAPS, "batch-size", config.batchSize, 1, 10000);
        Settings.between(MAPS, "queue-capacity", config.queueCapacity, config.batchSize, 1000000);
        try { config.context(); }
        catch (IllegalArgumentException error) { throw new ConfigException(MAPS, "", error.getMessage()); }
        return config;
    }
}
