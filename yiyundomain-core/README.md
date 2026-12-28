# yiyundomain-core · 领域核心

[模块导览](../CONTRIBUTING.md#代码导览) · [区域规则](../docs/REGIONS.md) · [查询与权限](../docs/api/queries.md)

领域核心：领地模型、不变量校验、区块瓦片空间索引、权限引擎、不可变快照、领地状态规划。纯 Java。

## 依赖与验证

- 只依赖 `yiyundomain-api`；不依赖 Bukkit、Velocity、NMS、Adventure（ArchUnit 规则 `sharedCodeDoesNotTouchAnyPlatform`、`coreDependsOnlyOnApi`）。
- 没有可变的静态状态（`coreHasNoMutableStaticState`）。
- 包：`model`、`flag`、`permission`、`index`、`snapshot`、`rules`、`lifecycle`、`id`、`service`、`query`（搜索条件、管理操作）、`transfer`（导入导出）、`network`（跨服需要的接口和数据，不含传输）等。
- 测试：单元测试 + jqwik 性质测试（索引 vs 暴力扫描、编译位集 vs 逐层解释、增量快照 vs 全量重建、随机操作后的不变量）。
