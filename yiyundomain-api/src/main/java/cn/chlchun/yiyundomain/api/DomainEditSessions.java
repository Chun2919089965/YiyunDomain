/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/// 让玩家在世界里调整范围。
///
/// 可以在任何线程上调用；正常完成时在玩家线程回调，离线或取消时可能从其他线程通知空值。
public interface DomainEditSessions {

    /// 编辑一块已有的领地。玩家提交并成功保存后，回调得到新的范围；取消、下线或开始编辑别的东西时得到空值。
    ///
    /// 玩家没有权限、领地不能修改或不在本服时，像玩家自己操作一样提示原因，回调立即得到空值。
    void open(UUID player, DomainId domain, Consumer<Optional<Cuboid>> done);

    /// 调整一个还不是领地的范围。玩家确认后回调得到最终范围，本体不会创建领地，由调用方决定做什么。
    ///
    /// @param draft 初始范围，在玩家当前的世界里
    void openDraft(UUID player, Cuboid draft, Consumer<Optional<Cuboid>> done);

    /// 调整指定编号的区域。确认后仅返回候选范围，不修改领地；调用方须单独提交并处理版本冲突。
    ///
    /// @param region 区域编号，不是区域列表的下标
    /// @param done 确认时返回候选范围；无法开始、取消或下线时返回空值
    void openRegionDraft(UUID player, DomainId domain, int region, Consumer<Optional<Cuboid>> done);
}
