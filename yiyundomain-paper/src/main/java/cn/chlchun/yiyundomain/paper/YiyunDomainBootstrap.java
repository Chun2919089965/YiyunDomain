/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.core.flag.FlagRegistry;
import cn.chlchun.yiyundomain.paper.command.DomainCommands;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.bootstrap.PluginProviderContext;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.util.List;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;

/// 引导阶段：打开 flag 注册窗口，注册命令。
public final class YiyunDomainBootstrap implements PluginBootstrap {

    private final FlagRegistry flags = new FlagRegistry();
    private @Nullable YiyunDomainPlugin plugin;

    @Override
    public void bootstrap(BootstrapContext context) {
        BuiltinFlags.registerAll(flags);
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> event.registrar()
                .register(new DomainCommands(() -> plugin == null ? null : plugin.platform()).build(),
                        "YiyunDomain 领地命令", List.of("yiyundomain")));
    }

    @Override
    public JavaPlugin createPlugin(PluginProviderContext context) {
        plugin = new YiyunDomainPlugin(flags);
        return plugin;
    }
}
