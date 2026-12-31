/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.session;

import cn.chlchun.yiyundomain.paper.flight.FlightSession;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Draft;
import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.paper.editor.EditorState;
import cn.chlchun.yiyundomain.paper.border.BorderCues;
import cn.chlchun.yiyundomain.paper.presence.Signs;
import cn.chlchun.yiyundomain.paper.placeholder.PlaceholderView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 一个在线玩家的状态。除了注明的字段，只在玩家所在的线程上读写。
public final class PlayerSession {

    private final UUID player;
    private final Overlay overlay;
    private final Overlay signs;
    private Signs.@Nullable Frame signFrame;
    private final EditorState editor = new EditorState();
    private final BorderCues borders = new BorderCues();
    private final DomainSnapshot.Cursor cursor = new DomainSnapshot.Cursor();
    private final FlightSession flight = new FlightSession();
    private final PlaceholderView placeholders = new PlaceholderView();

    public PlaceholderView placeholders() { return placeholders; }

    public FlightSession flight() { return flight; }

    private final Map<String, Long> cooldowns = new HashMap<>();
    private final java.util.Set<String> adminQueries = new java.util.HashSet<>();

    public boolean beginAdminQuery(String key) { return adminQueries.add(key); }
    public void endAdminQuery(String key) { adminQueries.remove(key); }

    /// 保护检查可能在其他区域的线程上读取它（例如这名玩家射出的箭命中远处）。
    final BypassState bypass = new BypassState();
    private final java.util.Deque<Denial> denials = new java.util.ArrayDeque<>();

    public record Denial(long time, String world, int east, int height, int south, String domain, String key,
                         String reason, boolean observed, String action) {}

    public synchronized void lastDenial(Denial denial) {
        if (denials.size() == 16) { denials.removeLast(); }
        denials.addFirst(denial);
    }
    public synchronized List<Denial> denials() { return List.copyOf(denials); }
    public synchronized @Nullable Denial lastDenial() { return denials.peekFirst(); }
    private @Nullable DomainId currentDomain;
    /// 数据库里的草稿读回来之前下线，不能用空内容覆盖它们。
    private boolean draftsLoaded;

    /// 上次写进数据库的草稿，没有变化时不重复写。
    private List<Draft> savedDrafts = List.of();

    /// 界面和进出提示都会读取，可能在其他线程上。
    private volatile Preferences preferences;
    private int teleport;

    PlayerSession(UUID player, Overlay overlay, Overlay signs, Preferences preferences, boolean bypass) {
        this.player = player;
        this.overlay = overlay;
        this.signs = signs;
        this.preferences = preferences;
        this.bypass.set(bypass, bypass, System.nanoTime());
    }

    public UUID player() {
        return player;
    }

    public DomainSnapshot.Cursor cursor() {
        return cursor;
    }

    public Overlay overlay() {
        return overlay;
    }

    /// 出租、出售招牌。和线框分开，两者的刷新时机不同。
    public Overlay signs() {
        return signs;
    }

    public Signs.@Nullable Frame signFrame() {
        return signFrame;
    }

    public void signFrame(Signs.@Nullable Frame frame) {
        signFrame = frame;
    }

    public Preferences preferences() {
        return preferences;
    }

    void preferences(Preferences changed) {
        preferences = changed;
    }

    /// 当前这次传送等待的编号；编号变了说明已经取消或开始了新的一次。
    public int teleport() {
        return teleport;
    }

    public int nextTeleport() {
        return ++teleport;
    }

    public EditorState editor() {
        return editor;
    }

    /// 正在显示的边界。
    public BorderCues borders() {
        return borders;
    }

    public boolean bypass() {
        return bypass.valid(System.nanoTime());
    }

    public @Nullable DomainId currentDomain() {
        return currentDomain;
    }

    public void currentDomain(@Nullable DomainId domain) {
        currentDomain = domain;
    }

    boolean draftsLoaded() {
        return draftsLoaded;
    }

    void draftsLoaded(List<Draft> loaded) {
        draftsLoaded = true;
        savedDrafts = loaded;
    }

    /// 有变化时返回需要保存的草稿，并记为已保存。
    @Nullable List<Draft> takeUnsavedDrafts() {
        List<Draft> drafts = editor.drafts();
        if (Set.copyOf(drafts).equals(Set.copyOf(savedDrafts))) {
            return null;
        }
        savedDrafts = drafts;
        return drafts;
    }

    /// 离上次使用还差多少毫秒。
    public long remaining(String key, long intervalMillis) {
        Long last = cooldowns.get(key);
        return last == null ? 0 : Math.max(0, intervalMillis - (System.nanoTime() / 1_000_000 - last));
    }

    /// 同一个键在间隔内只有第一次返回 `true`。
    public boolean tryUse(String key, long intervalMillis) {
        long now = System.nanoTime() / 1_000_000;
        Long last = cooldowns.get(key);
        if (last != null && now - last < intervalMillis) {
            return false;
        }
        cooldowns.put(key, now);
        return true;
    }
}
