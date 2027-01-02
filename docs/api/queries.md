# 领地查询与权限

[API 目录](../API.md) · [接入教程](getting-started.md) · [生命周期与线程](extensions.md)

查询位置用 `api.domains().at(worldId, east, height, south)`。结果为最深层领地，荒野返回空。判断能否操作则调用 `permissions()`：荒野也可能有保护规则。

## 保护快照

`api.protection().snapshot(domainId)` 返回 `Optional<DomainProtection.Snapshot>`，只覆盖本服参与空间索引的领地。远端、归档或不存在的领地返回空，不能将空值解释为安全或放行。它按领地 ID 读取同一份编译结果，不靠选取任意坐标，避免误查嵌套的子领地。

- `domain()`、`version()` 标识本次查询对象。`guest()` 与 `environment()` 是按叶子 Flag 分开的不可变允许值，`disabled()` 标识被禁用的 Flag。不是某个成员、管理员或附属的有效权限。
- `api.protection().status()` 单独返回本服是否 `observeOnly()` 以及显式关闭的 `disabledModules()`。它是配置状态，不表示其他插件一定安装或所有事件一定生效。运行状态和权限快照不是同一次原子读取。
- 这些调用不负责评分。规则、父领地和配置变动也会影响结果，不能只按领地版本永久缓存。按需查询，不要每次玩家移动都遍历全部 Flag；实际行为请用 `check` 或 `decision`。见[示例](../examples/ProtectionHooks.java)。

## 快照查询与权限

`domain.isFlat()` 是该领地的实际维度，不要用当前世界模式或 Y 范围推断。`domain.contains(x, y, z)` 判断真实覆盖；`domain.containsXZ(x, z)` 仅查水平投影（含三维区域），两者都保留空洞。`api.spatial().flatAt(worldId, x, z)` 返回该列最深的平面领地，跳过楼层，不是指定高度的权限查询。按实际位置判权仍需提供 Y。普通有限查询框可以与平面领地相交，但不能完整包含它；要查询整列请传 `DomainShape.flat(x, z, x, z)`。

- `domains()`：按 `byId`、`byName`、`at`、`ownedBy` 查询；`children` 是直接子领地，`descendants` 包含全部后代，`ancestors` 从父级向上，另有 `root` 和 `parent`。
- `DomainView` 只读，含稳定 ID、标识名、显示名、主人、归属服、世界、范围、父级、深度、状态、冻结原因、传送点、创建和修改时间、当前主人接手时间及版本。`guestPermissions()`、`environmentPermissions()` 是显式设置，不是最终生效值。`data(namespace)` 可比较修改前后的附加数据。
- `spatial()` 使用本服已在世界中的领地索引。`stackAt` 从最深层向上；`intersecting`、`containedIn`、`enclosing` 分别表示相交、被查询框包含、最深的包围领地。`inChunk` 传区块坐标。`nearby` 的半径定义的是立方体半边长；`nearest` 在这个框的候选中按到领地的距离取最近者。`Cuboid` 两端都包含在内，任意两点可用 `ofCorners` 规范化。
- `PaperApi.at` 支持 `Location`、`Block`、`Entity`；`check` 支持 `Player` 搭配 `Location` 或 `Block`。只能在允许读取这些 Bukkit 对象的线程上调用。异步任务请提前提取 UUID 和整数坐标。

```java
api.domains().search()
        .owner(playerId)
        .world(worldId)
        .topLevelOnly()
        .minArea(256)
        .order(DomainSearch.Order.LARGEST)
        .offset(0)
        .limit(20)
        .find()
        .thenAccept(this::showDomains);
```

还可按成员、归属服、状态、名称片段、创建时间、在售或待租过滤。所有条件取交集。默认按名称排序，每页 50 条，最多 500 条；同值按领地 ID 排序。搜索在异步任务中读取快照，优先使用主人或挂牌索引，宽泛条件仍可能扫描并排序全部记录。翻页之间可能发生更新。

## 判断玩家与环境行为

```java
boolean allowed = api.permissions().check(playerId, worldId, east, height, south, Flags.BREAK);
var batch = api.permissions().batch(playerId, worldId, Flags.BREAK);
boolean first = batch.check(10, 64, 10);
boolean second = batch.check(11, 64, 10);
```

`check` 检查玩家行为，`checkEnvironment` 检查环境行为，两者都考虑世界规则，不附加命令管理员旁路。`decision` 用于解释结果和决定层。`environmentBatch` 和 `crossing` 分别用于一批环境检查、从固定起点到各目标的跨界判断；没有跨越领地边界时 `crossing.allows` 返回允许。**批次固定创建时的快照，内部会复用游标；仅在一次短任务的同一线程中使用。** 不要跨事件、跨线程或热重载缓存它。未注册或种类错误的 Flag 不能直接用于快速检查。

## 飞行策略与能力来源

`api.flight().decision(playerId, worldId, east, height, south)` 在同一份快照内给出 `domain()`、`permission()`、`grant()` 与 `policy()`。策略为 `DENY`、`PASS_THROUGH`、`GRANT`，不包含在线旁路、游戏模式和附属来源。两个规则的解释分别对应 `Flags.FLY` 和 `Flags.GRANT_FLIGHT`。`YiyunDomain.paper().flight().state(player)` 在玩家实体线程读取上次生效的策略、来源集合、是否由本插件管理、当前能力、飞行状态与下落保护。

服主先在 `advanced/addons.yml` 的 `plugins.<插件名>.abilities` 中授予 `POLICY`。在 `onEnable()` 绑定作用域，按玩家是否有有效能力返回布尔值，不要在回调中再写飞行状态或阻塞等待：

```java
var paper = YiyunDomain.paper();
var scope = paper.attach(this);
var handle = scope.registerFlightProvider("wings", player -> player.hasPermission("example.wings.active"));
```

来源键自动附加插件命名空间。能力有效期改变时调用 `paper.flight().refresh(playerId)` 请求重新判定，可跨线程调用。同一会话的重复请求合并到实体线程；`handle.close()` 或附属停用时注销并重新核验。多个有效来源之间交接不会先停飞。提供者表示**委托本体管理的额外授飞资格**，不会绕过禁飞。未接入的第三方插件同时写入同一个 Bukkit 开关时，无法自动区分所有来源。

`PlayerFlightChangeEvent` 为不可取消的通知。`action()` 区分 `POLICY_CHANGED`、`GRANTED`、`REVOKED`、`DENIED`、`PROTECTED`，`previous()` 和 `current()` 分别提供原策略及当前状态。一次切换可能触发多个动作，而实际飞行能力未改变时不会重复通知授予或回收。

### 双方战斗与跨界

`api.permissions().pvp(attackerId, victimId, origin, target)` 接收两个 `DomainPermissions.Point(worldId, east, height, south)`，返回 `mode()`、`allowed()`、`denial()` 和 `deniedAt()`。按同一快照先查受击点，再查来源；拒绝对象区分 `ATTACKER`、`VICTIM` 和 `ZONE`。不含管理员绕过和仅观察模式。投射物应传发射位置而非射手命中时的位置。

跨界批次和本体共用边界：同一领地或同主的父到子路径放行，路径遇到租约或异主即中断信任。液体请按实际种类使用 `Flags.WATER_IN` 或 `Flags.LAVA_IN`，分类查询要求所有子项都允许。

## 自定义 Flag

在插件的 `onLoad()` 中注册定义，不要等到 `onEnable()`。键是 `命名空间:路径`，完整长度最多 96 字符，不能占用 `yiyundomain`、`custom` 或 `menu` 命名空间。父子类型必须一致，路径中的点不自动建立父子关系。

```java
private static final FlagKey CAST = FlagKey.of("magic", "cast.fire");

@Override
public void onLoad() {
    YiyunDomain.registerFlag(this, FlagSpec.privilege(CAST)
            .parent(Flags.INTERACT)
            .category(new FlagCategory("spells", "法术", "BLAZE_ROD", 300))
            .defaultValue(false)
            .icon("minecraft:blaze_rod")
            .build());
}
```

环境行为用 `FlagSpec.environment(key)`。主动提供能力用 `FlagSpec.grant(key)`：只能是独立的玩家权限，不能成为分类或子项。禁用时不授予，荒野默认不授予，不因主人、管理者或绕过状态自动授予；服主可用 `grant-owner: true` 明确授权主人。注册只提供规则和菜单项，接入插件仍需在实际行为处检查。`api.flags().keys()` 枚举已注册项目；`definition(key)` 查看定义、启用状态、默认值、`grantOwner()`、强制值和叶子项。`spec().grant()` 区分授予型权限。

如未在手写分类里定义该键，首次加载会生成 `rules/flags/addons/magic/privilege-spells.yml`。相同命名空间、类型和分类的权限共用一个文件；省略 `category` 时使用 `default`。菜单分类与 `parent` 继承互相独立。

```yaml
category:
  id: addon_magic_spells
  name: 法术
  material: BLAZE_ROD
  order: 300
flags:
  'magic:cast.fire':
    enabled: true
    default: deny
    admin-only: false
    force: none
    material: 'minecraft:blaze_rod'
```

选项和图标遵循[权限目录](../CONFIGURATION.md#权限目录)。在其他玩家分类的 `include` 列表中加入 `'magic:cast.fire'` 即可引用，不要重复定义。选项可重载，增删定义或改变父子关系需重启，群组节点使用同一组定义。

卸载附属并重启后，未注册的键不生效，但旧规则默认保留。同一键重新注册会沿用旧设置，请使用稳定的 `namespace:path`，不要把旧键复用于含义不同的权限。确定永久移除时，由服主[预览并清理失效附属权限](../STORAGE.md#清理失效附属权限)，附属无需操作本体数据库。
