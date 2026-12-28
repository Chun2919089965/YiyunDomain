/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.config;

import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import java.util.List;
import java.util.Map;


/// 不需要服务器就能读取的那部分配置，供其他包的测试使用。
public record ConfigSample(FlagTable flags, ConfigFiles files, Map<String, WorldConfig.Source> worlds, List<Tier> tiers) {

    public static ConfigSample load(ConfigFiles files, FlagTable flags) throws ConfigException {
        var worlds = WorldConfig.sources(files);
        return new ConfigSample(flags, files, worlds, Limits.load(files, worlds));
    }

    public RuleSet wilderness(String world) throws ConfigException {
        WorldConfig defaults = worlds.get("").load(files, flags, null);
        return flags.expand((worlds.containsKey(world) ? worlds.get(world).load(files, flags, defaults) : defaults).wilderness());
    }
}
