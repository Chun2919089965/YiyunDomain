/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import cn.chlchun.yiyundomain.core.flag.FlagRegistry;
import cn.chlchun.yiyundomain.core.service.DomainStore.StoreException;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import java.io.IOException;
import net.kyori.adventure.text.Component;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;

/// Paper/Folia 入口，只负责启动和停止组装根。
public final class YiyunDomainPlugin extends JavaPlugin implements Listener {

    private final FlagRegistry flags;
    private volatile @Nullable YiyunDomainPlatform platform;

    YiyunDomainPlugin(FlagRegistry flags) {
        this.flags = flags;
    }

    /// 启动完成之后才不为空。
    @Nullable YiyunDomainPlatform platform() {
        return platform;
    }

    @Override
    public void onEnable() {
        long started = System.nanoTime();
        getServer().getPluginManager().registerEvents(this, this);
        YiyunDomainPlatform created = null;
        try {
            cn.chlchun.yiyundomain.paper.config.DataLayout.prepare(getDataPath(), getClass().getClassLoader());
            created = YiyunDomainPlatform.create(this, flags);
            created.start(started);
            platform = created;
        } catch (ConfigException | IOException | StoreException | RuntimeException e) {
            getSLF4JLogger().error("领地初始化失败，已拒绝新登录。修复错误后完整重启服务器。{}", e.getMessage(), e);
            if (created != null) {
                org.bukkit.event.HandlerList.unregisterAll((org.bukkit.plugin.Plugin) this);
                getServer().getPluginManager().registerEvents(this, this);
                created.stop();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void gate(AsyncPlayerPreLoginEvent event) {
        var running = platform;
        if (running == null || running.settings().advanced().monitoring().blockReadOnlyLogin() && running.writer().settlementPaused()) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    Component.text("领地保护未就绪，请稍后重试 / Land protection is unavailable"));
        }
    }

    @Override
    public void onDisable() {
        YiyunDomainPlatform running = platform;
        platform = null;
        if (running != null) {
            running.stop();
        }
    }
}
