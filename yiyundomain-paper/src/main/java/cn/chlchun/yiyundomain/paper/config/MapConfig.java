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
public record MapConfig(boolean enabled, Adapters adapters, Scope scope, List<String> mappings, Display display,
                        Layers layers, Templates templates, int intervalMs, int batchSize, int queueCapacity, Divider regionDivider) {
    public enum Scope { LOCAL, NETWORK, CUSTOM }
    @ConfigSerializable public record Adapters(boolean bluemap, boolean squaremap, boolean dynmap, boolean pl3xmap,
                                               DomainMaps.Mode mode, int planeY, boolean volumeDepthTest) {}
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
        for (String mapping : mappings) {
            String[] fields = mapping.strip().split("\\s+", 3);
            if (fields.length != 3 || !fields[2].matches("[a-z0-9_-]+:\\S+")) {
                throw new IllegalArgumentException("映射格式应为：服务器 世界UUID 适配器:地图标识");
            }
            var key = new DomainMaps.World(fields[0], UUID.fromString(fields[1]));
            targets.computeIfAbsent(key, ignored -> new ArrayList<>()).add(fields[2]);
        }
        return new DomainMaps.Context(styles, targets, scope == Scope.CUSTOM, adapters.mode, adapters.planeY,
                regionDivider.resolve(), adapters.volumeDepthTest);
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
        var config = ConfigFiles.map(MAPS, node, MapConfig.class);
        Settings.between(MAPS, "interval-ms", config.intervalMs, 50, 60000);
        Settings.between(MAPS, "batch-size", config.batchSize, 1, 10000);
        Settings.between(MAPS, "queue-capacity", config.queueCapacity, config.batchSize, 1000000);
        try { config.context(); }
        catch (IllegalArgumentException error) { throw new ConfigException(MAPS, "", error.getMessage()); }
        return config;
    }
}
