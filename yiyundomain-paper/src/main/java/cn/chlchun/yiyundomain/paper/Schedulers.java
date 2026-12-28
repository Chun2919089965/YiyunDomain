/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.slf4j.Logger;

/// 调度器门面。Paper 与 Folia 使用同一套代码。
public final class Schedulers {

    private final Plugin plugin;
    private final Logger logger;
    private final ExecutorService io = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("YiyunDomain-IO-", 0).factory());

    Schedulers(Plugin plugin) {
        this.plugin = plugin;
        this.logger = plugin.getSLF4JLogger();
    }

    /// 在实体所在的线程上执行；实体已经不在时丢弃。
    public void entity(Entity entity, Runnable task) {
        entity.getScheduler().run(plugin, _ -> task.run(), null);
    }

    /// @param retired 实体在执行之前就移除了（例如玩家下线）时改为执行它，不在实体的线程上
    public void entity(Entity entity, Runnable task, Runnable retired) {
        if (entity.getScheduler().run(plugin, _ -> task.run(), retired) == null) {
            retired.run();
        }
    }

    public void entityLater(Entity entity, int ticks, Runnable task) {
        entity.getScheduler().runDelayed(plugin, _ -> task.run(), null, ticks);
    }

    public void entityLater(Entity entity, int ticks, Runnable task, Runnable retired) {
        if (entity.getScheduler().runDelayed(plugin, _ -> task.run(), retired, ticks) == null) {
            retired.run();
        }
    }

    /// 在实体所在的线程上按固定间隔执行，实体移除后自动停止。
    public void repeat(Entity entity, int ticks, Runnable task) {
        entity.getScheduler().runAtFixedRate(plugin, _ -> task.run(), null, ticks, ticks);
    }

    public void region(Location location, Runnable task) {
        plugin.getServer().getRegionScheduler().execute(plugin, location, task);
    }

    public ScheduledTask asyncRepeat(Duration interval, Runnable task) {
        return plugin.getServer().getAsyncScheduler().runAtFixedRate(plugin, _ -> task.run(), interval.toMillis(),
                interval.toMillis(), TimeUnit.MILLISECONDS);
    }

    public void asyncLater(Duration delay, Runnable task) {
        plugin.getServer().getAsyncScheduler().runDelayed(plugin, _ -> task.run(), delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    /// 数据库等阻塞操作，每个任务一条虚拟线程。
    public void io(String what, IoTask task) {
        try {
            io.execute(() -> {
                try {
                    task.run();
                } catch (Exception e) {
                    logger.error("{}失败", what, e);
                }
            });
        } catch (RejectedExecutionException _) {
            logger.warn("正在关闭，忽略: {}", what);
        }
    }

    @FunctionalInterface
    public interface IoTask {
        void run() throws Exception;
    }

    public void executeIo(Runnable task) {
        io.execute(task);
    }

    public <T> java.util.concurrent.CompletionStage<T> query(java.util.concurrent.Callable<T> task) {
        var future = new java.util.concurrent.CompletableFuture<T>();
        try {
            io.execute(() -> {
                try {
                    future.complete(task.call());
                } catch (Exception failure) {
                    future.completeExceptionally(failure);
                }
            });
        } catch (RejectedExecutionException failure) {
            future.completeExceptionally(failure);
        }
        return future.minimalCompletionStage();
    }

    /// 等待已经提交的 IO 任务执行完。
    void stop(Duration timeout) {
        io.shutdown();
        try {
            if (!io.awaitTermination(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                logger.warn("关闭时还有 IO 任务没有完成");
            }
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
    }
}
