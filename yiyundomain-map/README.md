# yiyundomain-map · 网页地图适配

[模块导览](../CONTRIBUTING.md#代码导览) · [服主配置](../docs/MAPS.md) · [地图 API](../docs/api/maps.md)

BlueMap、squaremap、Dynmap 和 Pl3xMap 的渲染适配器随通用 JAR 发布。这里不是独立插件，不提供 HTTP 服务，也不需要玩家安装客户端组件。

## 依赖与验证

- 对接本体只使用 `yiyundomain-api`，目标地图 SDK 是编译期依赖。数据筛选、隐私与同步由本体负责。
- 以领地 ID 替换整份要素，处理 `reset`、`update`、删除与停用清理。绘制使用实际几何而非外包框。地图目标失效时通过 `needsReset()` 请求重建。
- 运行 `./gradlew :yiyundomain-paper:test` 检查地图服务和适配器。客户端显示效果需在目标地图中另行[验证](../docs/MAPS.md#运维与验证)。
