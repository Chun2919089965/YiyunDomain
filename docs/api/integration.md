# 玩家交互、跨服与诊断

[API 目录](../API.md) · [接入教程](getting-started.md) · [生命周期与线程](extensions.md)

## 玩家交互和图形

`players().selection(playerId)` 和 `DomainSelectionChangedEvent` 的 `Selection.flat()` 表示选区维度；`shape()` 保留此标记，`bounds()` 仅返回用于交互的有限框。即使两个框的坐标相同，维度改变也会触发选区变化。多区域创建请读取确认事件的完整 `shape()`。

- `players()` 按 UUID 在玩家线程读取或修改选区、取消选区、显示或隐藏手动边界、发起领地传送。`Status.STARTED` 表示请求已受理，不等于传送成功。`DomainTeleportingEvent` 可在出发前取消。用 `scope.onTeleport` 的 `successful()` 或 `DomainTeleportedEvent` 判断实际到达，`DomainTeleportFailedEvent` 区分取消、移动、离线、超时、扣费失败等。跨服共用票据的操作 ID，出发阶段失败由出发服通知，接票后的结果由目标服通知；不要假定两端各收到一份。
- `DomainSelectionChangedEvent` 每 2 tick 合并观察当前临时选区变化，不保证中间每个位置都发事件。`DomainClaimConfirmedEvent` 仅表示玩家确认提交；`shape()` 返回真实组合形状，兼容方法 `bounds()` 只是包围盒。`shape.uncovered(box)` 返回选框中未被形状覆盖的部分；碎片超过 `DomainShape.MAX_REGIONS` 时抛出 `IllegalArgumentException`。`PlayerDomainChangedEvent` 反映进入、离开或切换领地。
- `create.floors` 逐层触发 `DomainCreatingEvent`，价格是当前层的报价。取消任一层或在事件中改价均拒绝整批提交；若要调整楼层单价，请通过定价提供者参与预览和结算。
- `editSessions().open` 编辑已有领地；`openDraft` 只让玩家确认范围，不自动创建。取消或下线会返回空值。
- `ui().open` 打开页面；`scope.page`、`scope.button` 添加页面或向本体页面插入按钮。`scope.command` 注册 `/yd addon <名称>`。`inbox().send` 可向离线玩家发送带翻译参数的通知。
- `scope.placeholder("level", provider)` 注册占位符。例如 `scope.namespace()` 为 `magic`，则分别使用 `%yiyundomain_addon_magic_level%` 和 `<yiyundomain_addon:magic_level>`。渲染时只读缓存，不能等待数据库。
- [界面布局模板](../UI.md)中使用 `<addon:magic_level>`。附属页面 `magic:home` 的布局文件名为 `addon_magic.home.yml`，分别放入 `ui/chest/` 和 `ui/dialog/`；事件仍使用 `magic:home`。只写布局不会注册新业务页面。
- `scope.locale(player)` 读取玩家选用的地区；`scope.translations` 注册独立命名空间的 MiniMessage 文案，返回可关闭的注册句柄，作用域关闭时自动注销。以下代码在已启用的作用域中注册一次，渲染时传入的字符串按文本处理，不会被解释成标签。完整翻译键为 `addon.<命名空间>.welcome`。

```java
var registration = scope.translations(Map.of(
        Locale.SIMPLIFIED_CHINESE, Map.of("welcome", "<gold>欢迎，<player>"),
        Locale.US, Map.of("welcome", "<gold>Welcome, <player>")));
var greeting = scope.render(player, "welcome", Map.of("player", player.getName()));
```

```java
var center = new DomainVisuals.Point(10.5, 65, 10.5);
var ring = new DomainVisuals.Shape.Circle(center, Axis.Y, 6, 24, 0x55DDFF);
var visual = scope.track(api.visuals().show(playerId, worldId, List.of(ring), this::clicked));
```

`show` 只给一名玩家看，`showNear` 按距离显示，最大半径 128 格。可用 `Wireframe`、`FaceHighlight`、`Label`、`ItemModel`、`Button`、`Line`、`Path`、`Circle` 和 `Sphere`。圆的法线为 `Axis.Y` 时水平；线框球由三个正交圆组成。圆半径大于 0 且不超过 4096，分段数 6–128；每组展开后最多 512 个元素。长直线只用一个线段元素，静态几何复用。`visual.update` 替换图形，结束时 `close`。没有原生展示实现时使用受边界预算限制的粒子降级，不提供文字、物品或可点击实体。

## 跨服与诊断

`network()` 提供本服 ID、节点状态、世界名称、领地归属和在线查询。跨服有数据不表示能在本服操作该世界的方块或实体。用 `isHome` 先判断归属，再按平台线程规则操作。代理和所有子服统一使用协议 1，附属自定义频道的消息版本独立管理。

```java
scope.respond("level", request -> {
    if (request.version() != 1) {
        return CompletableFuture.failedFuture(new IllegalArgumentException("不支持的频道版本"));
    }
    return CompletableFuture.completedFuture(readCachedLevel(request.payload()));
});

scope.request("survival", "level", 1, playerId.toString()).thenAccept(this::showLevel);
```

`scope` 自动添加 `<namespace>:`，全局 `network().respond/request` 则传完整频道。冒号两侧各 1–64 个小写字母、数字、点、短横线或下划线；版本为正整数，请求和响应各最多 16,384 个字符。处理器接收请求 ID、发起服、频道、版本和正文，在 IO 线程执行。未启用群组、断线、超时、频道未注册或远端失败都需要处理异常；涉及写入的请求应使用业务幂等键，不能假设超时代表对方没有处理。

`diagnostics()` 返回插件版本、快照领地数、Flag 数、待写队列、最近提交耗时、边界包/粒子/丢弃量与 P99 耗时、已绑定的插件名、网络和共享存储状态。诊断读取不会重置管理命令的速率采样窗口。
