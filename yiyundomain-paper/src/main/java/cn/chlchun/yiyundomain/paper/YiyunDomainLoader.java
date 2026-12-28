/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import cn.chlchun.yiyundomain.storage.Dialect;
import cn.chlchun.yiyundomain.storage.library.LibraryLoader;
import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.JarLibrary;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/// 下载并校验当前配置需要的第三方库，加入插件类路径。
///
/// 它在引导阶段之前执行，这时任何第三方库都还不可用，也不能假设服务端带着 Configurate。
public final class YiyunDomainLoader implements PluginLoader {

    /// 服务端存放依赖的目录，Paper 替其他插件下载的依赖也在这里。
    private static final Path LIBRARIES = Path.of("libraries");
    private static final String CONFIGURATE = "org.spongepowered.configurate.yaml.YamlConfigurationLoader";

    @Override
    public void classloader(PluginClasspathBuilder builder) {
        Path directory = builder.getContext().getDataDirectory();
        ClassLoader resources = getClass().getClassLoader();
        try {
            StartupConfig config = StartupConfig.read(directory, resources);
            Dialect dialect = config.dialect();
            List<String> sets = new ArrayList<>(List.of("common", dialect.librarySet()));
            if (!isPresent(CONFIGURATE, resources)) {
                sets.add("configurate");
            }
            new LibraryLoader(resources, LIBRARIES, config.repositories(),
                    message -> builder.getContext().getLogger().info(message))
                    .load(sets).forEach(file -> builder.addLibrary(new JarLibrary(file)));
        } catch (IOException e) {
            throw new IllegalStateException("YiyunDomain 无法准备依赖: " + e.getMessage(), e);
        }
    }

    private static boolean isPresent(String type, ClassLoader loader) {
        try {
            Class.forName(type, false, loader);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
