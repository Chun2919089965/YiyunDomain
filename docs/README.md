<p align="center">
  <a href="../README.md"><img src="assets/logo.svg" alt="逸云领地" width="80"></a>
</p>

<h1 align="center">逸云领地 · 文档中心</h1>

<p align="center">
  <a href="GETTING-STARTED.md"><strong>快速开始</strong></a> · <a href="FEATURES.md">图文介绍</a> · <a href="COMMANDS.md">命令速查</a> · <a href="FAQ.md">常见问题</a> · <a href="../CHANGELOG.md">更新记录</a><br>
  <a href="#我是玩家">玩家</a> · <a href="#我是服主">服主</a> · <a href="#我是插件开发者">附属开发者</a> · <a href="#我想参与维护">维护者</a>
</p>

> [!TIP]
> 新服从[单服安装](GETTING-STARTED.md#安装单服)开始。已有领地先看[升级路径](UPGRADE.md#升级窗口)。如果遇到扣款或退款异常，请先[核对资金流水](UPGRADE.md#资金复核)，不要重复支付。

## 我是玩家

| 目标 | 从这里开始 | 继续了解 |
| --- | --- | --- |
| 圈第一块地 | [金锄操作](GETTING-STARTED.md#用金锄圈地) | [选错了如何撤销](REGIONS.md#首次圈地) · [尺寸与计费](REGIONS.md#限制与计费) |
| 拼接建筑、切出道路 | [多区域与子领地的区别](REGIONS.md#先选对操作) | [区域改名与扩缩](REGIONS.md#修改已有领地) · [瞄准选区](REGIONS.md#在世界中选择区域) |
| 让朋友一起建设 | [成员与授权](UI.md#成员与授权) | [团队、分组与角色](COMMANDS.md#团队与授权) · [飞行规则](CONFIGURATION.md#领地飞行) |
| 出租楼层或出售领地 | [创建独立楼层](REGIONS.md#子领地与楼层) | [上架和看房](TRADING.md#上架和看房) · [租期和续租](TRADING.md#租期和续租) |
| 调整显示 | [菜单快捷操作](UI.md#默认快捷操作) | [悬浮文字](BORDERS.md#悬浮文字) · [地形描边](BORDERS.md#地形描边) · [地图隐私](MAPS.md#图层和隐私) |

## 我是服主

| 场景 | 操作指南 |
| --- | --- |
| 安装与升级 | [环境及首启验证](GETTING-STARTED.md) · [按旧版本升级](UPGRADE.md#升级窗口) · [版本规划](VERSIONING.md) |
| 日常管理 | [管理面板与绕过](COMMANDS.md#管理与诊断) · [权限节点](COMMANDS.md#权限节点) · [更新提醒](CONFIGURATION.md#版本检查) |
| 配置规则 | [文件速查](CONFIGURATION.md#配置文件) · [世界与圈地方式](CONFIGURATION.md#按世界设置圈地方式) · [价格与折扣](CONFIGURATION.md#经济配置) · [重载](CONFIGURATION.md#重载与恢复) |
| 界面与联动 | [箱子、对话框与语言](UI.md) · [CraftEngine](CONFIGURATION.md#craftengine-与界面素材) · [占位符](PLACEHOLDERS.md) · [网页地图](MAPS.md) |
| 存储与迁服 | [数据库](STORAGE.md) · [离线整库复制](UPGRADE.md#离线整库复制) · [Dominion / Residence 导入](STORAGE.md#从-dominion-或-residence-导入) |
| 群组服 | [Velocity 与共享数据库](NETWORK.md) · [连接检查](NETWORK.md#连接检查) · [跨服运维](STORAGE.md#跨服与运维) |
| 备份与排障 | [SQLite 校验与恢复](UPGRADE.md#sqlite-备份) · [故障保护](UPGRADE.md#故障保护) · [资金与产权](TRADING.md#资金和产权) · [性能排查](PERFORMANCE.md) |

## 我是插件开发者

[API 索引](API.md) → [接入第一个插件](api/getting-started.md) → [生命周期与线程](api/extensions.md) → [可编译示例](examples)

| 读取与订阅 | 写入与扩展 |
| --- | --- |
| [查询领地与权限](api/queries.md) | [提交修改与处理并发](api/editing.md) |
| [监听领地事件](api/events.md) | [交易与租赁](api/trading.md) |
| [地图数据与隐私](api/maps.md) | [交互、跨服与诊断](api/integration.md) |
| [公开地图订阅示例](examples/PublicMapIndex.java) | [开发玩家功能附属](api/addons.md) |

## 我想参与维护

[贡献指南](../CONTRIBUTING.md) · [本地构建](../CONTRIBUTING.md#本地构建) · [发布验收](VERSIONING.md#通往首个稳定版) · [报告安全问题](../SECURITY.md) · [贡献者](../README.md#贡献者)

---

[返回项目首页](../README.md) · [English overview](../README.en.md)
