/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api.paper;

import cn.chlchun.yiyundomain.api.YiyunDomainApi;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;

/// 获取 [YiyunDomainApi] 的便捷入口。
public final class YiyunDomain {

    private YiyunDomain() {
    }

    /// 服务尚未注册时返回空。可选依赖仍需先确保当前插件能加载 API 类。
    public static Optional<YiyunDomainApi> find() {
        return Optional.ofNullable(Bukkit.getServicesManager().load(YiyunDomainApi.class));
    }

    /// 获取带插件生命周期与 Bukkit 对象重载的服务。
    /// @throws IllegalStateException 本体尚未启用
    public static PaperApi paper() { return (PaperApi) api(); }

    /// 在接入插件的 `onLoad` 中声明权限。注册本身不会拦截自定义行为。
    /// @throws IllegalStateException 服务已注册或接入插件已经启用
    /// @throws IllegalArgumentException 使用保留命名空间或重复的键
    public static synchronized void registerFlag(Plugin plugin, FlagSpec spec) {
        if (find().isPresent() || plugin.isEnabled()) {
            throw new IllegalStateException("请在附属的 onLoad 阶段注册权限");
        }
        if (spec.key().namespace().equals(FlagKey.BUILTIN_NAMESPACE) || spec.key().namespace().equals("custom")
                || spec.key().namespace().equals("menu") || !spec.key().namespace().matches("[a-z0-9_-][a-z0-9_.-]*[a-z0-9_-]|[a-z0-9_-]")) {
            throw new IllegalArgumentException("无效或保留的权限命名空间");
        }
        var services = Bukkit.getServicesManager();
        if (services.getRegistrations(FlagSpec.class).stream().anyMatch(entry -> entry.getProvider().key().equals(spec.key()))) {
            throw new IllegalArgumentException("重复的附属权限: " + spec.key());
        }
        services.register(FlagSpec.class, spec, plugin, ServicePriority.Normal);
    }

    /// 本体在启用时注册。附属在 `paper-plugin.yml` 里声明依赖后，`onEnable` 中就可以调用。
    ///
    /// @throws IllegalStateException 本体没有启用
    public static YiyunDomainApi api() {
        YiyunDomainApi api = Bukkit.getServicesManager().load(YiyunDomainApi.class);
        if (api == null) {
            throw new IllegalStateException("YiyunDomain 没有启用");
        }
        return api;
    }
}
