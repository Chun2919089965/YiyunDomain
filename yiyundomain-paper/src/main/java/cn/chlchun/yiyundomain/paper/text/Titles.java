/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.text;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.session.PlayerNames;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import org.jspecify.annotations.Nullable;

/// 在世界里怎么称呼一块领地。
///
/// 主人起过名字的用那个名字；没起过的只有自动生成的 `Steve_1`，写成"Steve 的领地"。
/// 列表和命令仍然用原来的名字，那里要分得清是哪一块，见 [Texts#domain(Domain)]。
public record Titles(DomainSnapshot snapshot, PlayerNames names) {

    private static final Pattern NUMBERED = Pattern.compile("(.+)_\\d+");

    /// 没有被占用的默认名称，例如 `Steve_1`；子领地是 `Steve_1_1`。
    ///
    /// @param base 圈地的玩家或者上级领地的名称
    public static String suggest(DomainSnapshot snapshot, String base) {
        for (int i = 1; ; i++) {
            String name = base + "_" + i;
            if (snapshot.byName(name).isEmpty()) {
                return name;
            }
        }
    }

    /// 主人有没有起过名字。领地转手以后，名称里还是以前那位主人，也不算。
    public boolean isNamed(Domain domain) {
        if (domain.displayName() != null) {
            return true;
        }
        Domain parent = parent(domain);
        // 玩家自己的名字也可能以数字结尾，例如 `Bob_2` 的 `Bob_2_1`，所以一段一段地去掉。
        for (Matcher matcher = NUMBERED.matcher(domain.name()); matcher.matches(); matcher = NUMBERED.matcher(matcher.group(1))) {
            String base = matcher.group(1);
            if (names.find(base) != null || parent != null && parent.name().equals(base)) {
                return false;
            }
        }
        return true;
    }

    /// 单独出现时的称呼，看得出是谁的。
    public Component of(Domain domain) {
        return isNamed(domain) ? Texts.domain(domain)
                : text(domain.isTopLevel() ? "title.of" : "title.sub.of", arg("owner", names.name(domain.owner())));
    }

    /// 上级领地；顶层领地为空。
    public @Nullable Domain parent(Domain domain) {
        return domain.parentId() == null ? null : snapshot.domain(domain.parentId());
    }
}
