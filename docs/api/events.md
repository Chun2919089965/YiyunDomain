# 事件、审计与成就

[API 目录](../API.md) · [接入教程](getting-started.md) · [生命周期与线程](extensions.md)

## 实时进出通知

取得 `presence` 能力后使用 `scope.onPresence(handler)`，或用 `api.presence().onPresence(handler)`（等价于 `api.events().onPresence(handler)`） 并自行关闭返回的注册。通知包含 `player()`、执行节点 `server()`、通知时间 `at()`、`cause()` 和前后最深层领地 ID `previous()`、`current()`。`JOIN` 对应会话建立时已经在领地内，`CHANGE` 对应所在领地变化，`QUIT` 对应会话在领地内结束。荒野一侧为空，前后相同不发；父子切换只发一次，按需查询祖先。

这是本服实时通知，不回放、不跨节点广播、不保证异常退出时成对送达。附属晚注册不会收到在线玩家的补发，跨服需自行按节点区分。与 `onDomainChange` 同时监听会重复看到移动。回调线程不固定，不访问 Bukkit 世界、不阻塞；如需持久化，由附属负责有界排队、告知玩家、访问控制和过期清理。本体不提供访问历史。见[示例](../examples/ProtectionHooks.java)。

## 提交事件和历史

`scope.onCommit`、`api.events().onCommit` 或 Bukkit 的 `DomainCommittedEvent` 提供一次成功提交的整体视图。只在实际提交的节点通知；远端同步的 `RemoteDomainChangedEvent` 不再重复投递这笔业务。提交前的 `DomainCreatingEvent`、`DomainResizingEvent` 等可用于否决或调整，提交后的 `DomainCreatedEvent`、`DomainResizedEvent`、`DomainDeletedEvent` 等只用于观察。

- `context()` 提供 `operationId`、`actor`、操作名 `action`、执行服 `serverId`、来源服 `origin`、模式 `mode`、时间 `timestamp` 和来源类型 `source`。`isRemote()` 表示跨服发起，和管理员、插件、系统等身份是不同维度。前后事件可按操作 ID 关联；一次提交能产生多个事件，不要把汇总和明细重复计数。
- 仅修改或清除区域名时，`context().action()` 为 `region.rename`，使用 `DomainModifyingEvent` / `DomainModifiedEvent`，不触发扩缩计价事件。可从 `revision.regionChanges()` 读取同一编号的前后名称。更改领地本身的名称仍是 `rename`。
- `subject()` 是直接目标，`revisions()` 可能涉及多块领地，也可能为空。创建时没有 `previous`，删除时没有 `current`。`revision.members()` 是生效成员差异，租约切换也可能改变成员；`flags()` 是已有领地的访客、环境、个人显式设置差异，不代表最终权限变化。创建和删除不逐条展开权限。
- 只关心单项时可监听 `DomainMemberChangedEvent`（加入、移除、身份变化，可判断是否主动离开）、`DomainFlagChangedEvent`、`DomainRoleChangedEvent`。`operation.roleOwners()` 和 `roles()` 分别列出涉及的身份本主人和身份差异。`requests()` 包括本次写入的申请或邀请；`RequestCreatingEvent`、`RequestSubmittedEvent` 和 `RequestResolvedEvent` 均可通过 `request().id()` 关联，`request().status()` 区分同意、拒绝、撤回和过期。
- 交易与租赁有 `SaleCompletedEvent`、`RentalStartedEvent`、`RentalEndedEvent` 等。用 `context().action()` 进一步区分原因，例如 `rent.expire` 表示租期到期。`payments()` 或 `DomainPaymentEvent` 按提交内的 `index` 区分收支，含用途、付款人、收款人、金额、手续费、扣费后净额及是否允许垫付。付款人或收款人为空表示该方是服务器。`refund()` 标记退款。明细表示领地提交的收支安排，**不是外部经济插件的到账回执**；原价和优惠信息请使用报价接口。

`history().recent(id, limit)` 异步读取指定领地最近 1–100 条历史，含变更主题及可回退标志。只需审计元信息时，`history().query` 可组合筛选，复用已有历史表，不加载变更正文。例如查询某玩家在指定时段发起的创建：

```java
var query = new DomainHistory.Query(null, playerId, "create", null, from, until, 0, 50);
api.history().query(query).thenAccept(rows -> {
    for (var row : rows) {
        showResult(row.domain(), row.timestamp(), row.origin());
    }
});
```

参数依次为领地 ID、操作者 UUID、操作名、来源服、起止时间、偏移量和页大小。前六项传 `null` 表示不限制；时间按毫秒处理，区间为 `[from, until)`，偏移从 0 开始，每页 1–100 条，新的在前。操作者未必是领主，历史行 `id()` 也不是实时 `operationId()`。历史会被清理，深分页或宽泛筛选可能扫描大量记录；不要逐 tick 查询或依赖它实现永久成就。

## 首次成功圈地

本体通知“玩家本人成功创建了一块领地”，**是否首次由图鉴插件判断**。本体不为附属维护玩家成就档案、累计次数、峰值或排行榜。只关心圈地时，直接订阅创建事件，不必扫描每次提交：

```java
scope.onPersonalCreation(creation -> {
    var domain = creation.domain();
    unlockOnce(domain.owner(), "first_claim", creation.context().timestamp());
});
```

已有 Bukkit 监听框架时，也可以改用下面的方式。两种方式选一种即可：

```java
@EventHandler
public void onCreated(DomainCreatedEvent event) {
    if (event.isPersonalCreation()) {
        unlockOnce(event.domain().owner(), "first_claim", event.context().timestamp());
    }
}
```

- 本人创建要求操作为 `create` 或 `create.floors`，发起者是未旁路的普通玩家，且玩家 UUID 与领主一致。管理旁路、给别人代建、导入、购买、过户、恢复和远端快照复制不算。默认包含子领地；仅限顶级时再判断 `domain.isTopLevel()`。批量楼层共用一个 `operationId`，每个子领地各产生一条创建通知。按层幂等时同时使用领地 ID。
- `scope.onCreation` 和 `DomainCreatedEvent` 关注所有新增记录，包括导入。`isNormalCreation()` 只检查操作类型，`isCreatedByOwner()` 只比较身份，均不能单独代替 `isPersonalCreation()`。圈地确认和可取消的 `DomainCreatingEvent` 都不是提交成功，不能在此发奖。
- 每次符合条件的创建都会通知。`unlockOnce` 应快速投递到附属自己的任务队列，对 `(玩家 UUID, 成就 ID)` 做原子唯一写入，只有首次写入才解锁。删地再建、跨服或重启后沿用同一解锁记录。需要可靠发奖时，在同一事务记录待发奖励并幂等重试。`operationId` 只能关联同一次操作，不能作为终身成就的唯一键。
- 事件不持久化、不离线排队、不重放。没有此前的解锁记录时，只能确认**接入后首次观察到**，不能从当前领地数量或有限的审计记录证明玩家历史上的第一次。需要补发的附属应自备可靠历史来源。群组服请覆盖实际执行操作的子服，并共用解锁记录；玩家不一定在该节点在线。
