# 创建、编辑与多区域

[API 目录](../API.md) · [接入教程](getting-started.md) · [生命周期与线程](extensions.md)

## 编辑领地

`api.planner().isFlatWorld(worldId)` 表示当前新建策略。`DomainShape.flat(minX, minZ, maxX, maxZ)` 显式声明平面；`DomainShape.of(bounds)` 或 `CreateRequest` 的 `Cuboid` 构造器可在平面父级内创建有界楼层。`FLAT` 顶层预检会把输入规范成平面；`CUBOID` 顶层不接受平面。用 `ShapePreview.shape()` 读取实际形状，`Preview.flat()` 和 `Fit.shape()` 也提供维度。提交时不要把平面形状转回 `Cuboid`，否则会丢失平面子领地语义。

```java
var plot = DomainShape.flat(10, 20, 29, 39);
var preview = api.planner().preflight(playerId, worldId, plot);
if (preview.isAllowed()) {
    scope.editor().create(actor, new DomainEditor.CreateRequest("garden", playerId, worldId, preview.shape()));
}
```

`flat()` 为真时，`bounds()`、`envelope()` 和区域 Y 仅供显示，`volume()` 是这些有限展示盒的体积；`protectedVolume()` 为空表示保护没有有限体积。用 `footprintArea()` 取占地。`asFlat(bottom, top)` 和 `bounded(bottom, top)` 返回新草稿，已创建领地不能通过扩缩切换维度。平面形状的加减、拼接、相交与包含均按投影，不能沿 Y 切分。

先用 `planner().preflight(owner, world, bounds)` 或 `planner().preflight(owner, world, shape)` 查询价格、重叠、间距和其他失败原因；预检不含名称校验，不预留余额或地块。`fit` 向指定期望边界寻找可行范围，中心必须在框内。真正提交时会按当前规则重新校验。

```java
DomainActor actor = DomainActor.player(playerId, playerName);
var request = new DomainEditor.CreateRequest("home", playerId, worldId, bounds);
scope.editor().create(actor, request).whenComplete((result, failure) -> {
    if (failure != null) {
        reportException(failure);
    } else if (result.isOk()) {
        created(result.value());
    } else {
        rejected(result.error());
    }
});
```

`editor()` 提供创建、改名、扩缩、删除、过户、传送点、访客/环境/成员规则、成员增删、冻结、归档和恢复。写入返回 `CompletionStage<Result<DomainView, List<Failure>>>`，正常的权限不足、重名、余额不足、版本过期等用 `Result.Err` 表示。无效参数、未授权的管理身份可能同步抛异常；调度和其他异常可能使异步阶段失败。接入方负责向用户反馈。

`domain.decoration()` 与 `editor().decorate` 读取和整体替换显示名、物品图标、介绍、进出消息；可空字段传 `null` 表示清除。`domain.inheritance()` 与 `setInheritance` 查看和设置子领地是否继承成员和规则。`setRules` 同时为多项 Flag 设置相同值；`replaceRules` 是整组替换，未列出的普通项恢复继承，锁定和管理员专用项保留。不要把整组替换当作局部更新。

### 原子修改与并发

完整示例见 [ClaimTools.java](../examples/ClaimTools.java)。在允许读取玩家的线程构造操作者；保留用户确认时的快照，不要在提交前换成刚读到的新版本。`created`、`rejected` 和 `reportException` 由接入方实现，通知玩家时需要[切回玩家线程](extensions.md#线程与性能)。

```java
scope.editor().edit(actor, domain.id())
        .expectedVersion(domain.version())
        .rename("new_home")
        .addMember(friendId)
        .setGuestRule(Flags.BREAK, TriState.DENY)
        .setEnvironmentRule(Flags.FLOW_IN, TriState.DENY)
        .commit()
        .thenAccept(this::handleEdit);
```

同一领地的一次组合编辑最多改一个名称、增加或移除一位成员并设置多条规则。需要主人级权限、正版本号和至少一项修改；失败全部不写，成功只产生一个新版本。`TriState.INHERIT` 清除显式设置。`resize(actor, id, bounds, expectedVersion)` 也支持版本检查。遇到 `Failure.Stale` 应重新读数据、确认用户意图，不要无条件覆写。

## 多区域与组合

`DomainView.shape()` 是不可变几何。**不要用 `bounds()` 判定归属**，它只是外包框。使用 `shape.contains(...)`、`covers`、`intersects`、`footprintArea()` 和 `volume()`。`spatial().regionAt(...)` 返回最深领地及实际命中区域；`intersecting`、`containedIn`、`enclosing` 均接受完整形状。区域编号只在本领地内稳定，不能用列表序号或名称当主键。新增块通过形状方法分配编号，不要自行递减或重用编号。

```java
var actor = DomainActor.player(playerId, playerName);
var base = api.domains().byId(domainId).orElseThrow();
var proposed = base.shape().addUncovered(selection).optimize();
var preview = api.regions().preview(actor, base, proposed);
if (preview.allowed()) {
    confirmPrice(preview.price(), () -> api.regions().commit(actor, preview).thenAccept(this::showResult));
} else {
    showFailures(preview.failures());
}
```

`selection` 是同世界的 `Cuboid`，`confirmPrice` 和 `showFailures` 由接入方实现。形状操作可能因空结果、重叠、超限或整数溢出抛出异常；应先在本地处理，再请求预检。预检不预留余额或地块；归属服写线程重查版本、权限、价格和几何。跨服快照不含远端世界的完整空间索引，预检不能代替提交结果。

- `api.regions().regionLimits(owner)` 返回本节点上限、连通策略和已用区域数。编辑使用 `add`（重叠报错）、`addUncovered`（自动裁剪）、`subtract`、`split`、`merge`、`remove`、`resize`、`rename` 或 `optimize`，均返回新形状。
- `new DomainEditor.CreateRequest(name, owner, world, shape)` 可一次创建多区域领地，`api.editor().create(actor, request, expectedPrice)` 校验预期金额；`pricing().quoteCreate` 和 `quoteResize` 接受形状。单框扩缩只允许单区域。`editSessions().openRegionDraft(player, domain, regionId, callback)` 仅返回选区，不写库；接入方在回调中基于原始版本预检并确认。
- `api.structure().mergeDomains(actor, target, source)` 和 `separateDomain(actor, base, regionId, name)` 分别返回保留的目标和新领地。一次提交修改所有相关记录。语义与限制见[操作指南](../REGIONS.md)。
- `scope.shapeConstraint` 接收修改前视图（创建时为 `null`）和完整拟议形状，返回 `Optional<String>`；旧 `constraint` 按每个长方体调用。校验“核心方块仍在领地内”时应使用完整形状。不要阻塞或查询世界。
- `scope.onShapeChange` 按成功提交中的领地通知新增、移除、调整及改名的区域。通过 `revision().domainId()`、`regions()` 和 `context().operationId()` 关联；新建和删除也会通知。Bukkit 事件用 `proposedShape()`、`previousShape()` 取完整形状。只订阅执行节点，不重放。
- 持续授权使用 `api.teams().bindGroup`，详见[权限与授权](../API.md)，不会写入直接成员表。
- `api.groups()` 异步提供 `ownedBy/create/update/delete/apply`。创建和更新传入完整的领地 ID 集合；更新、删除传原分组快照。写入要求普通玩家身份与实际归属。分组版本冲突、越权或数据库错误可能导致阶段异常，删除未命中返回 `false`。批量 `apply(actor, group, Map<DomainId, DomainEdit.Patch>)` 需要已保存的分组，返回逐地结果，**不提供跨领地回滚**。每份补丁必须带正版本号，增加与移除成员互斥。

观察最终结果请用[提交事件与历史](events.md)，不要把预检或确认按钮当作成功。
