# 命令与权限

[文档中心](README.md) · [快速开始](GETTING-STARTED.md) · [常见问题](FAQ.md)

[玩家操作](#玩家操作) · [团队与授权](#团队与授权) · [管理与诊断](#管理与诊断) · [权限节点](#权限节点)

尖括号表示必填参数，方括号表示可选参数，输入时不用带括号。可用命令以当前身份的 `/yd help` 为准。

## 玩家操作

| 操作 | 命令 |
|---|---|
| 打开主菜单 | `/yd` |
| 给非成员临时授予单项玩家权限，不授予默认身份 | `/yd member temporary <玩家> <权限键> <分钟>`，在脚下本服领地生效，1 至 43200 分钟。到期立即回落到原有权限，不必等后台清理 |
| 查看个人领地数量、面积、成员与挂牌 | `/yd stats` |
| 查看回收站、放入、恢复 | `/yd recycle`、`/yd recycle put [领地名]`、`/yd recycle restore <领地名>` |
| 查看构建版本与 API 级别；选择语言或跟随客户端 | `/yd version`、`/yd language`、`/yd language zh_CN`、`/yd language auto` |
| 圈地：左键、右键各点一个角，潜行 + 滚轮推拉，潜行 + 右键确认，潜行 + Q 撤销；调整范围时撤销到底再按一次返回菜单 | 拿着金锄头 |
| 打开脚下领地的菜单：权限、身份、买卖、出租、外观都在里面 | `/yd menu` |
| 调整脚下领地的范围 | `/yd resize`，用 `/yd resize undo`、`/yd resize redo` 撤销或重做上一步 |
| 确认或取消进行中的范围调整 | `/yd resize confirm`、`/yd resize cancel`；已有领地的单块区域在调整页直接保存，使用命令确认时打开核对页；新建领地的单块调整应用到创建草稿 |
| 在平面父领地内按指定高度创建三维子领地 | `/yd select <x1> <y1> <z1> <x2> <y2> <z2> bounded`，然后 `/yd create [名称]` |
| 管理区域、合并和分离产权 | `/yd region [领地名]` |
| 继续添加、切除或确认新建草稿 | `/yd create` |
| 绑定父级或按楼层创建 | `/yd menu <父领地名>` → 更多 → 子领地 → 创建子领地 |
| 管理领地分组、批量修改或持续授权 | `/yd group` |
| 添加成员，默认就能建造 | `/yd member add <玩家>` |
| 显示脚下领地的边界 | `/yd border` |
| 管理网页地图标注、颜色和隐私 | `/yd menu` → 外观 → 网页地图 |
| 分类命令帮助 | `/yd help` 或 `/yd help start`（常用）、`/yd help land`（领地）、`/yd help access`（授权）、`/yd help tools`（工具）、`/yd help admin`（按权限显示管理命令） |
| 切换箱子 / 对话框界面 | `/yd ui chest`、`/yd ui dialog`、`/yd ui auto` |

聊天帮助中点击分类会切换页面；点击命令只会填入聊天框，不会直接执行。控制台显示可用的文本命令。分类、提示和配色可在 `lang/<地区>/commands.yml` 的 `help.*` 中调整。

**回收站不是删除撤销。** 仅能存放本人在本服当前世界的正常顶层领地，最多 10 块。先处理子领地、冻结、欠费、挂牌、租约和交付锁。放入后不退款、不保留原地保护；恢复需要创建权限，重新校验当前世界规则、区域冲突与额度。管理员归档和直接删除的领地不在个人回收站内。

## 团队与授权

主菜单可直接打开玩家团队和领地分组。团队名称为 1～32 个文字或数字，也可用 `_`、`+`、`-`，不含空格；分组名称为 1～64 个字符。各自不区分大小写重名。创建时可留空成员或领地。默认各 64 个名额，管理员可用 `/yd admin config explain teams.max 玩家名` 和 `/yd admin config explain domain-groups.max 玩家名` 核对档案。快速授权也能新建团队或分组，创建后继续选择授权内容。

`/yd access` 打开「成员与授权」；`/yd access grant` 快速授权，`/yd access grants` 查看和撤销已有授权。`/yd group` 管理领地分组，`/yd team` 管理玩家团队。角色属于领主，跨领地复用。含空格的领地或角色请通过菜单选择；角色也可使用稳定 ID。

| 操作 | 命令 |
|---|---|
| 创建、改名、删除 | `/yd team create 工程组`、`/yd team rename 工程组 建筑组`、`/yd team delete 建筑组 confirm` |
| 添加或续期、移除 | `/yd team add 建筑组 Alex [分钟]`、`/yd team remove 建筑组 Alex`；省略分钟表示永久，临时范围 1～43200 |
| 绑定、解除 | `/yd team bind 建筑组 主城 builder`、`/yd team unbind 建筑组 主城` |
| 列出角色、设置管理能力 | `/yd access list`、`/yd access role friend invite allow` |
| 个人管理例外、查看来源 | `/yd access member 主城 Alex invite deny`、`/yd access check 主城 Alex invite` |
| 允许委派或撤回 | `/yd access delegate friend on` / `off`；有管理规则的角色不能委派 |
| 自动授权 | `/yd access bind permission:server.builder 主城 builder`、`/yd access unbind permission:server.builder 主城` |

管理规则取值为 `allow`、`deny`、`inherit`。支持 `member.add`、`member.remove`、`member.role`、`member.temporary`、`invite`、`request`、`rule.guest`、`rule.environment`、`rule.member`、`teleport`、`appearance`、`settings`、`history`、`child.create`、`child.edit`。身份修改会影响本人名下使用该身份的领地。个人覆盖与管理标记独立于游戏行为，删除、转让、出租和出售不在可委派项中。使用 `child.create` 代建子领地或批量楼层时，产权和额度归父领地主人，操作人承担确认的费用；预设访客规则另需 `rule.guest`，修改楼层继承另需 `settings`。

## 管理与诊断

从 `/yd` → **管理面板** 查看运行状态。单服检查需要本服管理权限，联网检查需要网络管理权限；验证本地 SQLite ZIP 还需要本服管理权限。灰色不可用按钮会说明原因。

- **健康监测**：打开时异步检查，染料分别表示正常、警告、异常、未检查或检查中。左键查看单项详情，右键重新检查全部；也可用底部按钮查看异常或重新检查。健康扫描和 ZIP 验证各有 3 秒冷却，不随界面刷新重复扫描。
- **资金对账**：每批最多 14 笔待核对流水，查看交易状态、操作编号、付款人、收款人、手续费、押金和故障锁。只读，不会自动退款；人工审核仍须在控制台核对外部凭证。
- **备份管理**：左键浏览本地 ZIP，选择文件验证；右键入口直接验证最新一份。只做完整性验证，不会还原、覆盖或删除数据。
- **绕过模式**：左键选择预设，或进入自定义页面多选类别。时间填 `0` 使用方案默认值。确认前核对范围、时长与类别；重新授权会替换原授权，不叠加。费用、额度和外部保护区只允许本服范围且需要确认。离开指定领地或世界后授权仍保留，但不会对范围外的目标生效。右键入口或在对话框点击“关闭绕过”立即关闭。
- **重载配置**：确认后再加载；查看返回的错误或警告。刷新面板只更新当前显示，不重载文件。

| 操作 | 命令 |
|---|---|
| 领取圈地工具 | `/yd wand` |
| 查看审计 | `/yd admin audit [YYYY-MM-DD [过滤词]]`，按 [audit.time-zone](CONFIGURATION.md#审计日志) 分日，默认跟随服务器时区 |
| 诊断、脱敏报告与依赖 | `/yd admin doctor`、`/yd admin report`、`/yd admin integrations` |
| [手动检查更新](CONFIGURATION.md#版本检查)、查看状态与已缓存的更新日志 | `/yd admin update check`、`/yd admin update status`、`/yd admin update changelog` |
| 忽略当前推荐版本，或恢复指定版本（省略时恢复最近一项） | `/yd admin update ignore`、`/yd admin update unignore [版本号]` |
| 预览磁盘改动，不应用 | `/yd admin reload preview`；重点核对保护、授权、收费和重启提示 |
| 查询生效值及来源 | `/yd admin config explain <路径或文件.yml:路径> [玩家] [世界]` |
| 查交互映射及反查对象 | `/yd admin interaction inspect <对象ID或权限>`，如 `minecraft:chest`、`container.chest` |
| 配置副本校验、升级预览与确认 | `/yd admin config check`、`/yd admin config diff`、`/yd admin config upgrade preview`、`/yd admin config upgrade confirm` |
| [恢复配置备份](UPGRADE.md#配置升级) | 仅控制台 `yd admin config restore config-<编号> [confirm]` |
| 权限视角与脚下规则模拟，旁路状态单独显示 | `/yd admin permission view`、`/yd admin permission simulate <玩家> <权限键>` |
| 完整性与运行统计 | `/yd admin integrity check [full]`、`/yd admin performance`，可追加 `protection`、`database`、`network` 或 `border` |
| 托管压缩备份 | `/yd admin backup create`、`/yd admin backup list`、`/yd admin backup verify <文件名>`、[隔离恢复](UPGRADE.md#sqlite-备份) |
| 账务异常与节点故障锁 | `/yd admin finance status`、`/yd admin finance pending`、`/yd admin finance incidents`、[仅控制台登记复核](UPGRADE.md#资金复核) |
| 查看地图状态、适配器 | `/yd admin map status`、`/yd admin map adapters` |
| 重建地图数据、重载配置 | `/yd admin map rebuild`、`/yd admin map reload` |
| 重载配置、查看在线节点 | `/yd admin reload`、`/yd admin servers` |
| 查看边界与圈地预览的耗时、缓存、粒子和展示实体发包 | `/yd admin performance border` |
| 查看玩家的线框锚点交接、实体数量和最近更新原因 | `/yd admin performance border <在线玩家>` |
| 分类绕过 | `/yd admin bypass <预设或逗号分隔的类别> [分钟] [domain、world 或 server]`，例如 `/yd admin bypass warehouse 5 domain`；`/yd admin bypass off` 关闭 |
| 限时追踪 | `/yd admin trace player Alex 30`、`/yd admin trace domain 主城 60`、`/yd admin trace environment 30`；`/yd admin trace show` 或 `stop` 查看或结束 |
| 查看在线玩家最近 16 次被拒绝的权限、位置、原因和观察状态；实体交互还会显示主副手、鱼钩命中或收竿等动作及目标类型 | `/yd admin inspect <在线玩家>` |
| 诊断飞行许可、授飞规则、运行策略、能力来源和下落保护 | `/yd admin flight <在线玩家>` |
| [检查和重载界面](UI.md)，预览页面、补写缺失的布局（可指定 `chest` 或 `dialog`） | `/yd ui check`（或 `validate`）、`/yd ui reload`、`/yd ui inspect <页面> <类型>`、`/yd ui preview <页面> [类型]`、`/yd ui preview grant dialog when`、`/yd ui export <页面> [类型]` |
| 列出语言，检查、对比、重载非界面消息与投递规则 | `/yd admin lang list`、`/yd admin lang check`、`/yd admin lang diff`、`/yd admin lang reload` |
| 查消息来源、预览模板、搜索键或文本、导出内置语言 | `/yd admin lang info <键>`、`/yd admin lang preview <键>`、`/yd admin lang search <关键词>`、`/yd admin lang export <zh_CN或en_US>` |
| 搜索、管理任意领地（冻结、转让、改权限、归档、恢复……） | `/yd admin search <条件>`、`/yd admin domain <领地> <操作>` |
| 查看修改历史，退回到某次修改之前 | `/yd admin domain <领地> history`、`/yd admin domain <领地> rewind <编号> confirm` |
| 查看档案匹配顺序、检查磁盘上的设置（不应用） | `/yd admin limits list`、`/yd admin limits check` |
| [新建档案](CONFIGURATION.md#经济配置)（名称不分大小写，Tab 补全已加载的父档案） | `/yd admin limits create <档案名> [父档案]`，如 `/yd admin limits create SVIP VIP` |
| 查询玩家在指定世界的实际额度和来源 | `/yd admin limits <玩家> [世界]` |
| [核对经济配置](CONFIGURATION.md#经济配置)（只检查不应用）、查询当前费率和来源 | `/yd admin economy check`、`/yd admin economy info <玩家> [世界]` |
| 试算新建顶层领地，输入正整数格数，不检查选区、余额或额度，不扣款 | `/yd admin economy calculate <玩家> <世界> <格数>` |
| 查看数据库状态、规模与关联异常 | `/yd admin database status`、`/yd admin database analyze`、`/yd admin database check` |
| 分页查看未结算流水（只读） | `/yd admin database payments [页码]` |
| 导出、导入、备份 | `/yd admin export …`、`/yd admin import json <文件>`、`/yd admin backup` |
| [清理失效附属权限](STORAGE.md#清理失效附属权限) | `/yd admin flag unused [页码]` 查看，`/yd admin flag clean <命名空间> [页码]` 预览，同一管理员在 10 分钟内用 `/yd admin flag clean <命名空间> confirm` 确认。群组服只读。 |
| 迁移领地和产权 | `/yd admin import dominion`（`dom`）或 `/yd admin import residence`（`res`）预览，同一管理员核对后加 `confirm`，见[迁移步骤](STORAGE.md#从-dominion-或-residence-导入) |
| 查看与撤销迁移 | `/yd admin import list` 列出本服批次，`/yd admin import undo <批次>` 预览，加 `confirm` 撤销未修改的领地树 |
| 在代理上查找和管理 | `/ydnet search <条件>`、`/ydnet info <领地>`、`/ydnet servers`、`/ydnet admin <领地> <操作>` |

> [!WARNING]
> 回退、导入和归属迁移会修改数据。先核对领地和目标节点，按[备份指南](STORAGE.md)保留可恢复的副本。批量操作和 JSON 导入需要先预览，再由同一管理员在十分钟内用相同参数追加 `confirm`。预览过期、被替换或目标变化后须重新检查。

## 权限节点

| 节点 | 默认 | 用途 |
|---|---|---|
| `yiyundomain.use` | 所有人 | 使用主命令 |
| `yiyundomain.create` | 所有人 | 圈地，仍须满足世界规则、限额与价格 |
| `yiyundomain.teleport` | 所有人 | 普通领地传送，包括市场看地和附属发起的传送；预热期间撤销会取消传送 |
| `yiyundomain.wand` | OP | 直接领取工具，不是使用金锄的前提 |
| `yiyundomain.admin` | OP | 管理本服领地 |
| `yiyundomain.admin.bypass` | OP | 可启用所有绕过类别；无参数切换本服全类别绕过，时长按 `rules/access.yml` 的 `default-duration`，默认 15 分钟 |
| `yiyundomain.admin.bypass.<类别>` | 单独授予 | 只可启用指定类别；无参数打开绕过菜单，不授予其他管理命令；使用预设须同时具备所含全部类别 |
| `yiyundomain.admin.network` | OP | 管理全网及离线代管 |
| `yiyundomain.admin.server.<标识>` | 单独授予 | 管理指定服务器 |

命令权限不等同于领地内的建造、容器或交互规则。参见[权限声明](../yiyundomain-paper/src/main/resources/paper-plugin.yml)与[配置示例](CONFIGURATION.md)。
