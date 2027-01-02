# 网页地图

[文档中心](README.md) · [快速开始](GETTING-STARTED.md) · [常见问题](FAQ.md)

安装本体和目标地图插件即可显示领地。四款内置适配器与第三方插件共用 `api.maps()`，只接收经过隐私过滤的公开数据。地图 API 不要求安装任何特定地图插件，也不启动网页服务器。浏览器不能直接调用 Java API，网站通信和访问控制由接入方负责。

## 安装与检查

如需接入网站或自建可视化工具，请使用[公开地图 Java API](api/maps.md)读取快照、分页或订阅变化。本体只提供数据与地图插件适配，不启动 HTTP 服务。

1. 将通用 JAR（本地构建为 `build/libs/YiyunDomain-1.0.2.jar`）放入 Paper / Folia 的 `plugins/`。按目标服务器版本选择并配置地图插件，先确认其自身可以显示世界。适配器已经打入本体，不要另外安装 `yiyundomain-map` 或 SDK。群组服的后端和代理统一使用协议 1，升级前阅读[存储说明](STORAGE.md)。
2. 启动后检查 `plugins/YiyunDomain/advanced/maps.yml`。默认 `enabled: true`，自动对接已启用的四款地图，范围为本服。正式公开前请核对 `display`。只想使用第三方适配器，可将各适配器的 `adapters.<名称>.enabled` 单独设为 `false`。顶层 `enabled: false` 会让 Java 查询和订阅也只得到空的领地集。
3. 使用 `/yd admin map adapters` 查看已注册适配器及能力。在有公开领地的世界检查图层和提示。打开默认折叠的子领地、标注图层；没有对应领地时不一定创建图层。地图自己的标记刷新间隔会带来额外延迟。

| 适配器 ID | 地图标识 | 绘制方式 |
|---|---|---|
| `bluemap` | BlueMap 地图 ID | 本服按世界 UUID 找到该世界的地图；平面、带空洞的高度分层立体、POI 和详情 |
| `squaremap` | 世界键，如 `minecraft:overworld` | 一个领地一个带空洞的 MultiPolygon，悬停、点击详情和标注圆点 |
| `dynmap` | Dynmap 世界名 | 有洞时用不重叠的矩形填充，另描外轮廓和内环；独立点标记 |
| `pl3xmap` | Pl3xMap 世界名 | 多片多边形、内环、悬停、弹窗和常显标注 |

BlueMap 的 `adapters.bluemap.mode` 新配置默认 `AUTO`：按领地自身维度绘制，平面领地画投影，三维领地与楼层按实际高度拉伸；切换世界模式不改变已有领地的显示。也可以显式设置 `FLAT`（全部平面）、`VOLUME`（全部立体）或 `HYBRID`（顶层平面、子领地立体）。`adapters.bluemap.plane-y` 设置平面和点标记高度，不改变保护范围。其他内置地图使用 X/Z 投影，垂直堆叠的领地可能重叠。

`adapters.bluemap.volume-depth-test` 默认 `false`：BlueMap 的立体填充、外框和区域分界均透过地形显示，地下扩展仍按实际 Y 坐标绘制。希望山体、建筑等遮挡立体标记时改为 `true`，执行 `/yd admin map reload`。该选项不改变平面图层、标注或游戏内边界。第三方立体适配器可读取 `context.volumeDepthTest()`。

**检查地图模式**：三维圈地在 BlueMap 上仍是平面时，先执行 `/yd admin map status`。若看到 `mode=HYBRID`，将 `adapters.bluemap` 下的 `mode` 改为 `AUTO`，执行 `/yd admin map reload`，检查 `mode=AUTO` 和 `failures=0`。不需要重圈领地或重渲染地形。

## 区域分界

同一领地默认只画整体轮廓。需要在网页端展示内部分区时，在 `advanced/maps.yml` 顶层设置以下内容，再执行 `/yd admin map reload`：

```yaml
region-divider:
  enabled: true
  color: "#C084FC"
  width: 1
```

此开关默认关闭，独立于 `advanced/borders.yml`。启用后网页访客均可看到，线宽范围为 1～32 像素。BlueMap 立体模式使用真实棱线，不描出分层填充产生的切片边。平面地图只投影竖直共享面，相同位置的多层分界合为一条线；上下堆叠的楼层不会凭空多出一圈。标注图层不会重复描线。

关闭分界只改变显示样式，不会隐藏组成该领地的各区域坐标。适配器实现见[三维渲染与接缝](api/maps.md#三维渲染与接缝)。

## 图层和隐私

`advanced/maps.yml` 的 `privacy.mode` 在公开查询、订阅和内置适配器之前统一执行。用 `/yd admin map reload` 应用，并核对旧标记已移除。第三方缓存需要订阅重置通知并清理旧数据。

| 模式 | 发布行为 |
| --- | --- |
| `PUBLIC`（默认） | 沿用各项显示开关、世界限制和玩家隐藏设置。 |
| `NORMAL` | 仍可显示轮廓、名称与公开挂牌，额外移除领主、描述和成员数。 |
| `PRIVATE` | 默认不发布。现任领主需在网页地图页关闭隐藏并保存；父级也必须允许发布。可重新隐藏，不受 `display.allow-hide` 限制。转让清除原授权，转回也要重新同意。 |

从 `PRIVATE` 切回较宽松模式会改用该模式的公开规则。地图隐藏只限制公开投影，不会隐藏游戏内边界或取消市场挂牌。

`privacy.worlds.<世界UUID>` 和 `privacy.frozen` 可以进一步关闭 `publish`、`owner`、`description`、`member-count`、`market`。例如将冻结领地的 `owner` 设为 `false` 隐藏领主名。任何一层关闭后都不能用另一层的 `true` 重新公开，Java API 和内置地图使用相同的过滤结果。

- 图层为 `domain`、`subdomain`、`frozen`、`sale`、`rent`、`label`。基础图层三选一，公开挂牌和标注叠加显示。支持标题、默认折叠 `hidden`、优先级、填充色、边框色、两种不透明度及边宽。颜色写成带引号的 `"#RRGGBB"`，不透明度 0～1，边宽 0～32。**折叠图层不是隐藏数据。**
- `display.subdomains`、`frozen` 控制相应领地是否公开。归档领地不公开；隐藏父领地会同时隐藏后代。`owner`、`description` 默认打开，`member-count` 默认关闭。不会发布领主 UUID、成员名单、租客、资金流水、传送点或权限表。
- `display.market` 只输出未过期且没有定向对象的公开出售、待出租挂牌。已出租的合约不作为出租挂牌。关闭此项不会隐藏领地本身。网页信息只用于展示，成交以服内实时校验为准。
- 领主进入 `/yd menu` → 外观 → 网页地图，可以设置纯文本标注、填充色、边框色、填充不透明度（0～100，-1 跟随图层），或隐藏领主名、简介、成员数。`display.custom-colors` 控制是否允许自选颜色，冻结图层优先使用服主样式。`display.allow-hide` 默认关闭，打开后允许隐藏整块领地；之后关闭不会自动公开此前隐藏的领地，领主仍可取消隐藏。恢复默认样式不主动取消隐私设置。
- `templates.domain`、`sale`、`rent` 使用纯文本。支持 `{label}`、`{name}`、`{owner}`、`{description}`、`{members}`、`{area}`、`{volume}`、`{minY}`、`{maxY}`、`{regions}`、`{server}`、`{state}`、`{price}`、`{period}`。缺少值时整行略过，可选字段请单独写一行。玩家输入不做第二次替换。隐藏字段不会清除玩家自己写在名称或简介里的相同文字。

## 跨服世界映射

`LOCAL` 仅发布本服。`NETWORK` 发布快照内可见的全网领地，内置适配器不会把未映射的远端世界画到同名本地世界。`CUSTOM` 只发布 `mappings` 出现过的来源世界，且不自动匹配目标。每个来源填写 `server`、世界 UUID `world` 和目标列表 `targets`。显式目标替代该适配器的本地自动匹配。示例：

```yaml
scope: CUSTOM
mappings:
  - server: survival
    world: 00000000-0000-0000-0000-00000000aaaa
    targets:
      - adapter: bluemap
        map: survival-day
      - adapter: bluemap
        map: survival-night
      - adapter: squaremap
        map: "minecraft:overworld"
  - server: resource
    world: 00000000-0000-0000-0000-00000000bbbb
    targets:
      - adapter: dynmap
        map: resource_world
      - adapter: pl3xmap
        map: resource_world
```

替换示例的服务器 ID、世界 UUID 和目标标识。映射只决定画到哪张图，不传输地形、不变换坐标，也不是按接入方授权。未过滤的 Java 订阅看到的是整个公开范围，不能用某个适配器的前缀限制其他订阅者。不要用 `NETWORK` 代替公开世界白名单。

## 第三方 Java API

其他地图插件可直接[通过公开 API 查询、订阅或注册适配器](api/maps.md)。地图服务和四款适配器都随本体发布，不需要独立桥接插件。

## 运维与验证

`/yd admin map status`（或 `stats`）显示总开关、适配器、订阅数量、缓存领地和区域数、待处理数量、版本、重建计数、失败次数和上批投影耗时。没有订阅者时不维持全量缓存，`features=0` 不表示数据库为空。`refresh` / `rebuild` 请求一次全量重建；`reload` 重载本体全部配置。热重载失败保留原配置；冷启动 `advanced/maps.yml` 有误时停止发布，领地保护照常运行。修复后重载。

默认每 500 毫秒合并同一 ID 的变更，增量每批最多 256 块，队列上限 16384 个 ID。主队列溢出后全量重建，某个订阅积压只重建该订阅。回调异常后约 10 秒重试，目标地图就绪状态约每 5 秒检查一次。图层 ID 以 `yiyundomain_` 开头，遇到同名冲突请先检查旧桥接插件，不要同时安装重复桥接。

### BlueMap 扩展后仍看到旧范围

1. 确认区域修改已保存，或新领地已创建。`/yd admin map status` 的 `features` 是公开领地数，`regions` 是这些领地的区域总数。例如一个领地有三块区域时显示 `features=1 regions=3`。同高度相邻区域可能合成一个多边形，请看外沿和弹窗中的占地、区域数，不要只数菜单项。正常扩展不需要重载插件或重新渲染地形。
2. 用 `/yd admin map status` 确认有 `bluemap`，队列已清空且失败数没有增长。地图稍后就绪、图层丢失或标记数不符时，适配器会请求重新同步；也可执行 `/yd admin map refresh` 手动重建。遇到被其他插件占用的同名图层不会强行覆盖。
3. 等待一到两个标记刷新周期（BlueMap 5.31 约每 10 秒更新一次），检查网页实际请求的 `/maps/<地图ID>/live/markers.json`。在 `yiyundomain_domain` 或对应图层中查找领地名，核对所有分层的 `shape`、`shapeMinY` 和 `shapeMaxY`。最东侧方块是 X=139 时，外沿应到 X=140。若数据已更新但看不到，检查选中的地图、图层可见性和 `volume-depth-test`。
4. 如果 BlueMap 内置服务的数据已更新，而公开网址仍旧，检查反向代理是否将对应的 `live/` 请求转发给内置服务，避免缓存实时响应。只托管静态地图文件、无法代理实时接口时，在 **BlueMap 的 `plugin.conf`** 中启用 `write-markers-interval: 10` 并重新加载 BlueMap（默认值 `0` 表示关闭周期写出）。YiyunDomain 不会修改 BlueMap 配置或直接写入其存储。

执行 `./gradlew :yiyundomain-paper:test` 可检查几何、隐私、过滤订阅、队列和 SDK 标记。实服验收时，在测试世界创建、扩展、隐藏并删除一块领地，每一步都确认队列已清空，浏览器中的标记和公开字段与当前设置一致。仅检查服务端标记文件不能代替浏览器验收。
