# yiyundomain-storage · 数据存储

[模块导览](../CONTRIBUTING.md#代码导览) · [存储与迁移](../docs/STORAGE.md) · [性能与调优](../docs/PERFORMANCE.md)

持久化：手写 JDBC 仓储、按方言分目录的 Flyway 迁移脚本，以及两端共用的运行时依赖加载器。

## 数据库 V1

每个方言使用完整的 `V1__domain_storage.sql`。42 张业务表包含 `payment_review` 和 `addon_player_data`，不创建或依赖数据库视图。人工排查可使用[只读 SQL 示例](../docs/examples/storage-queries.sql)。`StorageBaseline` 校验迁移历史、脚本校验和及结构，Flyway 负责初始化与后续增量升级。已撤回的同名发行包及更早版本的数据库不兼容，操作前请阅读[升级与恢复](../docs/UPGRADE.md)。

- `JdbcDomainStore.initial()` 一致读取快照，`FlagDictionary` 只在事务成功后发布新 ID。
- `PaymentLedger` 保存扣款意图与结算结果；`HistoryStore` 分开读取列表元数据和回退正文。
- `JdbcNetworkStore` 管理实例、发件箱、消费游标和票据；`StorageDiagnostics` 提供只读运维查询。

## 依赖与验证

- 依赖 `yiyundomain-core`；不引用任何平台类（两端共用）。
- HikariCP、Flyway 和 JDBC 驱动不打进 jar。`libraryManifest` 任务生成带 SHA-256 的清单，`LibraryLoader` 在启动时按它下载。
- `StoreContract` 是同一套仓储测试，在 SQLite 和 MySQL、MariaDB、PostgreSQL 容器上各跑一遍；没有 Docker 时后三个跳过。
