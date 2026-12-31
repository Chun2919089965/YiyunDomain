package cn.chlchun.yiyundomain.paper.config;

import static cn.chlchun.yiyundomain.paper.config.ConfigFiles.BORDERS;
import static cn.chlchun.yiyundomain.paper.config.Settings.between;
import static cn.chlchun.yiyundomain.paper.config.Settings.require;

import cn.chlchun.yiyundomain.core.model.Preferences;
import java.util.Map;
import org.bukkit.Material;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;

@ConfigSerializable
public record BorderConfig(Profile profile, Automatic automatic, Manual manual, Particles particles, Effects effects,
                           Network network, Fallback fallback, int signDistance, Divider regionDivider, TerrainOutline terrainOutline,
                           HoldingTool holdingTool, Map<String, Style> styles) {
    public BorderConfig { styles = Map.copyOf(styles); }

    @ConfigSerializable
    public record HoldingTool(boolean enabled, int viewDistance, int maxDomains, boolean showNames, int maxNames) { }

    @ConfigSerializable
    public record Style(Material material, double width, String color, String head, String tail) { }

    public enum Profile { QUALITY, BALANCED, LOW, CUSTOM }

    @ConfigSerializable
    public record Automatic(boolean enabled, int distance, int duration, int maxDomains) {}

    @ConfigSerializable
    public record Manual(int viewDistance, int maxDomains, int duration, boolean showNames, int maxNames, boolean showParticles) {}

    @ConfigSerializable
    public record Divider(boolean enabled, Material material, String color, double width, ShowWhen showWhen,
                          boolean showOthers, boolean showRegionNames, LabelDistances labelDistances) {
        public Divider {
            if (labelDistances == null) { labelDistances = new LabelDistances(12, 32, 64); }
        }
        public int rgb() { return Integer.parseInt(color.substring(1), 16); }
    }

    @ConfigSerializable
    public record LabelDistances(int detail, int normal, int maximum) {}

    @ConfigSerializable
    public record ShowWhen(boolean holdingTool, boolean manual, boolean editing, boolean automatic) {}

    public enum Scene { HOLDING_TOOL, MANUAL, EDITING }

    @ConfigSerializable
    public record TerrainScenes(boolean holdingTool, boolean manual, boolean editing) {}

    @ConfigSerializable
    public record TerrainOutline(boolean defaultEnabled, boolean allowPlayerOverride, TerrainScenes showWhen) {
        public static final TerrainOutline DEFAULT = new TerrainOutline(true, true, new TerrainScenes(true, true, true));

        public boolean enabled(Preferences.Terrain preference) {
            return !allowPlayerOverride || preference == Preferences.Terrain.AUTO ? defaultEnabled : preference == Preferences.Terrain.ON;
        }

        public boolean enabled(Preferences.Terrain preference, Scene scene) {
            return enabled(preference) && switch (scene) {
                case HOLDING_TOOL -> showWhen.holdingTool;
                case MANUAL -> showWhen.manual;
                case EDITING -> showWhen.editing;
            };
        }
    }

    @ConfigSerializable
    public record Particles(boolean enabled, double speed, Near near, Far far) {}

    @ConfigSerializable
    public record Near(int distance, double spacing, double travelDistance) {}

    @ConfigSerializable
    public record Far(double spacing, double travelDistance) {}

    @ConfigSerializable
    public record Effect(boolean enabled) {}

    @ConfigSerializable
    public record Effects(Effect crossing, Effect denied, Effect creation) {}

    @ConfigSerializable
    public record Network(PerPlayer perPlayer, Global global) {}

    @ConfigSerializable
    public record PerPlayer(boolean enabled, int particlesPerSecond, int particlesPerRefresh) {}

    @ConfigSerializable
    public record Global(boolean enabled, int particlesPerSecond) {}

    @ConfigSerializable
    public record Fallback(FallbackParticles particles) {}

    @ConfigSerializable
    public record FallbackParticles(int viewDistance, int maxPoints) {}

    static BorderConfig load(ConfigFiles files) throws ConfigException {
        var root = files.load(BORDERS);
        for (String scene : java.util.List.of("automatic", "manual")) {
            var time = root.node(scene, "duration");
            boolean automatic = scene.equals("automatic");
            time.raw(Durations.read(BORDERS, time, 1000, automatic ? 0 : 1, automatic ? 60 : 600));
        }
        BorderConfig config = ConfigFiles.map(BORDERS, root, BorderConfig.class);
        config.validate();
        return config.preset();
    }

    private BorderConfig preset() {
        return new BorderConfig(profile, automatic, manual, style(profile, particles), effects, network, fallback, signDistance,
                regionDivider, terrainOutline, holdingTool, styles);
    }

    public static Particles style(Profile profile, Particles particles) {
        return switch (profile) {
            case QUALITY -> new Particles(particles.enabled, 1.4, new Near(24, 0.8, 2.7), new Far(1.6, 5.4));
            case BALANCED -> new Particles(particles.enabled, 1.4, new Near(24, 0.8, 5.4), new Far(1.6, 10.8));
            case LOW -> new Particles(particles.enabled, 1.4, new Near(16, 1.2, 5.4), new Far(2.4, 10.8));
            case CUSTOM -> particles;
        };
    }

    private static boolean validColor(String value) { return value != null && value.matches("#[0-9a-fA-F]{6}"); }

    private void validate() throws ConfigException {
        between(BORDERS, "holding-tool.view-distance", holdingTool.viewDistance, 0, 256);
        between(BORDERS, "holding-tool.max-domains", holdingTool.maxDomains, 0, 64);
        between(BORDERS, "holding-tool.max-names", holdingTool.maxNames, 0, 64);
        for (var paint : cn.chlchun.yiyundomain.paper.border.Paint.values()) {
            String key = paint.name().toLowerCase(java.util.Locale.ROOT);
            String path = "styles." + key;
            var style = styles.get(key);
            if (style == null && (key.equals("child") || key.equals("sale"))) { continue; }
            require(style != null, BORDERS, path, "缺少边界样式");
            require(style.material != null && style.material.isBlock() && !style.material.isAir(), BORDERS, path + ".material", "请使用可显示的方块材质");
            require(style.width >= 0.01 && style.width <= 0.12, BORDERS, path + ".width", "要在 0.01 到 0.12 之间");
            require(validColor(style.color) && validColor(style.head) && validColor(style.tail), BORDERS, path, "color、head 和 tail 均需要 #RRGGBB 颜色");
        }
        require(terrainOutline != null && terrainOutline.showWhen != null, BORDERS, "terrain-outline", "请检查地形描边及其显示时机");
        require(regionDivider != null && regionDivider.showWhen != null, BORDERS, "region-divider", "请检查区域分界线及其显示时机");
        require(regionDivider.material != null && regionDivider.material.isBlock() && !regionDivider.material.isAir(),
                BORDERS, "region-divider.material", "请使用可显示的方块材质");
        require(regionDivider.color != null && regionDivider.color.matches("#[0-9a-fA-F]{6}"), BORDERS, "region-divider.color", "需要 #RRGGBB 颜色");
        require(regionDivider.width >= 0.01 && regionDivider.width <= 0.12, BORDERS, "region-divider.width", "要在 0.01 到 0.12 之间");
        var labels = regionDivider.labelDistances;
        require(labels.detail >= 0 && labels.detail <= labels.normal && labels.normal <= labels.maximum && labels.maximum <= 256,
                BORDERS, "region-divider.label-distances", "需要 0 ≤ detail ≤ normal ≤ maximum ≤ 256");
        between(BORDERS, "automatic.distance", automatic.distance, 0, 32);
        between(BORDERS, "automatic.duration", automatic.duration, 0, 60);
        between(BORDERS, "automatic.max-domains", automatic.maxDomains, 1, 24);
        between(BORDERS, "manual.view-distance", manual.viewDistance, 0, 256);
        between(BORDERS, "manual.max-domains", manual.maxDomains, 0, 64);
        between(BORDERS, "manual.duration", manual.duration, 1, 600);
        between(BORDERS, "manual.max-names", manual.maxNames, 0, 64);
        between(BORDERS, "sign-distance", signDistance, 0, 128);
        between(BORDERS, "particles.near.distance", particles.near.distance, 0, 256);
        require(particles.speed >= 0.5 && particles.speed <= 4, BORDERS, "particles.speed", "要在 0.5 到 4 之间");
        require(particles.near.spacing >= 0.4 && particles.near.spacing <= 4, BORDERS, "particles.near.spacing", "要在 0.4 到 4 之间");
        double ratio = particles.far.spacing / particles.near.spacing;
        require(ratio >= 1 && ratio <= 8 && Math.abs(ratio - Math.rint(ratio)) < 1e-6,
                BORDERS, "particles.far.spacing", "须为近处间距的 1 到 8 倍，且倍数是整数");
        require(particles.near.travelDistance >= 1 && particles.near.travelDistance <= 12, BORDERS, "particles.near.travel-distance", "要在 1 到 12 之间");
        require(particles.far.travelDistance >= particles.near.travelDistance && particles.far.travelDistance <= 16,
                BORDERS, "particles.far.travel-distance", "不能比近处短且不能超过 16");
        between(BORDERS, "network.per-player.particles-per-second", network.perPlayer.particlesPerSecond, 1, 5000);
        between(BORDERS, "network.per-player.particles-per-refresh", network.perPlayer.particlesPerRefresh, 1, 1000);
        between(BORDERS, "network.global.particles-per-second", network.global.particlesPerSecond, 1, 10000000);
        between(BORDERS, "fallback.particles.view-distance", fallback.particles.viewDistance, 1, 96);
        between(BORDERS, "fallback.particles.max-points", fallback.particles.maxPoints, 1, 2000);
    }
}
