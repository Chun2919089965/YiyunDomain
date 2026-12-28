package cn.chlchun.yiyundomain.paper;

import java.util.function.Consumer;
import java.util.function.IntFunction;
import org.bstats.bukkit.Metrics;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;

final class PluginMetrics implements AutoCloseable {
    private static final int PLUGIN_ID = 36345;

    private final IntFunction<Runnable> start;
    private final Consumer<Throwable> onFailure;
    private @Nullable Runnable shutdown;
    private boolean closed;

    PluginMetrics(Plugin plugin) {
        this(id -> new Metrics(plugin, id)::shutdown,
                failure -> plugin.getSLF4JLogger().warn("无法切换 bStats 使用统计，领地功能不受影响", failure));
    }

    PluginMetrics(IntFunction<Runnable> start, Consumer<Throwable> onFailure) {
        this.start = start;
        this.onFailure = onFailure;
    }

    void configure(boolean enabled) {
        if (closed) { return; }
        try {
            if (enabled && shutdown == null) {
                shutdown = start.apply(PLUGIN_ID);
            } else if (!enabled && shutdown != null) {
                shutdown.run();
                shutdown = null;
            }
        } catch (RuntimeException | LinkageError failure) {
            onFailure.accept(failure);
        }
    }

    @Override
    public void close() {
        configure(false);
        closed = true;
    }
}
