package cn.chlchun.yiyundomain.api.map;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Layer;
import cn.chlchun.yiyundomain.api.map.DomainMaps.LayerStyle;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/// 可公开展示的领地数据。标签和提示为纯文本，向 HTML 渲染时使用 escape 和 popupHtml。
public record MapFeature(DomainId id, long version, DomainMaps.World world, boolean local, String name, String label,
                         Optional<String> owner, Optional<String> description, Optional<Integer> memberCount,
                         Optional<DomainId> parent, int depth, DomainState state, MapGeometry geometry,
                         Map<Layer, LayerStyle> styles, String popup, Optional<Offer> market, boolean volumetric) {
    public MapFeature { styles = Map.copyOf(styles); }
    public MapFeature(DomainId id, long version, DomainMaps.World world, boolean local, String name, String label,
                      Optional<String> owner, Optional<String> description, Optional<Integer> memberCount,
                      Optional<DomainId> parent, int depth, DomainState state, MapGeometry geometry,
                      Map<Layer, LayerStyle> styles, String popup, Optional<Offer> market) {
        this(id, version, world, local, name, label, owner, description, memberCount, parent, depth, state,
                geometry, styles, popup, market, depth > 0);
    }

    public boolean renderVolume(DomainMaps.Mode mode) {
        return switch (mode) {
            case AUTO -> volumetric;
            case VOLUME -> true;
            case FLAT -> false;
            case HYBRID -> depth > 0;
        };
    }
    public record Offer(Layer type, BigDecimal price, Optional<Duration> period, Optional<Instant> deadline) {}

    public String popupHtml() { return escape(popup).replace("\n", "<br>"); }
    public static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
