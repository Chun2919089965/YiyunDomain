# 更新记录

[项目首页](README.md) · [版本号与发布规划](docs/VERSIONING.md) · [升级与备份](docs/STORAGE.md#启用与备份) · [开发者 API](docs/API.md)

## 1.0.0-beta.2

逸云领地首个公开 Beta，支持多区域圈地、楼层分权、领地交易与跨服同步。

运行环境：Java 25，Paper 或 Folia 26.1.2+，可选 Velocity 4.x。

请先在测试服使用新目录和空库。早期开发数据即使同为 V1 也不能原地升级，新库不会自动保护旧领地。

**本版重点**

- 已有区域一次确认即可保存。箱子菜单和原生对话框的布局与文字可独立定制。
- `economy.yml` 集中管理价格与优惠，`storage.yml` 统一配置数据库和跨服通信。修复 MySQL 8.4 初始化时的手续费约束问题。
- `config.yml` 中自动检查更新默认关闭，后端 bStats 统计默认开启，可将 `bstats.enabled` 设为 `false` 后重启关闭。

**已知问题**

- 配置含未知选项时执行 `/yd admin reload`，部分消息可能显示为 `yiyundomain.*` 翻译键。请按控制台警告修正配置并完整重启后端。
- 新建领地后立即在 Velocity 查询，世界名可能显示为 `?`，请在后端核对位置。

### 安装与验证

**使用过早期测试构建？请先停服并完整备份。** 即使版本号同为 `1.0.0-beta.2` 或数据库同为 V1，也不能直接沿用首次公开测试前的数据库、备份包或领地 JSON。请按[隔离与恢复指南](docs/UPGRADE.md)使用新目录和空库。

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
