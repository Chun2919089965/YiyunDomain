# 网页地图 API

[API 目录](../API.md) · [接入教程](getting-started.md) · [生命周期与线程](extensions.md)

先决定接入方式：单次查视口用 `query()`，维护缓存用 `subscribe()`，需要在管理命令中显示并参与健康检查时用 `registerAdapter()`。三者使用同一套[公开规则与世界映射](../MAPS.md)。

## 查询与几何

按 [API 开发指南](getting-started.md) 使用 JDK 25 和 `compileOnly`，在本体启用后取得 `YiyunDomainApi api`。地图类型在 `cn.chlchun.yiyundomain.api.map`，查询、订阅不需要管理员授权。下面的 `worldId` 是世界 UUID，`render` 是接入方的绘制方法。

```java
DomainMaps maps = api.maps();
maps.query().server("survival").world(worldId).viewport(-512, -512, 511, 511)
        .layer(DomainMaps.Layer.SALE).offset(0).limit(200).find()
        .thenAccept(page -> page.features().forEach(this::render));
```

- `snapshot()` 为完整公开快照，`find(domainId)` 查单块，隐藏和不存在均返回空。`query()` 还支持 `chunk(chunkX, chunkZ)`、`bounds(Cuboid)`、`ids`、`group`、`owner`（公开名字）、`state`、`topLevelOnly`、`nameContains`（公开名称或标签，不区分大小写）、`minArea`（非负水平面积）。先应用隐私与筛选，再按领地 ID 顺序分页。视口按真实区域相交而非包围盒判断，边界为方块闭区间。页大小默认 500，最大 10000。多次查询不是同一时刻；需要固定分页时对同一个 `Snapshot` 调用 `page`。
- `MapFeature` 包含稳定领地 ID、版本、来源世界、公开字段、父级、深度、样式、几何和可选挂牌。将 `label()`、`popup()` 当纯文本显示；需要 HTML 时用 `MapFeature.escape()` 和 `popupHtml()`。不要从原始领地接口补回隐藏字段。`geometry(shape)` 只转换你已经持有的形状，不进行公开权限判断。
- `geometry().polygons()` 是所有区域的 X/Z 投影并集。每片一个外环和零到多个内环，点列不重复首点。`slice(y)` 只投影该高度，`extrusions()` 按高度区间给出底面和不包含的顶面。方块 `100..131` 的外边缘是 `100..132`。`labelPoint()` 落在实际占地内。`footprint(capabilities)` 在目标不支持空洞或多边形时提供矩形分解；不要拿 `bounds()` 当真实轮廓。

## 三维渲染与接缝

`geometry.isFlat()` 表示真实保护维度，平面领地在任意高度的 `slice(y)` 都返回完整投影，`viewport` 也只检查 X/Z。`feature.volumetric()` 按领地自身维度给出建议；`feature.renderVolume(context.mode())` 同时考虑管理员显示设置。立体时遍历 `geometry.extrusions()`，读取每层的 `bottom()` 和 `topExclusive()`；平面时用 `polygons()`。平面领地的 `geometry.cuboids()` 和 `volume()` 仅描述有限的展示盒，不代表保护上限。不要直接拉伸包围盒。

`geometry.wireframe()` 返回合并后的三维棱线，`Line3D.divider()` 区分接缝和外轮廓；`geometry.dividers()` 返回竖直共享面的开放投影折线，不要闭合。遵循 `snapshot.context().divider()` 的开关、颜色与线宽，立体填充和线条遵循 `context.volumeDepthTest()`。已有线框时不要再为每层填充描边。

## 增量适配器

只消费数据可用 `maps.subscribe(listener)`。希望出现在诊断列表中则实现 `DomainMaps.Adapter`，下面示例把公开几何存为只支持矩形的地图能读的索引。实际接入时将写入和删除替换为目标 SDK 调用。用 `scope = YiyunDomain.paper().attach(this)` 托管，或保存返回的 `Registration`，在接入插件停用时 `close()`。

```java
var index = new ConcurrentHashMap<DomainId, List<MapGeometry.Polygon>>();
scope.track(api.maps().registerAdapter(new DomainMaps.Adapter() {
    public String id() { return "example_map"; }
    public Set<DomainMaps.Capability> capabilities() {
        return Set.of(DomainMaps.Capability.RECTANGLE);
    }
    private void put(MapFeature feature) {
        index.put(feature.id(), feature.geometry().footprint(capabilities()));
    }
    public void reset(DomainMaps.Snapshot snapshot) {
        index.clear();
        snapshot.features().forEach(this::put);
    }
    public void update(DomainMaps.Change change) {
        change.removals().forEach(index::remove);
        change.upserts().forEach(this::put);
    }
    public void close() { index.clear(); }
}));
```

适配器 ID 全局唯一，使用 1～64 个小写字母、数字、下划线或短横线。每次 `reset` 保存新的 `snapshot.context()`。多世界渲染调用 `context.route(id(), feature, this::localTargets)`，其中 `localTargets` 根据 `DomainMaps.World` 返回本地地图 ID 列表。遍历 `route.targets()` 绘制；有显式映射时优先使用，远端世界和 `CUSTOM` 模式不会触发本地查找。`route.automatic()` 标识是否使用了本地查找。仅需显式映射时使用 `context.targets(id(), feature.world())`。`needsReset()` 可在目标 SDK 重载、世界实例替换时返回 `true` 请求重新同步。

首个回调是 `reset`，随后是 `update`。同一订阅串行，不同订阅可并发；回调不在 Bukkit 主线程或玩家区域线程，不保证固定线程。需要操作 Bukkit 时切换到相应调度器；不要在服务器线程阻塞等待异步结果。每个 `reset` 都替换整个旧视图，删除以 ID 为准，更新要替换包括过期挂牌在内的旧标记。`revision` 只用于同一订阅内排序，不作持久化游标。取消订阅会丢弃未处理消息，在正在执行的回调返回后调用 `close()`。

## 只同步指定范围

`subscribe(filter, listener)` 和 `registerAdapter(filter, adapter)` 接受相同的过滤条件。例如只订阅指定世界内、与视口相交的公开出售领地：

```java
var world = new DomainMaps.World("survival", worldId);
var bounds = new Cuboid(-512, -64, -512, 511, 319, 511);
var filter = DomainMaps.viewport(world, bounds).and(DomainMaps.layer(DomainMaps.Layer.SALE));
scope.track(maps.subscribe(filter, listener));
```

`listener` 是接入方实现的 `DomainMaps.Listener`。首次和重建时都会收到过滤后的 `reset`，即使结果为空。领地扩展进入视口时收到完整要素，缩出视口、撤销挂牌、隐藏或删除时收到原 ID 的移除通知。不会裁剪几何或发送无关增量，版本号可能跳跃。过滤条件只在同步时求值，更换视口请取消旧订阅并重新订阅，不要依靠修改外部变量触发更新。

完整示例：[按领地 ID 维护公开地图索引](../examples/PublicMapIndex.java) · [地图运维与验证](../MAPS.md#运维与验证)
