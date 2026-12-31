# 参与逸云领地

[项目首页](README.md) · [文档中心](docs/README.md) · [开发者 API](docs/API.md) · [安全报告](SECURITY.md)

文档修正、最小复现、兼容性报告和代码贡献都很有帮助。涉及世界数据、权限判定或交易流程的修改，请先说明希望解决的实际场景。

## 反馈问题

遇到异常请使用[故障反馈模板](https://github.com/Chun2919089965/YiyunDomain/issues/new?template=bug_report.md)。如果希望增加玩法或扩展接口，请用[功能建议模板](https://github.com/Chun2919089965/YiyunDomain/issues/new?template=feature_request.md)描述实际场景和期望行为。

- 说明插件完整版本号（含测试阶段和编号）、服务端与构建号、Java 版本、是否为 Folia、是否经过代理，以及相关插件和数据库类型。自行构建时请附 Git 提交或 CI 构建记录。
- 给出从干净环境开始的最短步骤、预期结果、实际结果和复现频率。地图问题请附适配器、显示模式和脱敏后的 `/yd admin map status`。
- 日志请保留首个异常及关联堆栈，去除密码、密钥、玩家隐私、真实地址与连接串。不要上传整库、世界存档或整份服务器配置。
- 若问题可导致未授权访问、资金异常或数据泄露，请先[私下报告](SECURITY.md)，不要在公开 Issue 中提供利用细节。

## 本地构建

使用 JDK 25，在仓库根目录执行。Windows 将 `./gradlew` 改为 `.\gradlew.bat`。首次构建需要下载依赖以及 Paper 开发包。

| 命令 | 用途 |
| --- | --- |
| `./gradlew universalJar` | 在 `build/libs/` 生成 Paper、Folia、Velocity 通用 JAR |
| `./gradlew :yiyundomain-core:test` | 针对单个模块运行测试，模块名可替换 |
| `./gradlew :yiyundomain-api:compileDocExamples :yiyundomain-api:javadoc` | 编译文档示例与 API 参考 |
| `./gradlew :yiyundomain-api:verifyApiSurface -PapiBaseline=旧版API.jar` | 核对已有公开类型、字段、方法描述符和新增抽象方法。路径相对根项目或使用绝对路径；指定该参数后 `build` 也会执行。不代替泛型、行为与实服兼容测试。 |
| `./gradlew :test --tests '*DocumentationTest'` | 检查公开源码包中的文档、链接、版本与协议 |
| `./gradlew build` | 构建、单元与性质测试、架构检查、覆盖率报告 |
| `./gradlew publicSources` | 在 `build/distributions/` 生成可独立构建的公开源码 ZIP |
| `./gradlew verifyPublicSources` | 仅在 Git 工作区运行，逐文件核对当前候选文件与公开源码 ZIP 的路径和内容 |
| `./gradlew build releaseBundle` | 在 `build/release/<版本>/` 汇集插件、源码、API、Maven 目录、依赖与 SHA-256 清单；不上传，不创建标签 |

完整构建需要可用的 Docker 环境。没有 Docker 时，外部数据库容器测试会跳过，Redis 集成测试会失败。仅改动文档时，可单独运行以下检查，无需启动容器：

```sh
./gradlew :test --tests '*DocumentationTest' :yiyundomain-api:compileDocExamples :yiyundomain-api:javadoc
```

报告结果时请区分通过、跳过和未运行。公开 CI 运行构建和回归测试，只上传插件 JAR。涉及游戏行为的修改请在隔离的 Paper 或 Folia 服务器上按[安装与验证](docs/GETTING-STARTED.md#验证与管理)复测。涉及跨服或地图时，另行核对[节点连接](docs/NETWORK.md#连接检查)和[地图显示](docs/MAPS.md#运维与验证)。

### 冻结构建验收

功能冻结期间遵循[兼容边界](docs/VERSIONING.md)，不要改写已发布的 V1 迁移。使用独立检出的工作区、可用的 Docker 和上一公开版本的 API 包或通用 JAR。先核实基准文件来源及摘要，再把示例路径替换为实际路径：

```sh
./gradlew --no-build-cache --rerun-tasks verifyPublicSources build releaseBundle -PapiBaseline=/path/to/previous.jar
```

| 检查位置 | 必须确认 |
| --- | --- |
| `yiyundomain-storage/build/test-results/test/` | `MysqlStoreTest`、`MariadbStoreTest`、`PostgresqlStoreTest` 均有本轮结果，测试数大于零，失败、错误、跳过均为零 |
| `yiyundomain-network/build/test-results/test/` | `TransportTest` 的 `redisDeliversToEveryoneAndReconnects` 实际执行并通过 |
| `build/release/<版本>/` | 逐项核对 `SHA256SUMS`，解压源码到空目录，独立构建通用 JAR 和 API 包 |

保留本轮报告与 JAR 摘要。改动后重新验收；容器结果不能替代[同包实服与升级回退演练](docs/VERSIONING.md#通往首个稳定版)。

## 代码导览

| 模块 | 职责 |
| --- | --- |
| [api](yiyundomain-api/README.md) | 独立发布的公共类型、接口与 Paper 事件，不依赖本体实现 |
| [core](yiyundomain-core/README.md) | 领地模型、空间索引、规则与不可变快照 |
| [storage](yiyundomain-storage/README.md) | JDBC、数据库迁移、账本与历史 |
| [network](yiyundomain-network/README.md) | 代理中转、Redis、数据库轮询与对账 |
| [paper](yiyundomain-paper/README.md) | Paper / Folia 入口、命令、界面、保护和扩展实现 |
| [map](yiyundomain-map/README.md) | 基于公共地图 API 的内置适配器 |
| [nms](yiyundomain-nms/README.md) | 版本选择、原生能力与降级路径 |
| [velocity](yiyundomain-velocity/README.md) | 代理端目录、中转和管理命令 |

## 提交变更

1. 一次处理一个问题。先复现，再用相关模块的最小测试验证。保持[架构边界](src/test/java/cn/chlchun/yiyundomain/ArchitectureTest.java)，不要在玩家或区域线程阻塞等待。
2. 改动公共接口时同步更新 Javadoc、[API 指南](docs/API.md)和示例。改动配置时说明默认值、旧配置行为和重启要求。数据库结构变更新增迁移，不修改已发布脚本。
3. 新增公开文档时更新[文档中心](docs/README.md)与 `build.gradle.kts` 的 `publicSources` 清单。使用相对链接，按下方规则检查提交范围。
4. 在 PR 中写明验证命令、结果、未覆盖环境和兼容性风险。视觉变化可附真实截图，性能变化请注明[对照环境](docs/PERFORMANCE.md)。

## 公开文件范围

仓库保留构建脚本与 Gradle Wrapper、插件和 API 源码、默认资源、迁移脚本、自动化回归测试及其共享数据、示例、使用文档和协作模板。GitHub Release 只附通用插件 JAR。完整 `releaseBundle` 仍用于验证，API、Javadoc、本地 Maven 仓库、源码 ZIP 和校验清单不作为发行附件，也不提交到源码仓库。

实服自动化、测试插件、性能基准、实验代码、原始报告和私人笔记请放在仓库外或根目录的 `.internal/`。不要提交真实配置、凭据、数据库、服务器目录或运行日志。示例只使用占位符；不要把真实配置复制到 `src/main/resources/`，它会进入插件 JAR。

提交前运行 `./gradlew verifyPublicSources`。检查以磁盘现状为准，包括 Git 跟踪且仍存在的文件和未忽略的新文件。发现差异时，先确认文件是否应该公开，再决定调整清单还是移出工作区。该检查不审计暂存区或历史提交；请另行检查 `git diff --cached` 和即将推送的历史。`.gitignore` 不能让已跟踪的内容保密。

## 准备发布

1. 按[版本号与发布规划](docs/VERSIONING.md)选定目标版本和阶段编号。不得覆盖已分发的不同构建；普通文档修正无需单独提升插件版本。
2. 在 [gradle.properties](gradle.properties) 修改 `version`，同步中英文首页的源码构建示例、[安装指南](docs/GETTING-STARTED.md)、[升级指南](docs/UPGRADE.md)、[地图指南](docs/MAPS.md)、[API 索引](docs/API.md)和[依赖示例](docs/api/getting-started.md)。历史记录保留原编号，首页链接到发行列表，不直接绑定可能撤回的附件。
3. 在[更新记录](CHANGELOG.md)新增 `## 版本号`（不带 `v`）。前三个非空行供游戏内提醒，用简短纯文本分别写本版亮点、运行环境、从上一版升级的操作。随后用 `### 图标 主题` 分组，每组列出用户可见的变化、默认值和必要操作，配置对照可用短表格。只写公开版本间的升级差异，不重复无关的历史说明。工作流提取到 `### 兼容与回退` 或下一版本标题为止，自动追加下载、校验码和文档导航；提取范围内不要使用相对链接。`### 兼容与回退` 中另列数据库、JSON、配置、附属 API、跨服协议与回退步骤。
4. 核对[公开文件范围](#公开文件范围)，执行[构建和文档检查](#本地构建)。将源码 ZIP 解压到空目录，在不依赖原仓库的情况下重新构建，核对通用 JAR、API 包和源码的版本。记录测试范围、未覆盖环境及对应提交，便于复现。
5. 推送同版本的 `v` 标签后，工作流校验完整构建，只创建带一个 JAR 的草稿，自动填入中文摘要、下载链接、文档和 SHA-256。发布前在隔离环境使用同一构建验证 Paper、Folia 与 Velocity，检查领地保护、交易、重启恢复和跨服同步。确认已知问题和预发布标记后再人工发布。
6. 匿名下载并核对 SHA-256 后，再同步中英文首页的版本徽章和阶段文字。测试版下载以发行列表中的对应标签为准，不依赖 `/releases/latest`。已有稳定版时不要将默认稳定下载入口替换为预发布版。

## 贡献者与鸣谢

[首页头像墙](README.md#贡献者)由 contrib.rocks 根据[公开仓库的贡献记录](https://github.com/Chun2919089965/YiyunDomain/graphs/contributors)生成，不必另提 PR 添加头像。中英文首页共用同一份名单，更新可能有延迟。

提供测试环境、兼容性验证或复现材料也值得感谢。如希望在「特别鸣谢」中署名，请在相关 Issue 或 PR 中说明希望公开的昵称和贡献内容。为他人提名时，请先征得本人同意，不要提交私人联系方式或服务器地址。

本体使用 [GPLv3](LICENSE)，公共 API 模块使用 [MIT](yiyundomain-api/LICENSE)。保留现有授权声明，不把本体实现复制进 API。
