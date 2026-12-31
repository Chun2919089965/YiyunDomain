# 版本号与发布规划

[文档中心](README.md) · [更新记录](../CHANGELOG.md) · [备份与迁移](STORAGE.md#启用与备份) · [附属接入](API.md#开发库变更)

当前源码为 **`1.0.0-beta.10` 测试版**，以 [gradle.properties](../gradle.properties) 的 `version` 为准。构建版本不代表已发布下载，Beta 不等于稳定版。后续编号仅为示例，不代表承诺的发布日期。

**`1.0.0-beta.10` 是破坏性配置更新。** 后端不再读取或迁移 Beta.9 及更早版本的目录、菜单和托管 ZIP。请停服完整备份，使用空目录生成新配置。不要清库或手改基线。

Beta.10 是计划中的最后一次破坏性更新，也是首个正式版的候选构建。到 `1.0.0` 原则上只修复验收问题，不再改变目录、存储和公开接口的兼容边界。正式版后维护受支持的无损升级路径。

## 服主升级前看什么

先核对[更新记录](../CHANGELOG.md)和[升级窗口](UPGRADE.md#升级窗口)，在隔离副本演练。群组服的代理与所有后端使用**同一份通用 JAR**。回退时同时还原匹配的程序、配置和数据。

## 如何选版本号

采用 `主版本.次版本.修订号`，测试构建追加 `-阶段.编号`。参考[语义化版本 2.0.0](https://semver.org/lang/zh-CN/)。稳定版发布后，兼容修复升修订号，兼容的新增功能升次版本，不兼容的公开契约变更升主版本。公开 API 先标记弃用并提供替代方案，最早在下一主版本移除。

测试阶段曾重建 Beta.9：旧 `1.0.0-beta.9` 已撤回，新包沿用编号但不沿用旧数据基线。请以[发行摘要和目录标识](UPGRADE.md#升级窗口)区分。两种 Beta.9 目录都不能原地升级至 Beta.10。

## 发布阶段与构建编号

公开通道支持 `alpha`、`beta`、`rc` 和无后缀的正式版，阶段可以跳过。同一目标版本、同一阶段内编号递增，不补零；换阶段重新从 1 开始。内部构建不写成公开升级路径。已经分发的完整版本号不能用于不同内容。

`/yd version` 查询版本和 API 级别。通用 JAR 的清单记录 `Build-Revision` 和 `Build-Run`，本地构建标记为 `local`。匹配版本的标签触发构建、数据库与 Redis 集成测试及发行包校验，通过后只创建发行草稿。正式发布前需单独完成[实服验收](../CONTRIBUTING.md#准备发布)。

[全部发行版本](https://github.com/Chun2919089965/YiyunDomain/releases)中每版只附一个通用 JAR，SHA-256 见发行正文。Alpha、Beta 和 RC 标记为预发布版，不占用 Latest；发布正式版时，工作流按版本号将最高的已发布正式版设为 Latest。插件的[更新通道](CONFIGURATION.md#版本检查)从发行列表筛选，不依赖 Latest。附属作者可从对应标签[构建 API](api/getting-started.md)。

## 兼容性分别管理

| 对象 | `1.0.0-beta.10` 候选基线 | 变更规则 |
| --- | --- | --- |
| 插件与 `yiyundomain-api` | 同一完整版本号，API 级别 1 | Beta 阶段使用目标构建重新编译并验证附属 |
| 数据库 | 结构 `V1` | 分发后只新增连续迁移脚本，禁止改写旧脚本或复用编号 |
| 后端、代理、语言与 GUI 文件 | `schema-version: 1` | 各文件独立管理，只在结构变化时调整，说明备份与升级方式 |
| 领地 JSON | `type: yiyundomain:v1/domains`，`format: 1` | 导入同时校验类型和版本，不能替代整库备份 |
| 跨服通信 | `yiyundomain:v1/network`，协议 1 | 不兼容的消息或握手变更需升协议号，见[群组服部署](NETWORK.md) |
| 运行环境 | Paper / Folia `26.1.2+`、Java 25、可选 Velocity 4.x | 单独列出支持范围，不把游戏版本拼进插件版本号 |

后端的 `data/baseline.txt`（代理仍为 `baseline.txt`）和 `YiyunDomainApi.baseline()` 都是 `yiyundomain-v1`。此前相同数字不表示兼容：数据库以 V1 脚本校验和核验，网络和 JSON 再核对独立格式标识。

附属可用 `YiyunDomain.api().diagnostics().version()` 读取插件版本用于诊断。新构建提供 `apiLevel()` 和 `capabilities()`，接入前请核对[公开 API](API.md)和实际目标构建。

## 通往首个稳定版

| 目标 | 重点 |
| --- | --- |
| `1.0.0-beta.10` | 预发布候选，验证全新安装、拒绝旧目录、数据保护、恢复、经济一致性及附属兼容 |
| `1.0.0` | 完成 Docker 全量测试和实服验收后直接发布正式版，不另排 RC |

在 Docker 可用的干净环境执行 `./gradlew --rerun-tasks verifyPublicSources build releaseBundle`，不得排除测试或复用旧报告。核实 MySQL、MariaDB、PostgreSQL 与 Redis 用例实际运行且无失败、无跳过；仅编译通过或本地非容器回归不算正式验收。

发布 `1.0.0` 前，应在 Paper、Folia 和 Velocity 群组环境验证核心保护、交易与租赁、跨服断线恢复；用备份副本演练升级和回退；明确公开 API 的兼容范围，并提供可执行的安装、升级和故障处理说明。无需等所有规划功能完成。
