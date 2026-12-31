# 常见问题

[文档中心](README.md) · [快速开始](GETTING-STARTED.md) · [管理命令](COMMANDS.md#管理与诊断)

## 圈地与保护

**普通玩家不能执行 `/yd wand`，是不是不能圈地？**

不是。该命令默认给 OP 直接领取工具。普通玩家自行准备金锄即可；如果没有预览，核对 `config.yml` 的 `claim.tool.material`、玩家的 `yiyundomain.create` 和所在世界的规则。

**为什么一楼和二楼都在同一块地里？**

`FLAT` 只按 X/Z 判断，所有 Y 生效，不是固定到 320。需要分层授权时，请在[父领地下创建子领地](REGIONS.md#子领地与楼层)，不要只给一个领地添加两个区域。区域共享权限，画出分界线也不会改变这一点。

**明明没有碰到别人的地，为什么扩展失败？**

检查间距、父级实际形状、单区最小尺寸、连通性和[区域上限](REGIONS.md#限制与计费)。同一领地的区域默认允许间隔 16 格，可通过其他区域连接。如果旧服仍要求紧贴，请检查 `advanced/system.yml` 的 `safety.connectivity` 是否为 `CONNECTED`。管理员可用 `/yd admin limits <玩家> [世界]` 核对生效档案。

**关了地形描边，走近领地还有光点？**

个人偏好不控制靠近、穿越和拦截提示。检查 `advanced/borders.yml` 的 `automatic`、`effects` 与 `particles`。玩家设置不可用时，核对[服务器覆盖规则](BORDERS.md#地形描边)。

## 地图与同步

**BlueMap 只有平面，或者扩展后没有变化？**

先看 `/yd admin map status`。`HYBRID` 模式 会把顶层画成平面；要跟随世界模式，改用 `AUTO` 后执行 `/yd admin map reload`。扩展后看 `regions` 而非只看 `features`，再按[标记数据排查步骤](MAPS.md#bluemap-扩展后仍看到旧范围)区分服务器与浏览器缓存问题。

**没装内置支持的地图，还能给网站提供数据吗？**

可以。服务器侧插件通过[地图 API](api/maps.md)读取或订阅公开数据。浏览器不能直接调用 Java 接口，本体不会为此开放 HTTP 端口。网站的传输、认证和缓存由接入方负责。

## 服主管理

**修改配置后没有生效？**

先检查日志中的文件和行号。热重载失败时保留原配置，标注需要重启的项目不能靠重载生效。限额先用 `/yd admin limits check`，再用 `/yd admin reload` 并核对实际档案。

**为什么配置了圈地价格却没有扣款？**

检查 Vault 或 VaultUnlocked 是否接入实际经济服务。`economy.yml` 的 `claim.price-per-block` 默认为 `0`。用 `/yd admin economy info <玩家> [世界]` 核对世界单价、档案倍率和活动，或[按格数试算](CONFIGURATION.md#经济配置)。群组服应共用余额；遇到状态不明的扣款，先[核对流水](STORAGE.md#资金流水)，不要重复发放。

**能用领地 JSON 代替数据库备份吗？**

不能。JSON 不含完整账本、组合和历史等数据。SQLite 用 `/yd admin backup`，外部数据库使用各自的一致性备份工具；同时保留配置与对应版本插件。详见[恢复注意事项](STORAGE.md#启用与备份)。

仍无法解决？按[反馈指南](../CONTRIBUTING.md#反馈问题)提供版本、最短复现步骤和脱敏日志。
