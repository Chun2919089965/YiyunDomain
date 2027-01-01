<p align="center">
  <img src="docs/assets/banner.svg" alt="YiyunDomain · 立体领地边界内的公寓、商铺与农田" width="100%">
</p>

<h1 align="center">逸云领地 · YiyunDomain</h1>

<p align="center">
  <strong>面向 Paper 与 Folia 的开源 Minecraft 领地保护插件，支持 Velocity 群组服。</strong><br>
  按建筑形状圈地，按楼层分配权限，在网页地图上展示公开房源。
</p>

<p align="center">
  <a href="https://github.com/Chun2919089965/YiyunDomain/releases/latest"><img src="https://img.shields.io/badge/正式版-1.0.1-227960?style=for-the-badge" alt="下载 1.0.1 正式版"></a>
  <a href="https://github.com/Chun2919089965/YiyunDomain/releases"><img src="https://img.shields.io/badge/查看全部版本-31577d?style=for-the-badge" alt="查看全部版本与发行日志"></a>
</p>

<p align="center">
  <a href="docs/GETTING-STARTED.md"><img src="https://img.shields.io/badge/Minecraft-26.1.2%2B-227960" alt="Minecraft 26.1.2+" height="18"></a>
  <a href="docs/GETTING-STARTED.md#安装单服"><img src="https://img.shields.io/badge/Java-25-b75e24" alt="Java 25" height="18"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/plugin-GPLv3-31577d" alt="插件本体 GPLv3" height="18"></a>
  <a href="yiyundomain-api/LICENSE"><img src="https://img.shields.io/badge/API-MIT-31577d" alt="公共 API MIT" height="18"></a>
</p>

<p align="center">
  简体中文 · <a href="README.en.md">English</a> · <a href="CHANGELOG.md">更新日志</a> · <a href="docs/VERSIONING.md">版本规划</a> · <a href="#贡献者">贡献者</a><br>
  <a href="docs/GETTING-STARTED.md"><strong>快速开始</strong></a> · <a href="docs/FEATURES.md">图文介绍</a> · <a href="docs/README.md"><strong>文档中心</strong></a> · <a href="docs/UPGRADE.md#升级窗口">升级与回退</a> · <a href="docs/API.md">开发者 API</a>
</p>

> [!IMPORTANT]
> **[1.0.1 正式版 · 硫方怪保护修复](https://github.com/Chun2919089965/YiyunDomain/releases/tag/v1.0.1)**　修复烟花越权引爆和拒绝装桶后硫方怪消失的问题。[从 1.0.0 升级](docs/UPGRADE.md#从-100-升级)只需停服备份、全网换包，无需迁移数据或重置菜单。更早版本请[按来源版本升级](docs/UPGRADE.md#升级窗口)，Beta.10 仍需[更新中英文页面](docs/UI.md#从-beta10-更新菜单)。

| 我想… | 第一步 | 接下来 |
| --- | --- | --- |
| 在游戏里圈地 | [用金锄选两个角](docs/GETTING-STARTED.md#用金锄圈地) | [拼接区域、分楼层](docs/REGIONS.md#先选对操作) · [邀请成员](docs/COMMANDS.md#团队与授权) |
| 开一台新服 | [安装通用 JAR](docs/GETTING-STARTED.md#安装单服) | [配置价格与限额](docs/CONFIGURATION.md#经济配置) · [检查保护](docs/GETTING-STARTED.md#验证与管理) |
| 管理已有服务器 | [打开管理面板](docs/COMMANDS.md#管理与诊断) | [备份与恢复](docs/UPGRADE.md#sqlite-备份) · [跨服部署](docs/NETWORK.md) · [排查故障](docs/FAQ.md) |

## 核心特性

<table>
  <tr>
    <td align="center" width="220"><strong>196 项</strong><br><a href="yiyundomain-paper/src/main/resources/rules/flags">可配置保护规则</a></td>
    <td align="center" width="220"><strong>32 层</strong><br><a href="docs/REGIONS.md#子领地与楼层">单次分层上限</a></td>
    <td align="center" width="220"><strong>256 块</strong><br><a href="docs/REGIONS.md#领地分组">每组领地上限</a></td>
    <td align="center" width="220"><strong>4 款</strong><br><a href="docs/MAPS.md">内置地图适配</a></td>
  </tr>
</table>

- **空间管理**　[多区域领地](docs/REGIONS.md)可以拼成 L 形、切出公共道路；子领地可以按楼层批量创建。跨世界的领地也能组合管理，产权互相独立。
- **精细保护**　用[权限角色和模板](docs/FEATURES.md#权限与环境保护)区分访客、店员和建筑师。可以允许顾客开门，却禁止翻箱子，还能拦截跨界漏斗、活塞和流体。
- **成员与授权**　用 `/yd access` 管理玩家团队、领地分组与角色，查看授权来源或预览撤销结果。管理权限和游戏行为分开判断，[箱子与对话框](docs/UI.md)共用同一套校验。
- **可视化编辑**　用金锄推拉选区，预览费用差额，已有区域一次保存，新建草稿支持 100 步撤销与重做。[相邻区域共用外框](docs/BORDERS.md)，内部接缝和地形描边可单独设置。
- **交易与租赁**　[挂牌出售领地或出租独立子领地](docs/TRADING.md)，支持定向邀请、押金托管、自动续租预算、宽限期与退租结算。
- **网页地图**　[BlueMap 按真实高度分层显示](docs/MAPS.md)，squaremap、Dynmap、Pl3xMap 展示平面轮廓。扩地与切除会同步到公开图层，无需额外桥接插件。
- **群组服与运维**　[跨服查询、传送与共享额度](docs/NETWORK.md)，支持断线对账、闲置归档、修改历史和[从 Dominion 或 Residence 迁移领地](docs/STORAGE.md#从-dominion-或-residence-导入)。

<p align="center">
  <a href="docs/FEATURES.md"><img src="docs/assets/claims.svg" alt="从左到右：给道路留出缺口的多区域领地、按高度分层的子领地、跨世界组合管理的三块独立领地" width="100%"></a><br>
  <a href="docs/FEATURES.md"><strong>查看图文功能介绍 →</strong></a>
</p>

## 安装与兼容

1. **准备环境**　Java 25，Paper 或 Folia 26.1.2+。从[发行页面](https://github.com/Chun2919089965/YiyunDomain/releases)下载通用 JAR，核对正文中的 SHA-256。
2. **停服安装**　把 JAR 放入 `plugins/` 后启动。首次启动需要下载缺少的运行库。单服默认使用 SQLite，不必另装数据库。
3. **验证保护**　管理员执行 `/yd admin doctor`，普通玩家执行 `/yd`。圈好第一块地后，请非成员尝试被禁止的操作，确认保护实际生效。

日常修改用 `/yd admin config check` 校验，`/yd admin reload preview` 预览，再执行 `/yd admin reload`。修改 [storage.yml](yiyundomain-paper/src/main/resources/storage.yml) 中的数据库或跨服连接后需重启。

| 可选集成 | 用途 |
| --- | --- |
| [Velocity 4.x](docs/NETWORK.md) | 代理与后端使用同一份 JAR，后端共享 MySQL、MariaDB 或 PostgreSQL。 |
| [Vault / VaultUnlocked](docs/TRADING.md) | 对接经济服务。群组服启用收费时，各服需共享余额。 |
| [CraftEngine](docs/CONFIGURATION.md#craftengine-与界面素材) | 自定义圈地工具、家具交互和菜单素材。默认界面无需资源包。 |
| [PlaceholderAPI / MiniPlaceholders](docs/PLACEHOLDERS.md) | 57 个固定变量与 5 类动态变量，展示领地层级、剩余额度、交易和全服统计，也可做菜单条件判断。 |
| [bStats](docs/CONFIGURATION.md#bstats-使用统计) | 后端基础使用统计，默认开启。将 `config.yml` 中的 `bstats.enabled` 设为 `false` 后重载即可关闭。 |

[安装与验证](docs/GETTING-STARTED.md) · [命令与权限](docs/COMMANDS.md) · [配置指南](docs/CONFIGURATION.md) · [常见问题](docs/FAQ.md) · [性能与调优](docs/PERFORMANCE.md)

## 开发者 API

只需在编译时依赖 [yiyundomain-api](yiyundomain-api/README.md)。例如，技能插件可以在允许读取玩家与方块的线程中，检查目标方块是否允许破坏：

```java
boolean allowed = YiyunDomain.paper().check(player, block, Flags.BREAK);
```

可以[注册自定义权限](docs/api/queries.md#自定义-flag)、[监听领地事件](docs/api/events.md)、[原子提交多项修改](docs/api/editing.md#原子修改与并发)，或通过[公开地图 API](docs/api/maps.md)为其他地图订阅经过隐私过滤的领地变更，无需访问内部数据库。

[接入第一个插件](docs/api/getting-started.md) · [API 索引](docs/API.md) · [可编译示例](docs/examples) · [地图订阅示例](docs/examples/PublicMapIndex.java)

## 构建

在仓库根目录使用 JDK 25 运行 `./gradlew universalJar`，Windows 使用 `.\gradlew.bat universalJar`。当前源码生成 `build/libs/YiyunDomain-1.0.1.jar`。只构建插件无需 Docker；完整测试及公开源码打包见[本地构建](CONTRIBUTING.md#本地构建)。

## 参与贡献

欢迎提交代码、修正文档或分享能够复现问题的最小示例。涉及越权、资金异常或数据泄露的情况，请[私下报告](SECURITY.md)。

[报告故障](https://github.com/Chun2919089965/YiyunDomain/issues/new?template=bug_report.md) · [提出建议](https://github.com/Chun2919089965/YiyunDomain/issues/new?template=feature_request.md) · [贡献指南](CONTRIBUTING.md) · [提交变更](CONTRIBUTING.md#提交变更)

## 贡献者

<p align="center">
  感谢每一位为逸云领地提交代码、测试、翻译与文档的贡献者。<br><br>
  <a href="https://github.com/Chun2919089965/YiyunDomain/graphs/contributors"><img src="https://contrib.rocks/image?repo=Chun2919089965/YiyunDomain" alt="逸云领地 GitHub 贡献者头像墙"></a><br>
  <a href="https://github.com/Chun2919089965/YiyunDomain/graphs/contributors">查看全部贡献者 →</a>
</p>

**特别鸣谢**　感谢提供测试服、复现边界问题、协助核对地图显示和反馈兼容性的服主、玩家与插件作者。没有提交代码，也可以[参与测试与反馈](CONTRIBUTING.md#反馈问题)。

<p align="center">
  <a href="https://github.com/Chun2919089965/YiyunDomain/stargazers"><img src="https://img.shields.io/github/stars/Chun2919089965/YiyunDomain?style=flat&amp;color=167766" alt="GitHub Stars"></a>
  <a href="https://github.com/Chun2919089965/YiyunDomain/forks"><img src="https://img.shields.io/github/forks/Chun2919089965/YiyunDomain?style=flat&amp;color=167766" alt="GitHub Forks"></a>
  <a href="https://github.com/Chun2919089965/YiyunDomain/graphs/contributors"><img src="https://img.shields.io/github/contributors/Chun2919089965/YiyunDomain?style=flat&amp;color=167766" alt="GitHub 贡献人数"></a><br>
  <a href="https://www.star-history.com/#Chun2919089965/YiyunDomain&amp;Date">Star History</a> · <a href="https://contrib.rocks">头像墙由 contrib.rocks 生成</a>
</p>

---

<p align="center">
  作者 <a href="https://github.com/Chun2919089965"><strong>CHL_chun</strong></a> · 本体 <a href="LICENSE">GPLv3</a> · 公共 API <a href="yiyundomain-api/LICENSE">MIT</a>
</p>
