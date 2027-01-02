# 配置指南

[文档中心](README.md) · [快速开始](GETTING-STARTED.md) · [常见问题](FAQ.md)

## 配置文件

| 快速定位 | 相关章节 |
| --- | --- |
| 日常运维 | [重载与恢复](#重载与恢复) · [启动日志](#启动日志) · [审计](#审计日志) · [版本检查](#版本检查) |
| 领地规则 | [管理与自动授权](#管理权限与自动授权) · [保护行为](#权限目录) · [飞行](#领地飞行) · [世界模式](#按世界设置圈地方式) |
| 计费与展示 | [经济配置](#经济配置) · [菜单交互](#菜单交互) · [CraftEngine](#craftengine-与界面素材) · [占位符](#领地占位符) |

> 本页的缺项补齐只针对已经采用 `data/baseline.txt` 的后端目录。更早版本请先[按原版本选择升级路径](UPGRADE.md#升级窗口)。

后端配置位于 `plugins/YiyunDomain/`，可对照[内置默认配置](../yiyundomain-paper/src/main/resources)查看取值和单位。修改后执行 `/yd admin reload`；标注【重启】的设置必须重启后才生效。

默认配置使用两空格缩进，列表每项单独一行。已有行内写法会在启动时[自动备份并展开](UPGRADE.md#配置升级)。空列表请写 `[]`，空映射请写 `{}`；只写冒号会变成空值。

后端根目录只保留三份配置和五个目录。普通单服先看 [config.yml](../yiyundomain-paper/src/main/resources/config.yml) 和 `economy.yml`。`storage.yml` 单独保存连接与凭据，请勿公开。`rules/` 管规则，`advanced/` 管联动与高级参数，`lang/`、`ui/` 管文字和菜单；`data/` 是运行数据，不是配置入口。Velocity 的目录不变。

| 想做什么 | 改哪个文件 |
|---|---|
| 自动授权条件、显示名和管理员绕过方案 | [rules/access.yml](../yiyundomain-paper/src/main/resources/rules/access.yml) |
| 新成员默认角色、租客行为、区域预设 | [rules/roles.yml](../yiyundomain-paper/src/main/resources/rules/roles.yml) |
| 语言、圈地方式和工具、问候、收件箱、不活跃处理 | `config.yml` |
| 快捷授权选项、允许永久授权与自定义时长 | `config.yml` 的 `grants` |
| 审计日志与拒绝记录 | `config.yml` 的 `audit` |
| 领地名额、尺寸限制、档案优先级 | `rules/limitations/default.yml`，每套额外档案一个 `.yml` |
| [圈地、退款、买卖、出租、传送费、维护费、世界单价和档案优惠](#经济配置) | [economy.yml](../yiyundomain-paper/src/main/resources/economy.yml) |
| [SQLite 备份与轮换](UPGRADE.md#sqlite-备份) | `config.yml` 的 `backup` |
| [bStats 使用统计](#bstats-使用统计) | `config.yml` 的 `bstats.enabled`，默认开启 |
| [启动日志](#启动日志) | 后端 `advanced/system.yml`、Velocity `config.yml` 的 `logging` |
| [版本检查与管理员提醒](#版本检查) | `config.yml` 的 `updates` |
| 玩家行为和环境规则，每个分类一个文件 | `rules/flags/privilege/*.yml`、`rules/flags/environment/*.yml` |
| 附属注册的权限，按命名空间、类型和分类生成 | `rules/flags/addons/<命名空间>/` |
| 全局排序、批量编辑、补齐策略和未分类项 | `rules/flags/settings.yml` |
| 设置荒野、世界限额、圈地方式和领地默认规则 | `rules/worlds/default.yml`、`rules/worlds/<世界名>.yml` |
| 数据库、连接池、服务器标识和跨服通信（全部需重启） | [storage.yml](../yiyundomain-paper/src/main/resources/storage.yml) |
| 菜单的颜色、图标、边框 | `ui/chest/theme.yml`、`ui/dialog/theme.yml` |
| [菜单文字、布局、状态和列表](UI.md) | `ui/chest/<页面>.yml`、`ui/dialog/<页面>.yml`，启动自动生成 |
| 英文与其他地区的菜单 | `ui/locales/<地区>/chest/<页面>.yml`、`ui/locales/<地区>/dialog/<页面>.yml` |
| 聊天、命令、通知，及发送位置和声音 | `lang/<地区>/*.yml`、`config.yml` 的 `presentation` |
| 边界的画质、地形描边、区域分界、显示时长、名字、粒子预算、动画、降级和招牌距离 | `advanced/borders.yml` |
| 网页地图、图层、公开信息、跨服世界映射 | [advanced/maps.yml](MAPS.md) |
| 拦截模块、传送检查、飞行安全 | `advanced/protection.yml` |
| 附属插件能力白名单和共享数据库 | `advanced/addons.yml` |
| 几何安全上限、监控、历史记录、下载镜像 | `advanced/system.yml` |
| 右键某种方块、生物需要什么权限 | `advanced/interactions.yml` |

## 审计日志

`config.yml` 的 `audit.log-denials` 默认关闭。`audit.time-zone` 留空跟随服务器，也可填 `Asia/Shanghai`。`data/logs/audit-日期.log` 按此时区分日；更换时区不会重新划分已有的日志文件。`audit.retention-days` 默认 30，包含当天，设为 0 永久保留。`audit.compress` 默认开启，把以前的日志压缩成 `.log.gz`；关闭后仍能查询已压缩日志。启动、完整重载和每小时检查一次。降低保留天数会清理已过期日志，请先另存需要留档的记录。

`data/recovery/pending/` 和 `data/recovery/reviewed/` 分别保留故障锁与复核标记，不受日志清理影响。请按[资金复核](UPGRADE.md#资金复核)处理，不要直接删除。

## 重载与恢复

`advanced/maps.yml` 和 `advanced/protection.yml` 遇到未知选项、重复键时会拒绝加载，而不是忽略后套用默认值。保护模块与仅观察开关必须填写布尔值。启动时地图配置出错会停用发布，保护配置出错时需有可用副本才能回退；热重载失败则保留现有设置。升级后请先核对启动日志及管理面板。

首次启动生成默认文件。圈地工具改 `config.yml` 的 `claim.tool.material` 和 `range`，快速选区改 `claim.around`，名称限制改 `claim.names`。`greetings` 可分别设置领主、成员、访客、离开和子领地的提示；`mail` 管理申请和通知保留期限。

`mail.retention-days` 默认 30 天。`mail.unread-retention-days` 默认为 0（不清理未读通知）；设置正数后，超过指定天数、没有关联申请或挂牌的未读通知也会清理，包括普通交易通知，不影响账本。历史、已终结流水和已关闭合约的保留期分别在 `advanced/system.yml` 配置，见[写入与审计](STORAGE.md#写入与审计)。

1. 先用 `/yd admin config check` 在隔离副本校验。
2. 用 `/yd admin reload preview` 比较运行中与磁盘配置。重点核对授权、保护、收费及额度变化。菜单和语言按文件列出；凭据不展示。玩家端最多显示 50 行，完整结果请看控制台。
3. 确认后执行 `/yd admin reload`。存储连接、权限定义或监听模块变化会拒绝整次重载，需重启；启动日志和下载镜像也只在启动时使用。
4. 用 `/yd admin config explain claim.tool.range` 查运行值及行号，或用 `economy.yml:claim.price-per-block` 指定文件。查询限额时附上玩家和世界，例如 `/yd admin config explain max-domains Steve world_nether`。

`storage.yml` 中的 `database` 设置连接和 `pool-size`，`network` 设置[群组服](NETWORK.md)。单服默认使用 SQLite，无需改动。已有存储配置必须明确写出 `database.type`。连接设置变更会拒绝整次热重载，停服核对后再启动。不要公开此文件或含它的备份。

`advanced/system.yml` 的 `monitoring.block-read-only-login` 控制写入暂停时是否拒绝新登录；`queue-warning`、`slow-commit-millis` 用于写队列和耗时告警，`config.yml` 的 `audit.log-denials` 控制拒绝记录。

`/yd language auto` 跟随客户端，也可指定 `zh_CN`、`en_US` 或已加载的社区语言。非界面语言包按模块存放，例如新增 `lang/ja_JP/common.yml`，使用 UTF-8 和与内置模块同名的文件。缺项按内置语言回退。界面单独读取 `ui/`，不在 `lang/` 里找菜单文案。参见[界面与语言定制](UI.md)和[配置升级与恢复](UPGRADE.md#配置升级)。

- **重载失败**：保留原设置。根据日志中的文件、行号和相近选项提示修正后再试。
- **启动失败**：部分配置可回退至最近一次成功加载的副本。数据库、群组连接错误需要手动处理；地图配置错误时可能停止地图发布。请检查启动日志，确认各项服务实际状态。
- **升级配置**：插件补充新选项和注释，保留已有设置，变更前的配置备份位于 `data/backups/`。这不等于[完整数据库备份](STORAGE.md#启用与备份)。
- **卸载附属**：移走 JAR 并完整重启，未注册的权限自动失效，旧设置默认保留。确定不再使用时可[预览并清理失效附属权限](STORAGE.md#清理失效附属权限)。

## 启动日志

Paper / Folia 在 `advanced/system.yml` 中设置，Velocity 在代理端的 `config.yml` 中设置。两端独立配置，缺少选项时使用以下默认值。面板只在启动时输出，重载不会重复打印。

```yaml
logging:
  startup: STANDARD
  ascii: true
  colors: true
```

- `STANDARD`：显示方块字标 `YD`、版本、运行环境、状态和耗时。后端汇总领地数、限制档案数和存储类型，只在启用跨服或成功接入其他插件时显示相应行。代理显示中转方式和监听地址，使用 Redis 时不显示连接凭据。
- `MINIMAL`：用一行显示启动摘要，不显示字标。仅观察模式、暂停修改和配置回退仍会提示。
- `DETAILED`：后端额外显示档案名、权限数量和本次配置变更明细；代理额外显示守卫服务器数量和离线判定时间。

终端字体显示不全时可设置 `ascii: false` 去掉字标和框线。设置 `colors: false` 或使用 `NO_COLOR` 环境变量可关闭面板配色；实际颜色由控制台渲染。以上选项不屏蔽警告、错误、TLS 指纹等必要信息，也不会修改服务端、数据库组件或其他插件的日志级别。

## bStats 使用统计

仅 Paper / Folia 后端支持，Velocity 代理不重复上报。未设置时默认开启，已设置的 `false` 会保留。无需另装插件。要关闭统计，在后端 `config.yml` 中将 `bstats.enabled` 改为 `false`，再执行 `/yd admin reload`。此设置不影响其他插件或版本检查。

开启后，[bStats](https://bstats.org/docs/server-owners) 定期接收随机生成的服务器标识、在线人数、正版验证状态、插件版本、服务端类型与版本、Java 版本、操作系统及 CPU 核心数等基础信息。YiyunDomain（项目 ID `36345`）不添加自定义统计，不发送玩家名、玩家 UUID、领地或交易数据。若全局 `plugins/bStats/config.yml` 中 `enabled` 为 `false`，本插件也不会上报。全局设置变更后请重启服务器。

## 版本检查

Paper / Folia 后端默认自动检查版本。缺少 `updates.enabled` 时默认开启，补齐时保留已有的 `false`。要开启或关闭自动检查，在 `config.yml` 中将 `updates.enabled` 设为 `true` 或 `false`，再执行 `/yd admin reload`。版本检查只查询项目的 GitHub Releases，不下载、运行或替换 JAR。

```yaml
updates:
  enabled: true
  channel: AUTO
  startup-delay-seconds: 10
  interval-hours: 6
  notify-admins: true
  join-refresh-minutes: 60
  remind-hours: 12
  ignore: []
```

- `AUTO` 跟随当前版本。手动选择时，按 `ALPHA` → `BETA` → `RC` → `STABLE` 接收所选阶段及之后的阶段。例如 `1.0.0-beta.2` 使用 `AUTO` 时会提示更新的 Beta、RC 和正式版，不提示 Alpha。只想接收正式版就选 `STABLE`。
- 首次检查延迟 1～3600 秒；成功后每 1～720 小时检查一次。失败后依次等待 5、10、20 分钟等，常规退避最长为 6 小时或配置的正常间隔，取较小值。每分钟轮询到期任务。上次成功的结果会保留，检查失败不等于已是最新版。
- 补齐缺项不会改变已配置的启动延迟、检查间隔、开关和忽略列表。新安装默认在启动 10 秒后首次查询，成功后 6 小时再查。进服刷新和手动检查成功后也从本次成功时间重新计时。
- `notify-admins: true` 时，拥有 `yiyundomain.admin` 的玩家进服约 2 秒后读取缓存。距离上次成功检查达到 `join-refresh-minutes`（默认 60 分钟）时，后台刷新后再提醒。多人同时进服共用一次查询，启动等待和失败退避期间不会抢先查询。设为 `0` 只读缓存；`notify-admins: false` 关闭进服刷新和自动玩家提醒，保留控制台提醒。
- `remind-hours`（默认 12 小时）是每位管理员对同一版本的最小自动提醒间隔。间隔过后，在下次成功检查或进服时提醒，不单独定时弹出。设为 `0` 则每次开服只提醒一次。不同版本单独计时，重启会清空提醒记录。控制台同一版本每次启动只自动通知一次。
- 游戏内卡片提供摘要、发行页面和忽略按钮。按钮中的版本号能防止误忽略后续版本。卡片文案在 `lang/<地区>/admin.yml` 的 `ops.update_card`、`ops.update_bullet` 和 `ops.update_actions` 中。
- 没收到提醒时，先执行 `/yd admin update status` 核对通道、开关、最近结果、下次检查时间和忽略列表。检查及重试时间按服务器的 Java 默认时区显示。自动检查连续遇到相同故障只告警一次，原因改变时重新提示，首次成功后记录一次恢复消息。失败不影响领地保护。
- `/yd admin update check` 可以在关闭自动检查时手动使用，通常在 60 秒内复用最近结果。若 GitHub 限流，手动检查和进服刷新也要等到重试时间；有效的 `Retry-After` 或额度重置时间可能延长等待。通知显示前 3 行摘要；`changelog` 读取已缓存的更新摘要（最多 8 行），它和 `status` 都不发起网络请求。完整日志和下载请打开发行页面。
- **HTTPS 证书验证失败**：核对服务器时间、代理或加速器是否接管了 `api.github.com`，以及启动服务端的 Java 是否信任证书颁发机构。可先关闭 GitHub 加速再手动检查。不要禁用证书校验，也不要导入来源不明的证书。DNS 解析失败时检查域名解析设置；连接超时则检查服务器能否访问 GitHub。
- `ignore` 跳过当前推荐版本，`unignore` 恢复最近忽略的版本。也可用 `/yd admin update unignore 1.0.0-beta.3` 指定版本。修改立即生效并备份、写回本机 `config.yml` 的 `updates.ignore`，不会忽略更高版本。若已在磁盘上修改更新设置，请先重载再执行命令。

## 管理权限与自动授权

新生成的 `rules/roles.yml` 默认给新成员 `construction`（放置、破坏并拒绝容器），另有 `farmhand`、`stockkeeper`、`customer`，原 `builder` 保留。未写明的权限继续继承；角色名不是最终生效权限的承诺。已有文件与个人角色册不会被自动替换。修改默认值前请核对邀请、直接成员和已保存角色的引用，先运行 `/yd admin config check`。

管理操作由领主、直接成员的个人管理例外、管理标记和角色管理规则决定。领地管理员不会自动获得游戏权限；快速授权（含个人、团队和自动条件）只提供游戏行为规则，不提供管理权或授飞能力。团队按 UUID 绑定，改名保留授权，删除会解除全部绑定。每位领主最多 64 个团队、每队 256 名成员、64 个领地分组、每组 256 块地，合计最多 1024 条绑定。一个分组授权占一条；“全部可编辑领地”只绑定当时的领地，每块占一条。成员离开后个人管理授权随之清除；产权转移即使选择保留成员，也不转移原管理标记、个人管理授权或团队绑定。

`rules/roles.yml` 里的 `roles` 是初始角色，`default-role` 选择新成员默认角色或 `visitor`。`tenant` 用于新租约，`area-presets` 是复制一次的区域模板。可用 `extends` 继承同一节的预设；角色 ID 是持久引用，改显示名不要改 ID。默认角色变更影响未保存个人角色册的领主和主动恢复者，不会覆盖已保存的角色册。恢复前会显示涉及的角色和成员分配数。

`rules/access.yml` 默认不开放外部身份。把 `identities: {}` 替换为：

```yaml
identities:
  vip:
    source: luckperms:vip
    name: "赞助玩家"
    icon: GOLD_INGOT
    order: 10
  builder:
    source: permission:server.builder
    name: "认证建筑师"
```

最多 128 项。`source` 还可用附属注册的来源，如 `guild:builders`。授权保存来源而非显示名。登录及在线每 20 tick 采样；缓存过期或来源不可用时不据此放行。更换或删除来源前应先解除旧授权。普通领主查询不会显示原始判定轨迹或其他领主的团队明细。

行为判定先处理禁用、强制、产权与租约约束，再依次检查个人例外、直接成员角色、个人授权、玩家团队、自动授权、访客、世界与默认值。同层多个独立来源冲突时拒绝优先。直接角色未指定的规则可以继续向下找。见[管理键与命令](COMMANDS.md#团队与授权)。

`config.yml` 的 `grants.durations` 按菜单顺序写。关闭手填时至少保留一个非永久选项。`rules/limitations/` 可按档案限制 `teams`、`domain-groups`、`grants` 和 `templates`。这些额度填 `0` 禁止新增，不允许 `-1`；降低上限不会删掉已有数据。永久授权同时受全服和档案开关限制。

```yaml
grants:
  durations:
    - 1h
    - 1d
    - 7d
    - permanent
```

`bypass.presets` 定义名称、图标、类别、可选范围、默认时间和二次确认。不建议打开 `bypass.default-enabled`：持有完整旁路权限的管理员会在登录时自动开启全服所有类别。

旁路类别：`build`、`container`、`interact`、`entity`、`movement`、`combat`、`vehicle`、`farming`、`item`、`projectile`、`redstone`、`management`、`limit`、`economy`、`protected-area`。时限 1～120 分钟，默认 15 分钟；范围是启用时的领地、世界或本服。费用、额度和外部保护区只接受本服范围。不会绕过几何安全、交易确认和产权限制；移动旁路不授飞。退出清除，在线复查权限。启用、撤权和使用写入审计，行为类使用按玩家与类别每 5 秒合并。

诊断追踪每名管理员同时一项、全服最多 16 项，最长 120 秒，每项每秒最多记录 12 条，保留最近 48 条，连续重复记录合并；结束后最多再读取 60 秒。`inspect` 的最近拒绝仅保留到玩家退出。

## 交互映射

在 `advanced/interactions.yml` 的 `interact-block`、`use-item-on-block`、`interact-entity` 下，既可写单项，也可按权限合并同类条目。保留的同名单项优先于批量写法；具体对象优先于标签。删除内置条目会恢复默认，显式写 `none` 才取消检查。用 `/yd admin interaction inspect minecraft:chest` 查询命中对象、映射和权限，或传 `container.chest` 反查。此命令不代表某位玩家最终被允许。

```yaml
interact-block:
  minecraft:chest: container.chest
  container.furnace:
    - minecraft:furnace
    - minecraft:smoker
```

## 权限目录

首次启动时，插件生成 11 个玩家分类和 11 个环境分类。完整清单包含 196 个具体规则，其中家具交互只在启用 CraftEngine 后注册。菜单分类不改变权限的继承关系。

### 特殊行为保护

| 规则 | 领地内默认值 | 检查时机 |
| --- | --- | --- |
| `entity.pull` | 拒绝访客 | 鱼钩命中已有实体、收竿时分别检查；物品另查 `item.pickup`，玩家和生物另查对应战斗权限。正常钓鱼不受此项影响。 |
| `entity.push` | 拒绝访客 | 提供实体碰撞事件的服务端上，检查玩家碰撞生物、船或矿车；不处理玩家之间的碰撞。 |
| `entity.board` / `mob.board` | 拒绝访客 / 允许 | 船和矿车装载生物时，有明确玩家牵引者或首位乘客则检查前者，否则检查后者。玩家骑乘仍用原规则。 |
| `entity.maintain` / `block.copper_statue` | 拒绝访客 / 允许 | 铜傀儡上蜡或刮蜡 / 氧化为雕像。空手取物复用 `container.chest`，剪取复用 `entity.shear`。 |
| `entity.transform` / `mob.lightning` | 拒绝访客 / 拒绝 | 玩家引雷 / 自然雷击造成的可取消实体转化或苦力怕充能。不会阻止治疗僵尸村民；不提供转化事件的变色行为不在此列。 |
| `movement.lunge` | 允许 | 长矛突刺。激流仍由 `movement.riptide` 控制。 |
| `mob.pickup` | 允许 | 生物拾取掉落物。禁止后也会影响村民、悦灵等正常收集行为。 |
| `mob.effect_spawn` / `mob_griefing.weaving` | 允许 / 拒绝 | 药水效果生成生物 / 织网死亡产生蜘蛛网，不移除原药水效果。 |
| `block.anvil_damage` | 允许 | 使用铁砧产生的损耗，不影响 `interact.anvil` 的使用许可。 |

同一瓶药水按每个目标分别判定。若混合效果中存在对该目标有害且未获授权的效果，会排除该目标的整次喷溅或药水云作用，不改动其他目标。玩家或其投射物把非空气方块替换成另一种方块时，除耕地踩踏等专用规则外，需要同时具备破坏与放置权限。

### 新增分类

例如在 `rules/flags/privilege/machines.yml` 写入：

```yaml
category:
  name: 机械设施
  description:
    - 控制机器的操作与维护
  order: 15
  material: PISTON
  visible: true
  batch-edit: false
flags:
  'custom:machine':
    name: 操作机器
    material: DISPENSER
    default: deny
    enabled: true
    force: none
include:
  - redstone.button
  - redstone.lever
```

- 类型由目录决定。分类 ID 默认是文件名（不带扩展名），也可用 `category.id` 指定小写英文、数字、短横线或下划线；同类型不得重名，`other` 保留。`visible: false` 只隐藏该菜单入口，不关闭保护。授飞等授予型规则不参与批量编辑。
- 一个具体权限只在一个文件的 `flags` 下定义。想换分类，直接剪切整项；只想在多个菜单展示，使用同类型的 `include`。新建仅含引用的分类可直接重载。全局排序支持 `ORDER/NAME/FILE`，项内排序支持 `CONFIG/NAME`。插件先扫描全部文件，再按 `updates` 设置补齐未定义项，不会把移走的项补回原位。`generate-missing-categories` 控制新建缺失文件，`append-missing-flags` 控制向已有文件追加缺失项，两者对内置和附属分类都生效。
- 新建 `custom:` 权限不会自动监听游戏事件。可把 `advanced/interactions.yml` 中的 `minecraft:dispenser` 映射改为 `'custom:machine'`；环境权限由附属调用 API 判定。增删定义或改变权限类型须重启，群组各节点保持一致。分类、名称、图标、默认值、映射和强制值可以重载。启动时权限目录出错会尝试整套回退，不会将新旧分类混搭。

**行为判定**：倒液体与舀取分别使用 `build.liquid.place`、`build.liquid.collect`。水、岩浆分别检查 `fluid.flow.*` 或跨界 `fluid.flow_in.*`。同主父领地向未出租子领地的操作可视为内部操作；遇到异主或租约边界就检查目标。双箱检查两侧；打开后撤权会阻止点击和拖动，在线复核会关闭容器。

- `projectile.*` 限制发射，不代替命中后的战斗、机关及爆炸检查。珍珠使用 `movement.ender_pearl`。`explosion.*` 控制爆炸来源对方块和非敌对实体的影响，`explosion_damage.*` 进一步按目标限制。玩家单独检查玩家爆炸伤害与战斗规则，不会因默认禁止破坏地形而免伤。
- 硫方怪吞下 TNT 后，点燃时和引信到期时都按它当时的位置检查 `explosion.tnt`。烟花溅射还检查 `explosion.firework`；玩家用烟花或火矢引燃时需要目标位置的 `build.ignite`。用空桶收取硫方怪检查 `entity.bucket`，不需要额外放开 `entity.other`；从桶中放出仍检查 `build.liquid.place`。
- `advanced/protection.yml` 的 `protection.pvp-mode` 默认 `MUTUAL`，双方在受击点和可确定的来源点均需有权限；`ATTACKER` 只看攻击者，`ZONE` 看两地访客规则。自伤不走 PvP。`harvest-mature-only` 默认开启。命令和外部插件额外的传送权限检查默认关闭；仅能拦截服务端实际报告的传送。
- `/yd admin inspect <在线玩家>` 查看本次登录的最近 16 次拒绝，含仅观察模式下本应拒绝的操作，退出后清除。

## 领地飞行

`rules/flags/privilege/movement.yml` 的 `movement.fly` 只管已有飞行能力，默认允许；`movement.grant_flight` 才会赋予双击空格起飞的能力，默认拒绝、仅管理员可设置。它不强制起飞，不控制鞘翅或激流。两项都看玩家的有效规则，禁飞优先。创造和旁观不接管。普通移动分类的批量操作不会改动授飞。

- **只给领主飞行**：保留 `movement.grant_flight` 的 `default: deny`，把 `grant-owner` 改为 `true`。按成员继承链认定主人，不包括领地管理员和租期内被锁定的出租人。该选项独立于访客规则，仍受全服禁用和强制规则限制。
- **给单个成员授飞**：具有该归属服管理权限，且能管理该地成员权限的玩家，可以在成员个人权限 → 移动 → 飞行中选绿色「授予飞行」，无需开启全局旁路。两项均可编辑时一次保存，禁飞会同时关闭两项，黄色「仅限已有能力」会放行并明确拒绝授飞，绿色会同时开启两项。恢复继承只清除有权编辑的项。服务器锁定、冻结和出租限制仍然生效。
- **只放行已有能力**：角色、单项申请和快速授权不能授飞。默认情况下普通领主只能改变是否放行，不能删除管理员已有的授权；再次放行时，先前被禁飞拦截的授权可以重新生效。界面会显示最终效果。
- **给指定领地的所有人飞行**：`/yd admin domain 城镇 rule movement.grant_flight allow guest`。如只给成员小明，把 `guest` 改成 `player:小明`。改为 `inherit` 可恢复继承。将 `admin-only` 改为 `false` 后，领主也能在移动菜单里给人授飞。
- **只禁止访客飞行**：`/yd admin domain 城镇 rule movement.fly deny guest`。飞行许可沿用普通权限，主人、个人、直接角色、个人授权、团队或自动授权规则可能放行。要连领主都禁飞，在 `movement.fly` 上用 `force: deny`。管理员主动绕过不产生额外的授飞资格。
- **荒野**：没有配置就不授飞。若确实要在荒野提供飞行，须在对应世界的 `wilderness` 中单独写 `movement.grant_flight: allow`。二维范围不判断 Y，三维楼层按实际上下界切换策略。

`advanced/protection.yml` 中的 `flight.safety.denied`（禁飞）与 `grant-revoked`（临时来源失效）可分别选择：

| 模式 | 行为 |
|---|---|
| `FALL_PROTECTION`（默认） | 仅保护强制停飞后的这一次摔落，不影响战斗、岩浆、虚空等其他伤害 |
| `SLOW_FALLING` | 限制本次下落速度，不覆盖药水效果 |
| `SAFE_LANDING` | 在当前列向下寻找安全落点，检查进入与传送许可，找不到则保留单次摔落保护 |
| `NONE` | 停飞时不提供保护 |

保护最多持续 `max-duration-seconds` 秒，落地、重新起飞、死亡或传送等会清除。`flight.verify-interval` 默认 20 tick，复核其他插件直接修改的状态；在线修改领地规则和跨界会主动刷新。只观察模式不提供新能力。通过 `/yd admin flight <在线玩家>` 对照规则与实际状态。

本插件不接管玩家进入领地前已开启的外部飞行。Bukkit 的飞行开关不记录来源；外部插件若在本插件已经授飞后接管，请优先使用[飞行来源接口](api/queries.md#飞行策略与能力来源)，或把**仅在外部飞行生效时存在**的节点填入 `flight.external-flight-permissions` 交还管理权。不要填写永久的命令权限。来源只在会话中维护，玩家持久数据仅标记待回收的临时能力，重连后按实际位置核验。

## 按世界设置圈地方式

全服默认使用 `config.yml` 的 `claim.mode: CUBOID`，高度由两个角决定。假设只让 `world_nether` 按平面计价，在 `rules/worlds/world_nether.yml` 中合并以下设置：

```yaml
schema-version: 1
claim:
  mode: FLAT
```

`FLAT` 新建顶层领地只按 X/Z 保护，所有高度生效，世界增高后无需扩地。平面领地忽略档案的 Y 尺寸与 `y-range`，仍受横向尺寸、面积、间距和保护区限制。平面父级可以创建有高度的三维子领地和楼层，它们仍检查 Y 限制。`FLAT` 世界按投影并集面积计价，包括其中的楼层。切换模式不改变已有领地的保护维度；原有平面领地仍按面积计价。游戏内[地形描边](BORDERS.md)和[网页地图模式](MAPS.md)只影响显示。用 `/yd admin limits <玩家> [世界]` 核对档案。

## 经济配置

**价格只在 `economy.yml` 改。** `rules/limitations/` 决定玩家匹配哪个档案、能圈多大、传送要等多久；`rules/worlds/` 决定各世界能否圈地、按面积还是体积计算。只给已有 VIP 改折扣，或只改某个世界的单价，都不用再打开这两个目录。

| 调整内容 | `economy.yml` 中的选项 |
|---|---|
| 圈地和扩地 | `claim.price-per-block` 每格单价（默认 0），`claim.tiers` 分段倍率，`claim.extra-per-domain` 新建顶层领地数量加价，`claim.subdomain-multiplier` 子领地倍率 |
| 退款和传送 | `refund.delete`、`refund.shrink` 按实际支付金额计算；`teleport.cost` 为每次固定金额，默认 0 |
| 交易和租赁 | `trade`、`rent`。`trade.fee-rate` 只从卖家收入扣除，`0.05` 表示 5% |
| 维护费 | `upkeep.enabled` 默认关闭，`upkeep.price-per-block` 为每格每周期单价，`time`、`time-zone`、`weekday` 控制扣费时点 |
| 特殊定价 | `worlds` 按实际世界名逐项覆盖单价，`profiles` 按已有档案名设置待遇，`promotion` 设置限时优惠 |

`unavailable.claim` 和 `unavailable.teleport` 默认 `DENY_IF_PAID`：无经济服务时拒绝需要付款的操作，零元操作不受影响。仅在接受临时免单风险时设为 `FREE`。

`claim` 和 `upkeep` 的 `flat-price-per-block` 设为 `-1` 沿用基础单价，指定世界单价优先。`promotions` 可按时间、世界、档案和已有顶层领地数量筛选，与 `promotion` 同时命中时只用实际最优惠的一项。新建顶层领地先按世界单价和阶梯算小计，再计算数量加价，应用档案和活动倍率，最后交给获授权的附属调价。阶梯只对该区间内的格数生效，最后一档延续到更大的选区。扩地不加收数量溢价，退款不会再次打折。

## 示例：给 VIP 十块地、圈地八折

执行 `/yd admin limits create VIP`，按下面的示例编辑 `rules/limitations/vip.yml`。`VIP`、`Vip` 和 `vip` 指向同一档案，命令生成小写文件名和默认权限 `yiyundomain.limit.vip`，不会覆盖已有文件。档案只写与父档案不同的值，不必复制整个默认文件。

档案名长度为 1～64 个字符，以英文字母或数字开头，后面还可使用下划线 `_`、加号 `+` 和短横线 `-`。`default` 是保留名称，可继承但不能新建。编辑后执行 `/yd admin reload`，再用 `/yd admin limits create VIP+ VIP` 创建继承 `vip` 的 `vip+`。父档案可用 Tab 补全，或用 `/yd admin limits list` 查看已加载的档案。

例如，`vip+` 默认匹配权限 `yiyundomain.limit.vip+`。如果玩家同时拥有 `vip` 和 `vip+` 权限，请把 `rules/limitations/vip+.yml` 的 `priority` 设得比 `vip` 高，再执行 `/yd admin reload`。

手写的 `Vip.yml` 也按 `vip` 加载，不会自动改名。`extends`、经济 `profiles` 和世界 `profiles` 中的档案名同样不分大小写。不要同时保留 `VIP.yml` 和 `vip.yml`，也不要在同一节中重复写 `VIP` 和 `vip`，否则检查会报出冲突位置。世界名称和自定义权限保持原样。

```yaml
schema-version: 1
extends: default
priority: 10
permissions:
  - yiyundomain.limit.vip
  - group.vip
domains:
  max: 10
  max-total-area: 200000
```

再将以下内容**合并到 `economy.yml` 对应节点**，不要重复添加顶层键。已有 `worlds: {}` 时替换这一行；`vip` 与 `default` 对齐。只想给已有档案打折时，仅修改 `profiles` 即可。

```yaml
claim:
  price-per-block: 2
teleport:
  cost: 10
worlds:
  world_nether:
    claim-price-per-block: 5
    upkeep-price-per-block: 0.005
profiles:
  default:
    claim-multiplier: 1
    upkeep-multiplier: 1
    trade-fee-multiplier: 1
  vip:
    claim-multiplier: 0.8
    upkeep-multiplier: 0.9
    trade-fee-multiplier: 0.5
    teleport-cost: 0
```

`profiles` 不再匹配权限。按 `rules/limitations/` 的 `extends` 逐项继承，子档案只写不同项。例如 `svip` 继承 `vip`，只改 `profiles.svip.claim-multiplier: 0.5` 就能保留 VIP 的免费传送和手续费优惠。档案倍率范围为 0～1，`teleport-cost` 是金额而非倍率。`worlds` 使用真实世界名而非分组名，未写的单价沿用全局，显式写 0 才免费。世界尚未加载时保留配置，加载后自动生效。

执行 `/yd admin economy check` 检查磁盘上的经济配置、世界和档案引用，再用 `/yd admin reload` 应用。`/yd admin economy info Steve world_nether` 显示当前单价、折扣和具体来源；`/yd admin economy calculate Steve world_nether 1000` 试算新建顶层领地，不扣款。按上例，无阶梯、加价和附属调价时，VIP 应付 `5 × 1000 × 0.8 = 4000`；若再开启七折活动且 `promotion.stack: true`，则应付 `2800`，不叠加时为 `3500`。

- 列表中任一权限即可匹配。省略权限时按 `yiyundomain.limit.<小写档案名>` 匹配。优先级越高越优先，同分按小写档案名升序，只用第一份。继承不复制权限和优先级。
- 上限填 `-1` 表示不限，`0` 不是不限。最小尺寸、间距、费用和等待时间不接受负数；`size.y-range: WORLD` 跟随世界高度，坐标里的负一仍是 Y = -1。区块数量和嵌套层数还有独立的服务器安全上限。
- 若要下界普通玩家最多两块、VIP 四块，新建 `rules/worlds/world_nether.yml`。此处的数量上限与总名额同时生效。

```yaml
schema-version: 1
limits:
  max-domains: 2
profiles:
  vip:
    max-domains: 4
wilderness:
  explosion.tnt: deny
```

- 逐项查找本世界的当前档案、父档案、`limits`，再查默认世界的相同顺序，最后查 `rules/limitations/` 继承链。要让所有档案（含 VIP）都不得超过三块，可在世界文件顶层的 `caps` 下写 `max-domains: 3`。本世界和默认世界的硬上限取较严者；还可限制各轴最大长度、子领地深度和数量、每块地的成员数。
- 活动由 `promotion.enabled` 开启，`promotion.multiplier` 只影响新建和扩地。`start`、`end` 填带时区的时间，含开始、不含结束，留空表示对应端不限制。
- `rules/flags/` 各分类中 `enabled: false` 是不检查、隐藏该项，并非禁止。默认禁止用 `default: deny`；禁止领主自行放开用 `force: deny`。强制规则包含领主，不改变荒野或数据库中的原设置。图标可用原版材质、物品模型或 CraftEngine 物品。
- 执行 `/yd admin limits check` 检查，再用 `/yd admin reload` 生效。用 `/yd admin limits 玩家名 world_nether` 核对名额、折扣、传送费用和取值来源。

## 菜单交互

箱子菜单和原生对话框使用同一套权限判定。用 `/yd ui chest` 或 `/yd ui dialog` 切换。Dialog 的正文、表单、按钮、列表、导航和不同阶段在同一个页面文件中调整，参见[原生对话框 V1](UI.md#原生对话框-v1)。

| 位置 | 箱子菜单 | 原生对话框 |
|---|---|---|
| 领地管理主页 | 权限管理左键访客、右键环境，显示两类自定义项数 | 访客权限、环境权限两个按钮 |
| 单项权限 | 左键向后、右键向前，按允许、拒绝、默认循环；Shift+左键恢复默认 | 悬停查看当前选择和下一步，点击循环至默认 |
| 飞行 | 继承 → 授予飞行 → 仅限已有能力 → 禁止飞行；右键反向，Shift+左键恢复继承 | 点击按相同顺序切换；两种菜单都跳过无权设置的选项 |
| 分类、排序、范围和偏好 | 左键下一项、右键上一项，超过显示上限时 Shift+左键打开分页列表 | 使用选项控件，点击搜索或应用设置 |
| 搜索 | 左键输入或修改，右键清除已有关键词 | 在输入框中搜索，已有关键词时可点清除搜索 |

权限的「默认」表示本级不覆盖，实际结果还要看继承和服务器规则。锁定项显示原因，不给出切换提示。自定义数量按本级可见、已启用的具体权限统计，不含继承项。清除关键词会回到首页，保留其他筛选与排序。

在 `ui/chest/theme.yml` 中调整 `lore.max-visible`（默认 8，范围 3～20）、`lore.chosen`、`lore.option`、`lore.hint` 和 `lore.sections`。操作提示和选项文案在对应页面的 `texts` 中，按 `ui.hint.*`、`ui.choice.*` 查找。自定义 Lore 可用 `<lines>` 插入默认说明，也可直接用数据变量重写。用 `/yd ui preview options chest` 预览分页选择页。成员列表可在 `ui/chest/members.yml` 中为 `query` 分配位置。

## CraftEngine 与界面素材

**交互权限**：安装兼容的 CraftEngine 后，插件按实际操作匹配权限。例如坐椅子检查「家具」，转动椅子检查「装饰」。需要例外时，在 `advanced/interactions.yml` 中按 ID 配置。重载后用没有旁路权限的访客账号分别验证这两种操作。

如果控制台提示“CraftEngine 自定义生物接口不可用”，生物仍按原版类型检查骑乘、交互和伤害权限，但无法按自定义生物 ID 设置例外，也无法提前拦截它被攻击时触发的自定义动作。其他 CraftEngine 功能不会因此关闭。

**界面素材**：默认菜单不依赖资源包。自定义贴图由 CraftEngine 提供。

- 箱子和对话框主题的 `icons` 使用 `craftengine:命名空间:物品`；页面的 `material` 和 `config.yml` 的 `claim.tool.material` 也接受 CraftEngine 物品。
- 箱子背景在 `ui/chest/theme.yml` 的 `frames` 中使用 `<image:命名空间:图片>`。
- 对话框图标只支持平面贴图，需要先由 CraftEngine 生成资源包（`/ce reload all`）。

## 领地占位符

在后端安装 PlaceholderAPI 或 MiniPlaceholders 后重启服务器，检查标准启动面板的「接入」一行。完整变量、返回类型、显示设置与测试命令见[占位符对照表](PLACEHOLDERS.md)。以下示例都以查看界面的玩家为准。

| 显示内容 | PlaceholderAPI | MiniPlaceholders |
| --- | --- | --- |
| 所在领地 | `%yiyundomain_domain%` | `<yiyundomain_domain>` |
| 当前领主 | `%yiyundomain_owner%` | `<yiyundomain_owner>` |
| 玩家在当前领地的身份 | `%yiyundomain_role%` | `<yiyundomain_role>` |
| 当前位置是否允许破坏方块 | `%yiyundomain_can_build.break%` | `<yiyundomain_can:build.break>` |
| 已拥有的领地数 / 上限 | `%yiyundomain_owned% / %yiyundomain_owned_limit%` | `<yiyundomain_owned> / <yiyundomain_owned_limit>` |

荒野里原有领地字段仍为空。要显示「荒野」请用 `domain_or_wilderness`。玩家行为用 `can_`，环境规则用 `env_`；条件判断分别用 `can_raw_` 和 `env_raw_`。在 `config.yml` 的 `placeholders` 下调整提示和日期格式后，可执行 `/yd admin reload`。
