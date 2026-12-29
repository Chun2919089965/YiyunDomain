# YiyunDomain 开发者 API

[文档中心](README.md) · [第一个插件](api/getting-started.md) · [可编译示例](examples) · [接口源码](../yiyundomain-api/src/main/java/cn/chlchun/yiyundomain/api) · [MIT](../yiyundomain-api/LICENSE)

适用于 `1.0.0-beta.6`，API 级别 1，JDK 25。只依赖 `yiyundomain-api`，不要捆绑另一份接口，也不要调用本体的存储、平台或 NMS 实现。

## 引入 API

从 [Gradle / Maven 接入教程](api/getting-started.md)开始。Paper / Folia 插件在 `onEnable()` 中用 `YiyunDomain.api()` 获取 `YiyunDomainApi`。需要 Bukkit 便捷方法或注册监听时，使用 `YiyunDomain.paper()` 返回的 `PaperApi`。

```java
PaperApi api = YiyunDomain.paper();
AddonContext scope = api.attach(this);
```

下文的 `api` 指公共服务，`scope` 指当前插件的上下文。片段中的 `showResult`、`unlockOnce`、`render` 等由接入方实现。完整入口见 [ClaimNotice.java](examples/ClaimNotice.java)。

## 按任务查找

| 我想实现 | 从这里开始 | 先注意 |
| --- | --- | --- |
| <a name="快照查询与权限"></a>查询脚下或附近领地 | [快照与空间查询](api/queries.md) | `at` 返回最深一层，荒野为空 |
| <a name="自定义-flag"></a>限制技能或工具 | [权限检查](api/queries.md#判断玩家与环境行为) · [注册 Flag](api/queries.md#自定义-flag) | 不能只检查是否为领主 |
| 领地飞行与外部授飞 | [策略、来源与事件](api/queries.md#飞行策略与能力来源) | 查询策略不等于玩家正在飞行 |
| <a name="编辑领地"></a><a name="原子修改与并发"></a>创建、重命名、批量修改规则 | [预检与编辑](api/editing.md) · [原子修改](api/editing.md#原子修改与并发) | 提交失败和异步异常分别处理 |
| <a name="多区域与组合"></a>扩地、挖空、合并、按组操作 | [多区域与组合](api/editing.md#多区域与组合) | `bounds()` 不是实际形状 |
| <a name="图鉴与业务事件"></a><a name="提交事件和历史"></a><a name="首次成功圈地"></a>做成就、积分或审计 | [提交事件与历史](api/events.md) · [本人圈地](api/events.md#首次成功圈地) | 实时事件不重放，奖励自行去重 |
| 开发收藏、推荐、玩家引导或网站 | [附属接入指南](api/addons.md) · [玩家数据示例](examples/PlayerBookmarks.java) | 保存稳定 ID，公开展示时重新检查隐私 |
| <a name="网页地图与公开数据"></a>适配其他网页地图 | [公开地图 API](api/maps.md) · [索引示例](examples/PublicMapIndex.java) | 不可用普通查询补回隐私字段 |
| <a name="成员身份和交易"></a><a name="交易与合约快照"></a>管理成员、身份、租约与账单 | [成员与交易](api/trading.md) | 使用玩家确认过的报价和挂牌 |
| <a name="附属授权与生命周期"></a>绑定扩展、调价、管理交付锁 | [授权与生命周期](api/extensions.md) | 特殊操作需要服主显式授权 |
| <a name="类型化附加数据"></a>存储领地等级等自定义数据 | [类型化附加数据](api/extensions.md#类型化附加数据) | 数据跟随领地，不跟随原领主 |
| <a name="玩家交互和图形"></a>打开界面、绘制图形、监听传送 | [玩家交互](api/integration.md) | 请求受理不代表传送成功 |
| <a name="跨服与诊断"></a>跨服通信、查看运行状态 | [频道与诊断](api/integration.md#跨服与诊断) | 远端世界不能在本服直接操作 |

## 线程与性能

不可变视图可以跨线程读取。批次、编辑器与查询构建器只在单次任务内复用。异步回调不保证回到玩家线程，不能阻塞等待，也不能直接操作 Bukkit 世界。详见[线程规则](api/extensions.md#线程与性能)。

## 开发库变更

`yiyundomain-api` 的依赖版本跟随插件完整版本号，包括预发布后缀。开发版和 Beta 升级时，使用目标构建的 API 重新编译并验证。`YiyunDomain.api().diagnostics().version()` 可用于记录运行版本，不代表 API 兼容级别。详见[版本与兼容规则](VERSIONING.md#兼容性分别管理)。

少量玩家数据可用 `scope.playerData()`，复杂业务由附属独立管理自己的表；不要依赖本体的内部表结构或整数权限 ID。数据库结构 V1、JSON 交换格式 1 和跨服协议 1 独立演进，参见[迁移指南](STORAGE.md)和[群组服部署](NETWORK.md)。`api.apiLevel()` 返回接口级别（当前为 1），`api.capabilities()` 描述本体提供的接口，不等于已安装某个可选插件或已开启收费。

## 示例与参考

| 示例 | 验证内容 |
| --- | --- |
| [ClaimNotice](examples/ClaimNotice.java) | 从启用到停用，托管一次本人创建监听 |
| [ClaimTools](examples/ClaimTools.java) | 检查破坏权限、读取扩展数据、按确认过的版本提交修改 |
| [PlayerBookmarks](examples/PlayerBookmarks.java) | 按玩家保存 ID、冲突后合并重试、展示时应用公开规则 |
| [PublicMapIndex](examples/PublicMapIndex.java) | 接收完整公开快照，按 ID 更新并清理地图缓存 |

方法签名请查阅[服务入口](../yiyundomain-api/src/main/java/cn/chlchun/yiyundomain/api/YiyunDomainApi.java)，或运行 `./gradlew :yiyundomain-api:javadoc`，打开 `yiyundomain-api/build/docs/javadoc/index.html`。
