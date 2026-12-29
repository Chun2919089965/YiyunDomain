# 更新记录

[项目首页](README.md) · [版本号与发布规划](docs/VERSIONING.md) · [升级与备份](docs/STORAGE.md#启用与备份) · [开发者 API](docs/API.md)

## 1.0.0-beta.7

管理员进服时，超过一小时的版本信息会在后台刷新。
游戏内用一张卡片展示版本变化和更新摘要，可直接打开发行页。
检查失败时可以看到原因和重试时间，不再需要先翻服务端日志。

### 🔔 什么时候会收到提醒？

| 场景 | 默认行为 |
| --- | --- |
| 启动服务器 | 10 秒后首次检查，成功后每 6 小时再查 |
| 管理员进服 | 缓存满 60 分钟时异步刷新，多人同时进服只查一次 |
| 再次遇到同一版本 | 每位管理员 12 小时内只自动提醒一次，新版本单独提醒 |
| GitHub 暂时不可用 | 从 5 分钟开始逐步延长重试间隔，进服不会反复请求 |

### 💬 聊天栏里直接处理

- **查看更新日志**：默认展示 3 条摘要，点击可展开至 8 条。过滤表格、下载区和 Markdown 标记。
- **前往下载**：打开对应版本的 GitHub 发行页面。插件不会自动下载或替换文件。
- **忽略此版本**：只跳过卡片对应的版本。用 `/yd admin update unignore` 撤销最近一次忽略。

### 🛠 升级与检查

从 Beta 6 升级：停服备份，替换代理和全部后端的通用 JAR，重启即可。无需迁移数据库。运行环境：Java 25 · Paper / Folia 26.1.2+ · 可选 Velocity 4.x。

> **已有配置会保留。** 后端 `config.yml` 中的 `updates.enabled` 和 `notify-admins` 都要开启，拥有 `yiyundomain.admin` 的玩家才会自动收到提醒。想使用新的定时默认值，可将 `startup-delay-seconds` 设为 `10`、`interval-hours` 设为 `6`，执行 `/yd admin reload`。

用 `/yd admin update status` 核对设置和检查时间，或执行 `/yd admin update check` 立即检查。新增的 `join-refresh-minutes` 和 `remind-hours` 设为 `0` 可分别关闭进服刷新和重复提醒。

### 兼容与回退

数据库 V1、配置 V1、跨服协议 1、领地 JSON 格式 1 和 API 级别 1 不变。详见[版本检查](docs/CONFIGURATION.md#版本检查)和[升级窗口](docs/UPGRADE.md#升级窗口)。回退时停服并恢复同一时间点的程序、配置和数据。

## 1.0.0-beta.6

计分板可以显示完整领地路径、剩余额度和可见报价。PlaceholderAPI 与 MiniPlaceholders 现支持 57 个固定变量和 5 类动态变量。

运行环境：Java 25 · Paper / Folia 26.1.2+ · 可选 Velocity 4.x

从 Beta 2～5 升级：停服备份，替换代理和全部后端的通用 JAR 并重启，无需迁移数据库。手动配置过大小写不同的同名档案时，请先合并。

### 🧭 计分板与菜单

| 想展示什么 | PlaceholderAPI 示例 | 示例结果 |
| --- | --- | --- |
| 玩家所在的位置 | `%yiyundomain_domain_or_wilderness%` | 花店 / 荒野 |
| 从主城到店铺的完整路径 | `%yiyundomain_domain_path%` | 主城 / 商业街 / 花店 |
| 当前档案还可圈几块地 | `%yiyundomain_owned_remaining%` | `7` |
| 玩家能否破坏方块 | `%yiyundomain_can_raw_build.break%` | `true` |
| 本服公开出售数量 | `%yiyundomain_server_for_sale%` | `12` |

- **两种写法，同一结果**：例如 MiniPlaceholders 使用 `<yiyundomain_domain_path>` 和 `<yiyundomain_can_raw:build.break>`。安装所需的占位符插件即可，无需另装扩展。
- **按查看者显示**：定向报价仅指定玩家可见，租期和到期时间仅产权人与承租人可见。菜单条件可用布尔值、纯数字和不随语言变化的身份标识。
- **全局展示**：7 个变量不需要在线玩家，可用于主城全息显示。统计复用内存快照，解析时不查询数据库。

### 🛠️ 服主设置

原有 `domain` 在荒野仍返回空文本。要显示荒野名称，请使用 `domain_or_wilderness`。后端 `config.yml` 的 `placeholders` 可调整荒野名称、无父级提示、无限标记、允许与拒绝文本及日期格式。执行 `/yd admin reload` 即可生效。

### 🔧 从上个公开测试版升级

- 修复连续重载后出现翻译键、Velocity 查询新领地时世界名为 `?` 或按世界搜索遗漏的问题。
- `/yd admin limits create VIP` 现可直接使用大写档案名，统一保存为 `vip`。启动面板集中展示保护状态，自动检查更新默认开启，已有关闭设置保留。

### 兼容与回退

数据库 V1、配置 V1、跨服协议 1、领地 JSON 格式 1 和 API 级别 1 不变。详见[占位符对照表](docs/PLACEHOLDERS.md)和[升级窗口](docs/UPGRADE.md#升级窗口)。回退时停服，恢复同一时间点的程序、配置和数据。

## 1.0.0-beta.5

新版启动面板集中显示领地保护状态。后端默认检查更新，已有的关闭设置保持不变。

运行环境：Java 25 · Paper / Folia 26.1.2+ · 可选 Velocity 4.x

从 Beta 4 升级：停服备份后替换通用 JAR 并重启，无需迁移数据库或重建配置。

### 🎨 一眼看清启动状态

- **后端**：渐变 YD 标识旁显示版本和运行环境。领地数、限制档案和存储类型集中展示，跨服和插件接入信息按需显示。
- **保护提醒**：仅观察、暂停修改和配置回退会明确标出。依赖下载和接入成功信息合并显示，警告和错误照常保留。
- **代理**：Velocity 显示中转方式，并区分 Redis 正在连接和中转已就绪两种状态。

| 想看到什么 | `logging` 设置 |
| --- | --- |
| 默认面板、单行摘要或详细诊断 | `startup: STANDARD` / `MINIMAL` / `DETAILED` |
| 去掉方块字标和框线 | `ascii: false` |
| 关闭面板配色 | `colors: false` |

后端修改 `advanced/settings.yml`，代理修改 `config.yml`。下次启动生效，重载不会重复打印面板。

### 🔔 版本提醒

- 新安装或缺少开关的后端，默认在启动 **30 秒后**查询 GitHub Releases，成功后每 **24 小时**检查一次。只提醒，不自动下载或安装。
- 如果旧配置里是 `updates.enabled: false`，想收到提醒时请在后端 `config.yml` 中改为 `true`，再执行 `/yd admin reload`。用 `/yd admin update status` 可查看实际状态。

### 兼容与回退

数据库 V1、领地 JSON 格式 1、配置 V1、API 级别 1 和跨服协议 1 不变。群组服的代理与后端一起更新。跨版本升级请核对[升级窗口](docs/UPGRADE.md#升级窗口)。回退时停服并恢复同一时间点的程序、配置和数据，另行核对外部经济流水。

## 1.0.0-beta.4

修复 `/yd admin limits create VIP` 被误报为档案名无效的问题。档案名和父档案名不再区分大小写，命令统一生成小写文件名和默认权限。

运行环境：Java 25，Paper 或 Folia 26.1.2+，可选 Velocity 4.x。

从 `1.0.0-beta.3` 升级：停服备份，代理和后端一起更换通用 JAR，无需迁移数据库。若手动配置了仅大小写不同的同名档案或重复引用，请先合并。

### 限制档案

- `VIP`、`Vip` 和 `vip` 都对应 `limitations/vip.yml` 与 `yiyundomain.limit.vip`，重复创建不会覆盖文件。非法名称、保留名称 `default`、档案已存在和父档案未加载分别给出中英文提示。
- 父档案支持 Tab 补全。创建 `VIP` 并执行 `/yd admin reload` 后，可用 `/yd admin limits create SVIP VIP` 继承它。
- 手写的档案文件、`extends`、经济 `profiles` 和世界 `groups` 按同一个小写标识匹配。检查时指出大小写冲突，不自动改名或覆盖。世界名和自定义权限保留原样。

### 兼容与回退

数据库 V1、领地 JSON 格式 1、配置 V1、API 级别 1 和跨服协议 1 不变。升级后按[升级窗口](docs/UPGRADE.md#升级窗口)核对档案和经济配置。回退前停服，恢复同一时间点的程序、配置与数据，另行核对外部经济流水。旧版要求小写档案名，不能直接沿用新增的大写引用。

## 1.0.0-beta.3

修复配置或语言重载后出现 `yiyundomain.*` 翻译键，以及 Velocity 查询新领地时世界名显示为 `?`、按世界搜索漏掉领地的问题。

运行环境：Java 25，Paper 或 Folia 26.1.2+，可选 Velocity 4.x。

从 `1.0.0-beta.2` 升级：先停服备份，代理与所有后端一起更换通用 JAR。无需清库、重建配置或执行数据库迁移。

### 消息与重载

- `/yd admin reload` 和 `/yd admin lang reload` 共用常驻翻译源，成功重载时切换语言内容与投递配置。语言文件不变、出现未知配置项警告或连续重载时，前缀和消息仍能正常翻译。
- 修正上一版已知问题的触发条件：即使没有未知配置项，重复加载相同语言内容也可能触发。语言文件解析失败时继续使用原有翻译。

### Velocity 世界目录

- 领地增量只附带本次变更涉及的已知世界名称。代理收到领地即可在 `/ydnet info`、`/ydnet search` 和 `world:` 补全中使用这些名称。
- 新后端上线、恢复在线或收到缺少世界名的旧消息时，代理合并并限频补查目录，保留五分钟定期同步。

### 兼容与回退

数据库 V1、领地 JSON 格式 1、配置 V1、API 级别 1 和跨服协议 1 均不变。增量中的世界名称为可选字段，仍可读取旧发件箱。附属请用对应版本 API 重新编译验证。按[升级窗口](docs/UPGRADE.md#升级窗口)检查保护和跨服查询；如需回退，先停服并恢复同一时间点的程序、配置与数据，另行核对外部经济流水。

## 1.0.0-beta.2

逸云领地首个公开 Beta，支持多区域圈地、楼层分权、领地交易与跨服同步。

运行环境：Java 25，Paper 或 Folia 26.1.2+，可选 Velocity 4.x。

**本版重点**

- 已有区域一次确认即可保存。箱子菜单和原生对话框的布局与文字可独立定制。
- `economy.yml` 集中管理价格与优惠，`storage.yml` 统一配置数据库和跨服通信。修复 MySQL 8.4 初始化时的手续费约束问题。
- `config.yml` 中自动检查更新默认关闭，后端 bStats 统计默认开启，可将 `bstats.enabled` 设为 `false` 后重启关闭。

**已知问题**

- 配置含未知选项时执行 `/yd admin reload`，部分消息可能显示为 `yiyundomain.*` 翻译键。请按控制台警告修正配置并完整重启后端。
- 新建领地后立即在 Velocity 查询，世界名可能显示为 `?`，请在后端核对位置。

### 安装与验证

1. 准备 Java 25 和 Paper 或 Folia 26.1.2+。服主只需将 `YiyunDomain-1.0.0-beta.2.jar` 放入 `plugins/`，无需安装 API 包。使用 Velocity 4.x 时，代理和所有后端请使用同一份 JAR。
2. 首次启动会下载缺少的运行库。单服默认使用 SQLite；群组服请先按[部署指南](docs/NETWORK.md)配置共享数据库和通信方式。
3. 执行 `/yd admin config check` 和 `/yd admin doctor`，再用 `/yd` 打开菜单。建议按[快速开始](docs/GETTING-STARTED.md)在隔离环境中验证圈地、访客权限和重启后的数据。

### 领地与交互

- **领地与保护**：支持二维、三维、多区域领地与组合，提供成员身份、访客和环境权限、临时授权、边界预览、回收站及地图隐私设置。
- **范围编辑**：箱子菜单和原生对话框统一提供确认、取消、撤销、重做与世界调整。已有领地的单块范围在调整页直接保存；新建多区域领地仍可预览、保留或放弃创建草稿。
- **[界面与语言](docs/UI.md)**：两种界面各自按页面定制文字、布局、列表和按钮状态，支持公共组件和地区覆盖。非界面消息改用分模块 YAML，支持投递设置、独立检查与重载。
- **[网页地图](docs/MAPS.md)**：内置 BlueMap、squaremap、Dynmap、Pl3xMap 适配器。BlueMap 可按高度展示不同楼层，平面地图展示领地轮廓。

### 服主管理与兼容性

- **[存储配置](docs/STORAGE.md)**：支持 SQLite、MySQL、MariaDB 和 PostgreSQL。后端 `storage.yml` 统一管理数据库、连接池和跨服通信，修改后重启。代理配置独立。
- **MySQL 8.4**：将手续费与交易金额的跨列检查改为表级约束，避免初始化交易表时因列级 `CHECK` 引用其他列而失败。
- **[经济配置](docs/CONFIGURATION.md#经济配置)**：`economy.yml` 统一管理世界单价、档案待遇和传送费。沿用限制档案继承链，提供带备份的旧配置迁移、费率来源查询与按格数试算 API。
- **交易与运维**：提供出售、出租、续租、账务复核、配置预检与恢复、SQLite 定时备份和离线整库复制。
- **[版本检查](docs/CONFIGURATION.md#版本检查)**：设置并入 `config.yml` 的 `updates`，默认不自动检查版本。支持自动选择发布通道、失败重试、管理员提醒、查看更新摘要及忽略指定版本。
- **[bStats 使用统计](docs/CONFIGURATION.md#bstats-使用统计)**：仅在 Paper / Folia 后端运行，项目 ID 为 `36345`。`config.yml` 中的 `bstats.enabled` 默认开启，设为 `false` 后重载即可关闭，同时遵循服务器全局开关。
- **群组服**：支持代理中转、Redis 和数据库轮询，Velocity 可按后端心跳限制接入。所有节点使用同一构建。
- **可选集成**：可通过 Vault 或 VaultUnlocked 对接经济服务，通过 CraftEngine 定制工具与界面素材，通过 PlaceholderAPI 或 MiniPlaceholders 展示领地信息。

### 附属开发与版本基线

- **附属开发**：[公共 API](docs/api/addons.md) 提供玩家私有文档、领地检索、统计、菜单与领地事件、权限变更订阅及报价调价。网页管理面板、收藏推荐和新手引导由附属实现，本体不内置这些功能。
- **版本基线**：数据库、后端和代理配置、跨服协议及领地 JSON 交换格式均从 1 开始，之后独立演进。

[发行页面](https://github.com/Chun2919089965/YiyunDomain/releases/tag/v1.0.0-beta.2)只附通用插件 JAR，正文提供 SHA-256 和构建记录。插件与 `yiyundomain-api` 版本均为 `1.0.0-beta.2`，公共 API 级别为 1。附属作者请从对应标签[构建 API](docs/api/getting-started.md)，重新编译并验证。
