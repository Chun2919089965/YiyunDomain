/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.session;

import cn.chlchun.yiyundomain.api.DomainOperations.PresenceCause;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.core.transfer.ForeignData;
import cn.chlchun.yiyundomain.network.Message;
import cn.chlchun.yiyundomain.nms.NmsAccess;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.border.ParticleOverlay;
import cn.chlchun.yiyundomain.storage.JdbcPlayerStore;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;

/// 在线玩家的会话：上线时读回草稿，下线时保存，读写数据库都不占用区域线程。
public final class Sessions implements Listener {

    private static final int EDITOR_TICKS = 2;
    private static final int SIGN_TICKS = 20;
    private static final int DRAFT_SAVE_TICKS = 20 * 60;

    private final YiyunDomainPlatform platform;
    private final JdbcPlayerStore store;
    private final @Nullable NmsAccess nms;
    private final Map<UUID, JdbcPlayerStore.Profile> profiles;
    private final Map<UUID, PlayerSession> sessions = new ConcurrentHashMap<>();
    /// 正在群组里其他服务器上的玩家。
    private final Map<UUID, ServerId> elsewhere = new ConcurrentHashMap<>();
    /// 按玩家排队的数据库操作：快速重连时，"读回"必须排在上一次"保存"之后。
    private final Map<UUID, Object> locks = new ConcurrentHashMap<>();

    public Sessions(YiyunDomainPlatform platform, JdbcPlayerStore store, Map<UUID, JdbcPlayerStore.Profile> profiles,
                    @Nullable NmsAccess nms) {
        this.platform = platform;
        this.store = store;
        this.nms = nms;
        this.profiles = new ConcurrentHashMap<>(profiles);
    }

    public @Nullable PlayerSession find(UUID player) {
        return sessions.get(player);
    }

    public void forEach(java.util.function.Consumer<PlayerSession> action) { sessions.values().forEach(action); }

    public long activeBorders() {
        return sessions.values().stream().filter(session -> session.borders().active()).count();
    }

    /// 在线玩家总有会话；假人插件创建的玩家没有。
    public PlayerSession of(Player player) {
        PlayerSession session = sessions.get(player.getUniqueId());
        return session == null ? open(player) : session;
    }

    public boolean isBypassing(UUID player) {
        PlayerSession session = sessions.get(player);
        if (!platform.access().enabled() || session == null || !session.bypass.enabled()) { return false; }
        Player online = Bukkit.getPlayer(player);
        if (online == null) { return false; }
        if (Bukkit.isOwnedByCurrentRegion(online)) { verifyBypass(online, session); }
        return session.bypass();
    }

    public BypassState.@Nullable Grant bypassGrant(UUID player) {
        if (!isBypassing(player)) { return null; }
        var session = sessions.get(player);
        return session == null ? null : session.bypass.grant();
    }

    public boolean configure(Player player, String id, AccessSettings.Preset requested, int minutes, String scope) {
        var policy = platform.access();
        if (!policy.enabled() || !requested.scopes().contains(scope)) { return false; }
        try {
            if (!policy.resolve(id).equals(requested)) { return false; }
        } catch (IllegalArgumentException removed) { return false; }
        var categories = requested.categories();
        if (categories.isEmpty() || !AccessSettings.CATEGORIES.containsAll(categories) || minutes < 1 || minutes > policy.maximum()
                || !permitted(player, categories)) { return false; }
        var location = player.getLocation();
        Domain here = platform.snapshot().at(player.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        if (!Set.of("server", "world", "domain").contains(scope) || scope.equals("domain") && here == null
                || !scope.equals("server") && categories.stream().anyMatch(Set.of("economy", "limit", "protected-area")::contains)) { return false; }
        PlayerSession session = of(player);
        session.bypass.enable(new BypassState.Grant(categories, scope.equals("server") ? null : player.getWorld().getUID(),
                scope.equals("domain") ? here.id() : null, System.currentTimeMillis() + minutes * 60_000L,
                policy.presets().containsKey(id) ? requested.display().name() : null), System.nanoTime());
        auditBypass(session, "bypass.configure");
        platform.flight().refresh(session.player());
        return true;
    }

    private static boolean permitted(Player player, Set<String> categories) {
        return player.hasPermission(Permissions.ADMIN_BYPASS) || categories.stream()
                .allMatch(category -> player.hasPermission(Permissions.ADMIN_BYPASS + "." + category));
    }

    public boolean skips(UUID player, String category, UUID world, @Nullable Domain domain) {
        return skips(player, category, world, domain, true);
    }

    private boolean skips(UUID player, String category, UUID world, @Nullable Domain domain, boolean audit) {
        PlayerSession session = sessions.get(player);
        if (session == null || !isBypassing(player)) { return false; }
        var grant = session.bypass.grant();
        if (grant == null || !grant.covers(category, world, domain == null ? null : domain.id())) { return false; }
        if (audit && session.bypass.audit(category)) {
            platform.journal().record(player.toString(), "bypass.use." + category, world + "/" + (domain == null ? "-" : domain.id()));
        }
        return true;
    }

    public boolean bypass(UUID player, DomainSnapshot snapshot, UUID world, int east, int height, int south, int flag) {
        return bypass(player, snapshot, world, east, height, south, flag, true);
    }

    public boolean bypass(UUID player, DomainSnapshot snapshot, UUID world, int east, int height, int south, int flag, boolean audit) {
        PlayerSession session = sessions.get(player);
        if (session == null || !session.bypass.enabled() || snapshot.flags().spec(flag).grant()) { return false; }
        var key = snapshot.flags().key(flag);
        if (!key.namespace().equals(cn.chlchun.yiyundomain.api.flag.FlagKey.BUILTIN_NAMESPACE)) { return false; }
        String path = key.path();
        int separator = path.indexOf('.');
        String category = separator < 0 ? path : path.substring(0, separator);
        return skips(player, category, world, snapshot.at(world, east, height, south), audit);
    }

    public void disableBypass(Player player) {
        PlayerSession session = of(player);
        if (!session.bypass.enabled()) { return; }
        session.bypass.set(false, false, System.nanoTime());
        auditBypass(session, "bypass.off");
        platform.flight().refresh(session.player());
    }

    public boolean toggleBypass(Player player, String source) {
        PlayerSession session = of(player);
        boolean authorized = platform.access().enabled() && player.hasPermission(Permissions.ADMIN_BYPASS);
        if (authorized && !session.bypass.enabled()) { fullBypass(session); }
        else { session.bypass.set(false, false, System.nanoTime()); }
        auditBypass(session, authorized ? source : "bypass.revoked");
        platform.flight().refresh(session.player());
        return session.bypass();
    }

    private void fullBypass(PlayerSession session) {
        session.bypass.enable(new BypassState.Grant(AccessSettings.CATEGORIES, null, null,
                System.currentTimeMillis() + platform.access().minutes() * 60_000L), System.nanoTime());
    }

    private void verifyBypass(Player player, PlayerSession session) {
        if (!session.bypass.enabled()) { return; }
        var grant = session.bypass.grant();
        boolean authorized = platform.access().enabled() && grant != null && System.currentTimeMillis() < grant.until() && permitted(player, grant.categories());
        session.bypass.set(true, authorized, System.nanoTime());
        if (!authorized) {
            auditBypass(session, "bypass.revoked");
            platform.flight().refresh(session.player());
            platform.messages().send(player, "bypass.disabled");
        }
    }

    private void auditBypass(PlayerSession session, String source) {
        platform.journal().record(session.player().toString(), source, String.valueOf(session.bypass.grant()));
        platform.plugin().getSLF4JLogger().info("audit actor={} action={} enabled={}", session.player(), source, session.bypass.enabled());
    }

    /// 玩家最近一次在线的时刻；从来没有见过时为 `null`。
    public @Nullable Instant lastSeen(UUID player) {
        JdbcPlayerStore.Profile profile = profiles.get(player);
        return sessions.containsKey(player) || isElsewhere(player) ? Instant.now() : profile == null ? null : profile.lastSeen();
    }

    private boolean isElsewhere(UUID player) {
        ServerId server = elsewhere.get(player);
        return server != null && platform.network().isOnline(server);
    }

    /// 玩家上次在线时适用的限额档案；没有记录时为空。
    public @Nullable String tier(UUID player) {
        JdbcPlayerStore.Profile profile = profiles.get(player);
        return profile == null ? null : profile.tier();
    }

    /// 全部玩家资料，用于导出。
    public Map<UUID, JdbcPlayerStore.Profile> profiles() {
        return Collections.unmodifiableMap(profiles);
    }

    /// 从导出文件恢复玩家资料，已经知道的玩家不变。会读写数据库，不要在主线程或区域线程上调用。
    public void restore(Map<UUID, JdbcPlayerStore.Profile> players) throws StoreException {
        Map<UUID, JdbcPlayerStore.Profile> added = new HashMap<>(players);
        added.keySet().removeAll(profiles.keySet());
        store.adopt(added);
        added.forEach((id, profile) -> {
            profiles.putIfAbsent(id, profile);
            if (!platform.names().isKnown(id)) {
                platform.names().seen(id, profile.name());
                platform.maps().ownerChanged(id);
            }
        });
    }

    /// 玩家进入或离开了其他服务器。
    public void seenElsewhere(ServerId server, Message.PlayerSeen seen) {
        UUID id = seen.player();
        if (seen.online()) {
            elsewhere.put(id, server);
        } else {
            elsewhere.remove(id, server);
        }
        profiles.compute(id, (_, old) -> new JdbcPlayerStore.Profile(seen.name(), old != null && old.lastSeen().isAfter(seen.at())
                ? old.lastSeen() : seen.at(), seen.locale(), old == null ? Preferences.DEFAULT : old.preferences(), seen.tier()));
        boolean renamed = !seen.name().equals(platform.names().name(id));
        platform.names().seen(id, seen.name());
        if (renamed) { platform.maps().ownerChanged(id); }
    }

    /// 玩家在其他服务器上修改了个人设置。
    public void preferencesElsewhere(UUID id, Preferences changed) {
        profiles.computeIfPresent(id, (_, old) -> old.with(changed));
        PlayerSession session = sessions.get(id);
        if (session != null) {
            session.preferences(changed);
        }
    }

    public void preferences(Player player, Preferences changed) {
        UUID id = player.getUniqueId();
        of(player).preferences(changed);
        profiles.computeIfPresent(id, (_, old) -> old.with(changed));
        platform.network().broadcast(new Message.PreferencesChanged(id, changed));
        platform.schedulers().io("保存个人设置", () -> {
            synchronized (locks.computeIfAbsent(id, _ -> new Object())) {
                store.savePreferences(id, changed);
            }
        });
    }

    /// 修改领地时的操作者。绕过模式同时跳过权限和限额检查。
    public Actor actor(Player player) {
        Actor actor = Actor.player(player.getUniqueId(), player.getName()).withScope(Permissions.scope(platform, player));
        if (!isBypassing(player.getUniqueId())) { return actor; }
        var grant = of(player).bypass.grant();
        if (grant == null) { return actor; }
        Set<String> categories = grant.categories();
        if (grant.world() != null) {
            categories = !categories.contains("management") ? Set.of() : Set.of("management@" +
                    (grant.domain() == null ? grant.world() : grant.domain()));
        }
        return actor.limited(categories, Math.min(grant.until(), System.currentTimeMillis() + 500));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onJoin(PlayerJoinEvent event) {
        open(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    void onQuit(PlayerQuitEvent event) {
        PlayerSession session = find(event.getPlayer().getUniqueId());
        if (session != null) { platform.flight().release(event.getPlayer(), session, true); }
        close(event.getPlayer().getUniqueId());
    }

    public void adopt(List<ForeignData.ForeignPlayer> players) throws StoreException {
        Map<UUID, JdbcPlayerStore.Profile> added = new HashMap<>();
        Instant now = Instant.now();
        for (ForeignData.ForeignPlayer player : players) {
            if (!profiles.containsKey(player.id()) && !player.name().isBlank() && player.name().length() <= 32) {
                added.put(player.id(), new JdbcPlayerStore.Profile(player.name(), now, "", Preferences.DEFAULT, null));
            }
        }
        restore(added);
    }

    /// 一组只给这名玩家看的图形。
    public Overlay overlay(Player player) {
        return nms == null ? new ParticleOverlay(player) : nms.overlay(player);
    }

    public PlayerSession open(Player player) {
        UUID id = player.getUniqueId();
        PlayerSession active = sessions.get(id);
        if (active != null) { return active; }
        Overlay overlay = overlay(player);
        Overlay signs = overlay(player);
        boolean bypass = platform.access().enabled() && platform.access().onLogin()
                && player.hasPermission(Permissions.ADMIN_BYPASS);
        String name = player.getName();
        String full = player.locale().toString();
        String locale = full.length() > 16 ? full.substring(0, 16) : full;
        String tier = platform.tier(player).name();
        Instant now = Instant.now();
        JdbcPlayerStore.Profile known = profiles.get(id);
        Preferences preferences = known == null ? Preferences.DEFAULT : known.preferences();
        profiles.put(id, new JdbcPlayerStore.Profile(name, now, locale, preferences, tier));
        elsewhere.remove(id);
        platform.network().broadcast(new Message.PlayerSeen(id, name, locale, tier, now, true));
        PlayerSession session = new PlayerSession(id, overlay, signs, preferences, false);
        if (bypass) { fullBypass(session); }
        overlay.monitor(platform.borders().stats());
        if (overlay instanceof ParticleOverlay fallback) {
            fallback.bind(session.borders(), () -> platform.settings().borders().fallback().particles());
        }
        sessions.put(id, session);
        sample(player);
        if (bypass) { auditBypass(session, "bypass.login"); }
        boolean renamed = !name.equals(platform.names().name(id));
        platform.names().seen(id, name);
        if (renamed) { platform.maps().ownerChanged(id); }
        ServerId server = platform.settings().server();
        platform.schedulers().io("读取玩家资料", () -> {
            List<Draft> drafts;
            synchronized (locks.computeIfAbsent(id, _ -> new Object())) {
                store.seen(id, name, locale, tier, now);
                drafts = store.drafts(id, server);
            }
            platform.schedulers().entity(player, () -> {
                session.draftsLoaded(drafts);
                platform.editor().restore(player, session, drafts);
            });
        });
        platform.schedulers().repeat(player, EDITOR_TICKS, () -> {
            if (sessions.get(id) == session) {
                verifyBypass(player, session);
                platform.flight().tick(player, session, EDITOR_TICKS);
                platform.editor().tick(player, session);
            }
        });
        platform.schedulers().repeat(player, SIGN_TICKS, () -> {
            if (sessions.get(id) == session) {
                if (session.bypass.expiring(System.currentTimeMillis())) { platform.messages().send(player, "bypass.expiring"); }
                sample(player);
                String activeTier = platform.tier(player).name();
                if (!activeTier.equals(tier(id))) {
                    Instant changed = Instant.now();
                    profiles.computeIfPresent(id, (_, old) -> new JdbcPlayerStore.Profile(old.name(), changed,
                            old.locale(), old.preferences(), activeTier));
                    platform.network().broadcast(new Message.PlayerSeen(id, name, locale, activeTier, changed, true));
                    platform.schedulers().io("保存限额档案", () -> {
                        synchronized (locks.computeIfAbsent(id, _ -> new Object())) {
                            store.seen(id, name, locale, tier(id), changed);
                        }
                    });
                }
                var location = player.getLocation();
                var previous = session.currentDomain();
                platform.guard().verify(player, location);
                platform.greeter().arrived(player, session, location);
                platform.signs().refresh(player, session, previous == session.currentDomain() ? location : player.getLocation());
                platform.extensions().visuals().refresh(player);
                platform.ui().tick(player);
            }
        });
        // 定时保存，防止服务器崩溃时丢失。
        platform.schedulers().repeat(player, DRAFT_SAVE_TICKS, () -> {
            if (sessions.get(id) == session) {
                save(id, session);
            }
        });
        var joined = player.getLocation();
        session.placeholders().update(joined, player.locale());
        Domain here = session.cursor().at(platform.snapshot(), joined.getWorld().getUID(), joined.getBlockX(), joined.getBlockY(), joined.getBlockZ());
        session.currentDomain(here == null ? null : here.id());
        platform.extensions().events().presence(id, PresenceCause.JOIN, null, session.currentDomain());
        platform.flight().refresh(id);
        return session;
    }

    private void sample(Player player) {
        var flags = platform.snapshot().flags();
        flags.identities().publish(player.getUniqueId(), platform.access().sample(player));
    }

    private void close(UUID player) {
        platform.snapshot().flags().identities().remove(player);
        PlayerSession session = sessions.remove(player);
        if (session != null) {
            platform.extensions().events().presence(player, PresenceCause.QUIT, session.currentDomain(), null);
            platform.editor().abandon(session);
            JdbcPlayerStore.Profile profile = profiles.computeIfPresent(player, (_, old) -> old.seen(Instant.now()));
            if (profile != null) {
                platform.network().broadcast(new Message.PlayerSeen(player, profile.name(), profile.locale(), profile.tier(),
                        profile.lastSeen(), false));
            }
            save(player, session);
        }
    }

    private void save(UUID player, PlayerSession session) {
        List<Draft> drafts = session.draftsLoaded() ? session.takeUnsavedDrafts() : null;
        if (drafts == null) {
            return;
        }
        ServerId server = platform.settings().server();
        platform.schedulers().io("保存草稿", () -> {
            synchronized (locks.computeIfAbsent(player, _ -> new Object())) {
                store.replaceDrafts(player, server, drafts, Instant.now());
            }
        });
    }

    /// 关服时保存所有人的草稿。这时区域已经停止运行，不会有并发修改。
    public void closeAll() {
        sessions.keySet().forEach(this::close);
    }
}
