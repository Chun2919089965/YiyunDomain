/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
/// 领地的事件。
///
/// 除了 [PlayerEnterDomainEvent] 和 [PlayerLeaveDomainEvent]，所有事件都在本插件的写线程上触发（异步事件），
/// 期间其他修改都在等待：监听器必须很快返回，不能访问世界和实体，也不能等待另一次领地修改完成。
/// 需要访问世界时，用 Paper 的区域或实体调度器切换线程。
///
/// 没有监听器时不产生任何开销。修改其他服务器上的领地时，修改前后的事件在归属服触发，
/// 其他服只有 [RemoteDomainChangedEvent]。
@NullMarked
package cn.chlchun.yiyundomain.api.paper.event;

import org.jspecify.annotations.NullMarked;
