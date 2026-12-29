# 命令与权限

[文档中心](README.md) · [快速开始](GETTING-STARTED.md) · [常见问题](FAQ.md)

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
| 管理领地组合、批量增删成员或应用访客模板 | `/yd group` |
| 添加成员，默认就能建造 | `/yd member add <玩家>` |
| 显示脚下领地的边界 | `/yd border` |
| 管理网页地图标注、颜色和隐私 | `/yd menu` → 外观 → 网页地图 |
| 查看全部命令 | `/yd help` |
| 切换箱子 / 对话框界面 | `/yd ui chest`、`/yd ui dialog`、`/yd ui auto` |

**回收站不是删除撤销。** 仅能存放本人在本服当前世界的正常顶层领地，最多 10 块。先处理子领地、冻结、欠费、挂牌、租约和交付锁。放入后不退款、不保留原地保护；恢复需要创建权限，重新校验当前世界规则、区域冲突与额度。管理员归档和直接删除的领地不在个人回收站内。

## 管理与诊断

| 操作 | 命令 |
|---|---|
| 领取圈地工具 | `/yd wand` |
| 查看审计 | `/yd admin audit [YYYY-MM-DD [过滤词]]`（UTC） |
| 诊断、脱敏报告与依赖 | `/yd admin doctor`、`/yd admin report`、`/yd admin integrations` |
| [手动检查更新](CONFIGURATION.md#版本检查)、查看状态与已缓存的更新日志 | `/yd admin update check`、`/yd admin update status`、`/yd admin update changelog` |
| 忽略当前推荐版本，或恢复指定版本（省略时恢复最近一项） | `/yd admin update ignore`、`/yd admin update unignore [版本号]` |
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
| 查看在线玩家最近一次被拒绝的权限、位置、原因和观察状态；实体交互还会显示主副手、鱼钩命中或收竿等动作及目标类型 | `/yd admin inspect <在线玩家>` |
| 诊断飞行许可、授飞规则、运行策略、能力来源和下落保护 | `/yd admin flight <在线玩家>` |
| [检查和重载界面](UI.md)，预览页面、补写缺失的布局（可指定 `chest` 或 `dialog`） | `/yd ui check`、`/yd ui reload`、`/yd ui preview <页面> [类型]`、`/yd ui export <页面> [类型]` |
| 列出语言，检查、对比、重载非界面消息与投递规则 | `/yd admin lang list`、`/yd admin lang check`、`/yd admin lang diff`、`/yd admin lang reload` |
| 查消息来源、预览模板、搜索键或文本、导出内置语言 | `/yd admin lang info <键>`、`/yd admin lang preview <键>`、`/yd admin lang search <关键词>`、`/yd admin lang export <zh_CN或en_US>` |
| 搜索、管理任意领地（冻结、转让、改权限、归档、恢复……） | `/yd admin search <条件>`、`/yd admin domain <领地> <操作>` |
| 查看修改历史，退回到某次修改之前 | `/yd admin domain <领地> history`、`/yd admin domain <领地> rewind <编号> confirm` |
| 查看档案匹配顺序、检查磁盘上的设置（不应用） | `/yd admin limits list`、`/yd admin limits check` |
| [新建档案](CONFIGURATION.md#经济配置)（名称不分大小写，Tab 补全已加载的父档案） | `/yd admin limits create <档案名> [父档案]`，如 `/yd admin limits create SVIP VIP` |
| 查询玩家在指定世界的实际额度和来源 | `/yd admin limits <玩家> [世界]` |
| [核对经济配置](CONFIGURATION.md#经济配置)（只检查不应用）、查询当前费率和来源 | `/yd admin economy check`、`/yd admin economy info <玩家> [世界]` |
| 试算新建顶层领地，输入正整数格数，不检查选区、余额或额度，不扣款 | `/yd admin economy calculate <玩家> <世界> <格数>` |
| 查看数据库状态、检查关联数据 | `/yd admin database status`、`/yd admin database check` |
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
| `yiyundomain.admin.bypass` | OP | 使用旁路模式 |
| `yiyundomain.admin.network` | OP | 管理全网及离线代管 |
| `yiyundomain.admin.server.<标识>` | 单独授予 | 管理指定服务器 |

命令权限不等同于领地内的建造、容器或交互规则。参见[权限声明](../yiyundomain-paper/src/main/resources/paper-plugin.yml)与[配置示例](CONFIGURATION.md)。
