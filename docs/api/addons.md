# 用附属实现玩家功能

[API 目录](../API.md) · [创建附属](getting-started.md) · [授权与线程](extensions.md) · [可编译示例](../examples/PlayerBookmarks.java)

本体不启动 HTTP 服务，不提供网页后台，也不决定收藏上限、推荐排名、引导步骤、工单流程或拍卖算法。附属通过 `YiyunDomain.paper().attach(this)` 获得 `scope`。每个插件实例共享一个上下文；提前退订用返回的句柄，停用时关闭上下文。

## 存储玩家进度

`scope.playerData()` 为每个插件、每个玩家保存一份 UTF-8 文本，最多 32 KiB，不允许 NUL。插件名按小写隔离，保留点、连字符和下划线；更名不会自动迁移。无需共享连接池授权。多服连接同一数据库时共享文档，不缓存、不广播。它不等于随产权转移的 [领地附加数据](extensions.md#类型化附加数据)。大数据、排行榜索引、独立工单和交易日志应使用附属自己的存储。

- `read(player)` 异步返回 `Entry(revision, schema, value)`。初始版本均为 0、值为空。已有值的格式及升级由附属定义。同一附属的多个功能应合并成一个文档，不能各自覆盖整份数据。
- `put(player, revision, schema, text)` 和 `delete(player, revision, schema)` 只在修订号相同且格式版本不降低时成功。格式从 1 开始。删除仅清空内容，继续推进修订号，防止旧副本复活。空字符串不同于删除。
- 返回 `false` 时重新读取、检查格式并合并，限制重试次数。发现更高版本应停止写入。数据库异常不代表一定没提交，先重新读取并核实；不要在重试中发奖励、扣费。维护暂停期间拒绝写入，上下文关闭后不得再发起读写。不要在玩家线程等待 Future。

## 收藏、推荐与网站

[PlayerBookmarks](../examples/PlayerBookmarks.java) 仅保存 ID，展示时再次通过 `api.maps().query().ids(...)` 过滤。不要缓存已隐藏或删除领地的名称。推荐可按 `layer(DomainMaps.Layer.SALE)`、`nameContains`、`minArea`、`offset` 和 `limit` 选择候选项，再由附属评分。多页全局排名基于同一公开快照或订阅索引，不要只给第一页排序。

网页由接入方提供服务、认证、授权、限流与 HTML 转义。公开展示仅用 [公开地图接口](maps.md)，同步删除、重置和隐私变更；不要从 `domains()`、交易或历史接口补字段。服务端从可信会话确定操作人，不能直接接受浏览器提交的玩家 UUID、管理员身份或任意命令。

## 引导与菜单

`scope.onPageOpen` 通知页面切换，不含预览和原页刷新。附属页面名含命名空间。`onSelectionChange` 和 `onDomainChange` 提供玩家 UUID 与前后值，空值分别表示无选区和荒野。`onPersonalCreation` 只表示本人成功创建，不表示首次。监听 `onRevision`、`onMemberChange` 和 `onFlagChange` 可读取一次提交中逐块领地的差异。它们是本节点实时通知，不保证重放；首次登录由附属监听平台登录事件，进度存入自己的文档。

```java
scope.page("progress", context -> new DomainUi.Page("我的进度", "minecraft:book",
        List.of("当前领地：" + api.domains().statistics(context.player()).count()), List.of()));
scope.button("main", "progress", "minecraft:book", "查看进度", List.of(),
        context -> true, context -> context.open(scope.namespace() + ":progress", null));
```

页面渲染和按钮回调在玩家线程执行，只读内存快照或预加载结果。异步完成后按平台规则重新调度，确认玩家仍在线。可见性不代替操作授权。统计包含在世界中的自有领地数、顶级占地、去重未过期自有成员数、冻结数和有效挂牌数，非公开数据。自定义交易请看[报价与调价](trading.md#交易与合约快照)。
