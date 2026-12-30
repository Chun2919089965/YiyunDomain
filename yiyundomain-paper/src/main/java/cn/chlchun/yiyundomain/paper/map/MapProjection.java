package cn.chlchun.yiyundomain.paper.map;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.map.DomainMaps;
import cn.chlchun.yiyundomain.api.map.DomainMaps.Layer;
import cn.chlchun.yiyundomain.api.map.DomainMaps.LayerStyle;
import cn.chlchun.yiyundomain.api.map.MapFeature;
import cn.chlchun.yiyundomain.api.map.MapGeometry;
import cn.chlchun.yiyundomain.core.map.ProjectedShape;
import cn.chlchun.yiyundomain.core.model.Appearance.MapLook;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.config.MapConfig;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.jspecify.annotations.Nullable;

final class MapProjection {
    private static final Pattern FIELD = Pattern.compile("\\{([a-zA-Z]+)}");
    final MapConfig config;
    final DomainMaps.Context context;
    private final Function<UUID, String> names;

    MapProjection(MapConfig config, Function<UUID, String> names) {
        this.config = config;
        this.context = config.context();
        this.names = names;
    }

    private boolean allows(Domain domain, String field) {
        return config.privacy().allows(domain.world(), domain.state() == DomainState.FROZEN, field);
    }

    private boolean visible(Domain domain) {
        var display = config.display();
        if (config.privacy().mode() == MapConfig.Visibility.PRIVATE
                && !domain.owner().equals(domain.appearance().map().publishedBy())) { return false; }
        return allows(domain, "publish") && domain.state() != DomainState.ARCHIVED && (display.frozen() || domain.state() != DomainState.FROZEN)
                && (display.subdomains() || domain.isTopLevel()) && !domain.appearance().map().hidden();
    }

    @Nullable MapFeature project(DomainSnapshot snapshot, DomainRecord record, @Nullable MapFeature previous, Instant now) {
        Domain domain = record.domain();
        if (!config.enabled() || !visible(domain)) { return null; }
        boolean local = snapshot.isLocal(domain);
        var world = new DomainMaps.World(domain.serverId(), domain.world());
        if (config.scope() == MapConfig.Scope.LOCAL && !local || context.mappedOnly() && !context.targets().containsKey(world)) { return null; }
        for (Domain current = domain; current.parentId() != null;) {
            current = snapshot.domain(current.parentId());
            if (current == null || !visible(current)) { return null; }
        }
        MapGeometry geometry = previous == null ? null : previous.geometry();
        var regions = domain.shape().regions();
        if (geometry == null || geometry.isFlat() != domain.isFlat() || geometry.cuboids().size() != regions.size()) {
            geometry = new ProjectedShape(domain.shape());
        }
        else {
            for (int index = 0; index < regions.size(); index++) {
                if (!geometry.cuboids().get(index).equals(regions.get(index).bounds())) {
                    geometry = new ProjectedShape(domain.shape());
                    break;
                }
            }
        }
        var display = config.display();
        MapLook look = domain.appearance().map();
        String label = look.label().isBlank() ? domain.display().map(MapProjection::plain).filter(value -> !value.isBlank()).orElse(domain.name()) : look.label();
        String owner = display.owner() && allows(domain, "owner") && !look.hideOwner() ? names.apply(domain.owner()) : null;
        String description = display.description() && allows(domain, "description") && !look.hideDescription() && domain.appearance().description() != null
                ? plain(domain.appearance().description()) : null;
        Integer members = display.memberCount() && allows(domain, "member-count") && !look.hideMembers() ? record.members().size() : null;
        var market = display.market() && allows(domain, "market") ? offer(record, now) : null;
        var styles = new EnumMap<Layer, LayerStyle>(Layer.class);
        Layer layer = domain.state() == DomainState.FROZEN ? Layer.FROZEN : domain.isTopLevel() ? Layer.DOMAIN : Layer.SUBDOMAIN;
        LayerStyle base = context.layers().get(layer);
        if (display.customColors() && layer != Layer.FROZEN && !look.equals(MapLook.DEFAULT)) {
            base = new LayerStyle(base.title(), base.hidden(), base.priority(), color(look.fill(), base.fill()),
                    look.opacity() < 0 ? base.opacity() : look.opacity() / 100.0, color(look.stroke(), base.stroke()), base.strokeOpacity(), base.width());
        }
        styles.put(layer, base);
        styles.put(Layer.LABEL, context.layers().get(Layer.LABEL));
        if (market != null) { styles.put(market.type(), context.layers().get(market.type())); }
        var fields = new HashMap<String, String>();
        fields.put("label", label);
        fields.put("name", domain.name());
        fields.put("owner", owner);
        fields.put("description", description);
        fields.put("members", members == null ? null : members.toString());
        fields.put("area", Long.toString(geometry.area()));
        fields.put("volume", geometry.isFlat() ? "∞" : Long.toString(geometry.volume()));
        fields.put("minY", geometry.isFlat() ? "−∞" : Integer.toString(geometry.bounds().minY()));
        fields.put("maxY", geometry.isFlat() ? "+∞" : Integer.toString(geometry.bounds().maxY()));
        fields.put("regions", Integer.toString(regions.size()));
        fields.put("server", domain.serverId());
        fields.put("state", domain.state().name());
        String template = config.templates().domain();
        if (market != null) {
            fields.put("price", market.price().toPlainString());
            market.period().ifPresent(period -> fields.put("period", period.toString()));
            template += "\n" + (market.type() == Layer.SALE ? config.templates().sale() : config.templates().rent());
        }
        return new MapFeature(domain.id(), domain.version(), world, local, domain.name(), label, Optional.ofNullable(owner),
                Optional.ofNullable(description), Optional.ofNullable(members), domain.parent(), domain.depth(), domain.state(),
                geometry, styles, render(template, fields), Optional.ofNullable(market), !domain.isFlat());
    }

    private static String plain(String value) {
        return PlainTextComponentSerializer.plainText().serialize(Texts.playerText(value));
    }

    private static int color(String value, int fallback) { return value.isEmpty() ? fallback : Integer.parseInt(value.substring(1), 16); }

    private static String render(String template, Map<String, String> fields) {
        var result = new java.util.StringJoiner("\n");
        for (String line : template.lines().toList()) {
            Matcher matcher = FIELD.matcher(line);
            if (matcher.results().anyMatch(match -> fields.get(match.group(1)) == null)) { continue; }
            result.add(matcher.replaceAll(match -> Matcher.quoteReplacement(fields.get(match.group(1)))));
        }
        return result.toString();
    }

    private static MapFeature.@Nullable Offer offer(DomainRecord record, Instant now) {
        var sale = record.sale();
        if (sale != null && !sale.isDirected() && !sale.listing().expired(now)) {
            return new MapFeature.Offer(Layer.SALE, sale.price().amount(), Optional.empty(), Optional.ofNullable(sale.expiresAt()));
        }
        var rent = record.rental();
        if (rent != null && rent.lease() == null && rent.listing().target() == null && !rent.expired(now)) {
            return new MapFeature.Offer(Layer.RENT, rent.price().amount(), Optional.of(rent.period()), Optional.ofNullable(rent.listing().deadline()));
        }
        return null;
    }
}
