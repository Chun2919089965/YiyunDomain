package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

public final class DomainSearch {
    public enum Order { NAME, NEWEST, LARGEST }

    public record Filter(@Nullable UUID owner, @Nullable UUID member, @Nullable UUID world, @Nullable String server,
                         @Nullable DomainState state, boolean roots, String text, long minArea, Instant since,
                         boolean forSale, boolean forRent, Order order, int offset, int limit) {}

    private final Function<Filter, CompletionStage<List<DomainView>>> query;
    private @Nullable UUID owner;
    private @Nullable UUID member;
    private @Nullable UUID world;
    private @Nullable String server;
    private @Nullable DomainState state;
    private boolean roots;
    private boolean forSale;
    private boolean forRent;
    private String text = "";
    private long minArea;
    private Instant since = Instant.MIN;
    private Order order = Order.NAME;
    private int offset;
    private int limit = 50;

    public DomainSearch(Function<Filter, CompletionStage<List<DomainView>>> query) { this.query = query; }
    public DomainSearch owner(UUID value) { owner = value; return this; }
    public DomainSearch member(UUID value) { member = value; return this; }
    public DomainSearch world(UUID value) { world = value; return this; }
    public DomainSearch server(String value) { server = value; return this; }
    public DomainSearch state(DomainState value) { state = value; return this; }
    public DomainSearch topLevelOnly() { roots = true; return this; }
    public DomainSearch forSale() { forSale = true; return this; }
    public DomainSearch forRent() { forRent = true; return this; }
    public DomainSearch nameContains(String value) { text = value.toLowerCase(Locale.ROOT); return this; }
    public DomainSearch minArea(long value) { minArea = value; return this; }
    public DomainSearch since(Instant value) { since = value; return this; }
    public DomainSearch order(Order value) { order = value; return this; }
    public DomainSearch offset(int value) { offset = value; return this; }
    public DomainSearch limit(int value) { limit = value; return this; }

    public CompletionStage<List<DomainView>> find() {
        if (limit < 1 || limit > 500 || offset < 0 || minArea < 0) {
            throw new IllegalArgumentException("每页 1 到 500 项，偏移量和最小面积不能为负");
        }
        return query.apply(new Filter(owner, member, world, server, state, roots, text, minArea, since, forSale, forRent, order, offset, limit));
    }
}
