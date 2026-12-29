package cn.chlchun.yiyundomain.paper;

import cn.chlchun.yiyundomain.core.console.StartupBanner;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;

final class StartupLog {
    private StartupLog() { }

    static void report(YiyunDomainPlatform platform, List<String> hooks, boolean fallback, long millis) {
        var plugin = platform.plugin();
        var settings = platform.settings();
        var logging = settings.advanced().logging();
        var banner = new StartupBanner(logging.startup(), logging.ascii(), logging.colors(), settings.language(),
                plugin.getPluginMeta().getVersion(), plugin.getServer().getName() + " " + Bukkit.getMinecraftVersion());
        String database = switch (settings.storage().database().type()) {
            case SQLITE -> "SQLite";
            case MYSQL -> "MySQL";
            case MARIADB -> "MariaDB";
            case POSTGRESQL -> "PostgreSQL";
        };
        banner.data(platform.snapshot().size(), settings.tiers().size(), database);
        if (platform.network().isEnabled()) {
            String transport = switch (settings.network().transport()) {
                case REDIS -> "Redis";
                case PROXY -> "Velocity";
                case DATABASE -> banner.local("数据库轮询", "Database polling");
            };
            banner.row(banner.local("跨服", "Network"), settings.server().value() + "  ·  " + transport);
        }
        banner.integrations(hooks);
        if (logging.startup() == StartupBanner.Mode.DETAILED) {
            banner.row(banner.local("档案", "Profiles"), String.join(", ", settings.tiers().stream().map(tier -> tier.name()).toList()));
            banner.row(banner.local("权限", "Flags"), String.valueOf(settings.flags().keys().size()));
        }
        boolean warning = protection(banner, settings.advanced().protection().observeOnly(),
                platform.writer().settlementPaused(), fallback, millis);
        var logger = plugin.getSLF4JLogger();
        banner.write(warning ? logger::warn : logger::info, parts -> {
            var message = Component.text();
            parts.forEach(part -> message.append(Component.text(part.text(), TextColor.color(part.rgb()))));
            if (warning) { plugin.getComponentLogger().warn(message.build()); }
            else { plugin.getComponentLogger().info(message.build()); }
        });
    }

    static boolean protection(StartupBanner banner, boolean observeOnly, boolean paused, boolean fallback, long millis) {
        String status = observeOnly ? banner.local("仅观察模式，不拦截任何行为", "Observe only: protection is not enforced")
                : banner.local("领地保护已启用", "Protection enabled");
        if (paused) { status += banner.local("，领地修改已暂停", "; changes paused"); }
        if (fallback) { status += banner.local("，部分配置已回退", "; configuration fallback active"); }
        boolean warning = observeOnly || paused || fallback;
        banner.finish(status, warning ? StartupBanner.Status.WARNING : StartupBanner.Status.READY, millis);
        return warning;
    }
}
