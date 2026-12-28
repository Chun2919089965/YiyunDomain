package cn.chlchun.yiyundomain.api.map;

import cn.chlchun.yiyundomain.api.Registration;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Predicate;

/// 地图查询、订阅和渲染适配器入口。快照仅包含服主允许发布的领地与字段。
public interface DomainMaps {
    /// 仅转换调用方持有的形状，不做可见性检查。发布地图时应使用公开要素中的几何。
    MapGeometry geometry(DomainShape shape);
    /// 新建一次查询。分页查询之间的数据可能变化，需要固定视图时对同一份快照分页。
    default MapQuery query() { return new MapQuery(this); }
    CompletionStage<Snapshot> query(MapQuery.Filter filter);
    /// 异步获取当前公开范围的完整快照，不要求安装任何地图插件。
    CompletionStage<Snapshot> snapshot();
    /// 隐藏、未发布或不存在的领地均返回空。
    CompletionStage<Optional<MapFeature>> find(DomainId id);
    /// 先发送完整快照，再串行发送增量。关闭返回的注册即可取消订阅。
    Registration subscribe(Listener listener);
    /// 仅订阅匹配的要素。此前匹配但现在不匹配的领地会出现在删除集合中。
    default Registration subscribe(Predicate<? super MapFeature> filter, Listener listener) {
        return subscribe(new FilteredMapListener(filter, listener));
    }
    /// 注册地图适配器并开始同步。ID 必须唯一，适配器还可通过 needsReset 请求全量同步。
    Registration registerAdapter(Adapter adapter);
    /// 限定适配器接收的公开要素，同时保留其诊断信息和健康检查。
    default Registration registerAdapter(Predicate<? super MapFeature> filter, Adapter adapter) {
        return registerAdapter(new FilteredMapListener.FilteredAdapter(filter, adapter));
    }
    Map<String, Set<Capability>> adapters();

    enum Capability { RECTANGLE, POLYGON, MULTI_POLYGON, HOLES, EXTRUSION, POLYLINE, LABEL, ICON, HOVER, POPUP, LAYERS, PRIORITY }
    enum Layer { DOMAIN, SUBDOMAIN, FROZEN, SALE, RENT, LABEL }
    enum Mode { FLAT, VOLUME, HYBRID, AUTO }
    record World(String server, UUID id) {}
    /// 本次同步的目标地图。automatic 为真时，适配器可在本地世界就绪或重载后重新检查目标。
    record Route(List<String> targets, boolean automatic) {
        public Route { targets = List.copyOf(targets); }
    }
    record LayerStyle(String title, boolean hidden, int priority, int fill, double opacity,
                      int stroke, double strokeOpacity, int width) {}
    /// 网页地图独立的分界线样式。颜色为 RGB，线宽以像素为单位。
    record Divider(boolean enabled, int color, int width) {
        public static final Divider HIDDEN = new Divider(false, 0xC084FC, 1);
    }
    record Context(Map<Layer, LayerStyle> layers, Map<World, List<String>> targets, boolean mappedOnly,
                   Mode mode, int planeY, Divider divider, boolean volumeDepthTest) {
        public Context(Map<Layer, LayerStyle> layers, Map<World, List<String>> targets, boolean mappedOnly, Mode mode, int planeY) {
            this(layers, targets, mappedOnly, mode, planeY, Divider.HIDDEN);
        }
        public Context(Map<Layer, LayerStyle> layers, Map<World, List<String>> targets, boolean mappedOnly,
                       Mode mode, int planeY, Divider divider) {
            this(layers, targets, mappedOnly, mode, planeY, divider, false);
        }
        public Context {
            layers = Map.copyOf(layers);
            targets = targets.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    Map.Entry::getKey, entry -> List.copyOf(entry.getValue())));
        }

        public List<String> targets(String adapter, World world) {
            String prefix = adapter + ":";
            return targets.getOrDefault(world, List.of()).stream().filter(value -> value.startsWith(prefix))
                    .map(value -> value.substring(prefix.length())).distinct().toList();
        }

        /// 优先使用此适配器的显式映射。远端世界和仅映射模式均不会回退到本地地图。
        public Route route(String adapter, MapFeature feature, Function<World, List<String>> localTargets) {
            var explicit = targets(adapter, feature.world());
            if (!explicit.isEmpty() || !feature.local() || mappedOnly) { return new Route(explicit, false); }
            return new Route(localTargets.apply(feature.world()), true);
        }
    }
    record Snapshot(long revision, Context context, List<MapFeature> features) {
        public Snapshot { features = List.copyOf(features); }

        public List<MapFeature> page(Predicate<MapFeature> filter, int offset, int limit) {
            if (offset < 0 || limit < 1) { throw new IllegalArgumentException("Invalid page"); }
            return features.stream().filter(filter).skip(offset).limit(limit).toList();
        }
    }
    record Change(long revision, List<MapFeature> upserts, Set<DomainId> removals) {
        public Change { upserts = List.copyOf(upserts); removals = Set.copyOf(removals); }
    }
    /// 回调在后台串行执行，不保证固定线程。reset 替换整份快照及配置；update 按领地 ID 替换或移除。
    /// revision 只在当前订阅内有序，过滤后允许跳号。close 时释放该订阅添加的资源。
    interface Listener {
        void reset(Snapshot snapshot);
        void update(Change change);
        default void close() {}
    }
    interface Adapter extends Listener {
        String id();
        Set<Capability> capabilities();
        default boolean needsReset() { return false; }
    }
    static Predicate<MapFeature> viewport(World world, Cuboid bounds) {
        Cuboid column = bounds.withHeight(Integer.MIN_VALUE, Integer.MAX_VALUE);
        return feature -> feature.world().equals(world) && feature.geometry().cuboids().stream()
                .anyMatch(box -> (feature.geometry().isFlat() ? column : bounds).intersects(box));
    }
    static Predicate<MapFeature> layer(Layer layer) { return feature -> feature.styles().containsKey(layer); }
    static Predicate<MapFeature> state(DomainState state) { return feature -> feature.state() == state; }
}
