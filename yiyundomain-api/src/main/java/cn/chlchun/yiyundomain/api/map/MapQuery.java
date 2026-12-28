package cn.chlchun.yiyundomain.api.map;

import cn.chlchun.yiyundomain.api.DomainGroups;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import org.jspecify.annotations.Nullable;

public final class MapQuery {
    public record Filter(@Nullable String server, @Nullable UUID world, @Nullable String owner,
                         @Nullable Set<DomainId> ids, @Nullable Cuboid bounds, @Nullable DomainState state,
                         DomainMaps.@Nullable Layer layer, boolean roots, int offset, int limit, String text, long minArea) {
        public Filter(@Nullable String server, @Nullable UUID world, @Nullable String owner,
                      @Nullable Set<DomainId> ids, @Nullable Cuboid bounds, @Nullable DomainState state,
                      DomainMaps.@Nullable Layer layer, boolean roots, int offset, int limit) {
            this(server, world, owner, ids, bounds, state, layer, roots, offset, limit, "", 0);
        }

        public Filter {
            if (offset < 0 || limit < 1 || limit > 10000) { throw new IllegalArgumentException("Invalid map page"); }
            if (minArea < 0) { throw new IllegalArgumentException("Negative area"); }
            text = text.strip().toLowerCase(Locale.ROOT);
            if (ids != null) { ids = Set.copyOf(ids); }
        }
    }
    private final DomainMaps maps;
    private String server;
    private UUID world;
    private String owner;
    private Set<DomainId> ids;
    private Cuboid bounds;
    private DomainState state;
    private DomainMaps.Layer layer;
    private boolean roots;
    private String text = "";
    private long minArea;
    private int offset;
    private int limit = 500;

    MapQuery(DomainMaps maps) { this.maps = maps; }
    public MapQuery server(String value) { server = value; return this; }
    public MapQuery world(UUID value) { world = value; return this; }
    public MapQuery owner(String publicName) { owner = publicName; return this; }
    public MapQuery ids(Set<DomainId> value) { ids = Set.copyOf(value); return this; }
    public MapQuery group(DomainGroups.Group value) { return ids(value.domains()); }
    public MapQuery bounds(Cuboid value) { bounds = value; return this; }
    public MapQuery viewport(int west, int north, int east, int south) {
        return bounds(new Cuboid(west, Integer.MIN_VALUE, north, east, Integer.MAX_VALUE, south));
    }
    public MapQuery chunk(int east, int south) {
        int west = Math.multiplyExact(east, 16);
        int north = Math.multiplyExact(south, 16);
        return viewport(west, north, Math.addExact(west, 15), Math.addExact(north, 15));
    }
    public MapQuery state(DomainState value) { state = value; return this; }
    public MapQuery layer(DomainMaps.Layer value) { layer = value; return this; }
    public MapQuery topLevelOnly() { roots = true; return this; }
    public MapQuery nameContains(String value) { text = java.util.Objects.requireNonNull(value); return this; }
    public MapQuery minArea(long value) { minArea = value; return this; }
    public MapQuery offset(int value) { offset = value; return this; }
    public MapQuery limit(int value) { limit = value; return this; }
    public CompletionStage<DomainMaps.Snapshot> find() {
        return maps.query(new Filter(server, world, owner, ids, bounds, state, layer, roots, offset, limit, text, minArea));
    }
}
