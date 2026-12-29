# 升级、恢复和离线迁移

当前版本使用数据库 V1、后端和代理配置 V1、跨服协议 1、领地 JSON 格式 1。首次安装按[快速开始](GETTING-STARTED.md)操作，无需升级参数。升级前保留原 JAR，在隔离环境验证保护、经济、地图与跨服。

从[发行页面](https://github.com/Chun2919089965/YiyunDomain/releases)下载通用 JAR，核对同一版本正文中的 SHA-256。Windows 可用 `Get-FileHash .\YiyunDomain-1.0.0-beta.8.jar -Algorithm SHA256`，Linux 可用 `sha256sum YiyunDomain-1.0.0-beta.8.jar`，请替换为实际文件名。摘要不一致时不要安装。自行编译的 JAR 带有不同的构建信息，不能使用官方发行包的摘要校验。

## 升级窗口

**`1.0.0-beta.7` → `1.0.0-beta.8`**：数据库及跨服协议不变。备份后同步更换后端和代理并重启。默认补齐 13 项[特殊行为规则](CONFIGURATION.md#特殊行为保护)；关闭了 `append-missing-flags` 的服务器可对照新版 `flags/` 手动补齐。

**`1.0.0-beta.6` → `1.0.0-beta.7`**：停服备份，代理和所有后端一起更换通用 JAR 并重启。无需迁移数据库。后端会保留已有的 `updates` 开关、启动延迟、检测间隔和忽略列表。想采用新的定时设置，请将 `config.yml` 的 `updates.startup-delay-seconds` 改为 `10`，`updates.interval-hours` 改为 `6`。新增的[进服刷新和重复提醒](CONFIGURATION.md#版本检查)缺项时分别使用 60 分钟和 12 小时。用 `/yd admin update status` 核对实际设置。

**`1.0.0-beta.5` → `1.0.0-beta.6`**：停服备份，替换代理和所有后端的通用 JAR 并重启。无需迁移数据库或重建配置。后端 `config.yml` 新增 `placeholders`，缺项使用默认值。只需安装计分板或菜单所用的占位符插件，无需单独下载领地扩展。按[占位符对照表](PLACEHOLDERS.md)核对旧变量、荒野和菜单条件。

**`1.0.0-beta.4` → `1.0.0-beta.5`**：停服备份，替换代理和全部后端的通用 JAR 并完整重启。无需迁移数据库或重新生成配置。

- 启动后核对面板中的保护状态。需要单行摘要时，将后端 `advanced/settings.yml` 或代理 `config.yml` 的 `logging.startup` 设为 `MINIMAL`，下次启动生效。详见[启动日志](CONFIGURATION.md#启动日志)。
- 后端默认开启[版本检查](CONFIGURATION.md#版本检查)。如果旧 `config.yml` 里已有 `updates.enabled: false`，升级后仍为关闭。需要提醒时改为 `true`，执行 `/yd admin reload`，再用 `/yd admin update status` 核对。

**`1.0.0-beta.3` → `1.0.0-beta.4`**：停服备份，代理与后端一起更换 JAR 并完整重启，无需迁移数据库。若手动建立过大小写不同的同名档案，先合并 `limitations/` 中的重复文件，以及同一 `profiles` 或 `groups` 节内的重复项。启动后执行 `/yd admin limits check` 和 `/yd admin economy check`，再用 `/yd admin limits list` 核对档案和继承顺序。

**公开版 `1.0.0-beta.2` → `1.0.0-beta.3`**：停服备份后，替换代理和全部后端的 JAR 并完整重启。保留原数据库和配置，不需要迁移参数。连续执行两次 `/yd admin reload`，检查提示和前缀；群组服在后端新建测试领地，用 `/ydnet info <领地>` 和 `/ydnet search world:<世界名>` 核对位置。

跨版本升级时，逐项核对中间版本的变更，再按以下步骤操作：

1. 关闭入口，排空跨服操作，停掉所有后端和代理。保留原 JAR、完整配置、附属、世界及经济插件的匹配快照。外部数据库须由管理员做一致性备份并在隔离库验证。
2. 需要升级数据库结构时，等待旧节点心跳过期（至少五分钟），只启动一个升级节点。SQLite 自动创建并验证 `backups/before-v<原版本>-*.db`。外部库仅在已验证备份后，于该节点的 `-jar` 前添加 `-Dyiyundomain.backup-for-schema=<目标版本数字>`，升级后移除。插件申请数据库互斥锁，并在迁移前后检查业务关联。锁冲突或校验失败时不要强行重跑或修改迁移记录。
3. 检查 `/yd admin doctor`、`/yd admin database check`、`/yd admin database payments`、`/yd admin config check`。确认不是 `observeOnly`，用非管理员账号验证访客、成员、楼层和跨界行为。核对产权、租期和外部余额后再部署同一构建到其他节点。
4. 回退时先停服，整体恢复同一时间点的程序、配置和数据库。不要让旧程序打开更高版本的库，也不要混用旧 WAL 文件和恢复副本。恢复不会撤销外部转账，须单独核对经济系统。

## 配置升级

**经济配置归并（不涉及数据库）。** 启动时若检测到旧字段，插件在副本中验证后，将原文件一起备份到 `backups/config-<编号>/`，再按新版注释模板生成 `economy.yml`。旧经济文件中的自定义注释可在备份中查阅。新旧键存在不同值、档案引用无效或有重复项时停止迁移，核对报错路径后再试，不要直接删掉旧文件。在线可先用 `/yd admin config upgrade preview` 查看变更；迁移后用 `/yd admin economy check` 检查，重载后用 `economy info` 核对实际价格。

| 原位置 | `economy.yml` 新位置 |
|---|---|
| `price.per-block`、`price.tiers`、`price.extra-per-domain`、`price.subdomain-rate` | `claim.price-per-block`、`claim.tiers`、`claim.extra-per-domain`、`claim.subdomain-multiplier` |
| `upkeep.per-block`、`promotion.rate` | `upkeep.price-per-block`、`promotion.multiplier` |
| `limitations/<档案>.yml` 的 `economy.claim-rate`、`upkeep-rate`、`trade-fee-rate` | `profiles.<档案>` 下的 `claim-multiplier`、`upkeep-multiplier`、`trade-fee-multiplier` |
| 限制档案的 `teleport.cost` | 默认档案移到全局 `teleport.cost`，其他档案移到 `profiles.<档案>.teleport-cost` |
| `worlds/*.yml` 的 `economy.price-per-block`、`economy.upkeep-per-block` | `worlds.<实际世界名>.claim-price-per-block`、`upkeep-price-per-block`；共用文件的世界分别展开，旧 `worlds/default.yml` 单价按原优先级成为全局生效值 |

版本检查已并入 `config.yml` 的 `updates`。首次启动时，若主配置尚无该节且旧 `updates.yml` 有效，插件迁移原有开关、通道、间隔、通知和忽略列表，核对成功后将原文件移入 `backups/updates-*.yml.bak`。若两处都有配置，主配置优先，旧文件不覆盖新值。旧配置选择的 `STABLE` 会保留；需要跟随当前 Beta 版本时请改为 `AUTO`。配置和数据库版本仍为 V1。

自定义语言时，聊天、命令和通知放在 `lang/<地区>/*.yml` 的 `messages` 中；菜单文案放在对应 `ui/chest/`、`ui/dialog/` 页面的 `texts` 中，共享文字放在 `ui/common.yml`。代理语言文件使用 `lang/<地区>.yml`。详见[定制指南](UI.md)。

后端以 [storage.yml](../yiyundomain-paper/src/main/resources/storage.yml) 为唯一存储配置，代理单独使用 `config.yml`。升级时保留数据库连接和节点标识。检测到冲突的存储配置或已有数据却缺少存储配置时，插件会拒绝启动，不回退到其他数据库。

后端和代理使用 `schema-version: 1`，拒绝重复、无效或更高的版本号。可识别的未标记文件按 V1 校验，受管理的配置在补齐时写入版本号。后端补齐缺项时保留明确值和注释，修改前写入 `backups/config-<编号>/`；每个文件单独替换，多文件写入失败时尽力还原。

`/yd admin config check` 在临时副本中加载设置和界面，不发布到线上。`config diff` 或 `config upgrade preview` 预览补齐项，`config upgrade confirm` 须由同一管理员在十分钟内执行，预览过期、被替换或原文改变时重新预览。写盘后按需[重载或重启](CONFIGURATION.md#重载与恢复)。

控制台先执行 `yd admin config restore config-<编号>`，核对预览后在相同命令末尾加 `confirm`。只还原该备份中存在且受管理的文件；不在线更换数据库设置或网络参数。若 `.config-upgrade-pending` 存在，说明写入或回滚中断。保持停服，读取标记中的目录名，核对 `backups/` 对应目录并按原相对路径恢复全部受影响文件，检查无误后才移走标记并重启。不要只删除标记。备份可能含密钥，不要发到 Issue。Velocity 仅在为未标记配置补写版本号前保存 `config-unversioned-*.bak`，见[群组服部署](NETWORK.md)。

## SQLite 备份

`/yd admin backup` 保留原有独立数据库副本命令。`/yd admin backup create` 生成 ZIP，`backup list` 列出托管 ZIP，`backup verify <文件名>` 校验条目摘要、数据库完整性、外键和结构版本。`backup info <文件名>` 也执行校验。**只在本机控制台**执行 `yd admin backup stage <文件名>`，将验证过的内容解压到新的 `backups/restore-…`；不会在线覆盖、删除或重载任何生产数据。先在隔离环境开服验证，再停服替换。

`backup.yml` 默认每天按服务器当地时间 04:00 后首次检查备份，保留最近 7 日、4 周、3 月的代表副本。`include-settings` 默认包含根目录 YAML 和配置目录内的 YAML、语言文件，可能包含数据库密码及网络密钥。限制数据目录权限、加密异地存储，只恢复可信来源。手工 ZIP、升级副本和配置备份不参与轮换。预留数据库快照、压缩包和解压验证空间。在线备份不保证配置、世界和经济账本处于同一时间点。

托管 ZIP 总是包含备份时存在的 `operations/<操作UUID>.lock`，即使没有打包设置。恢复时保留当前节点和备份两边尚未核对的锁，不要用旧目录覆盖较新的故障记录。单独的 `.db` 副本不含锁。完整审计日志、已复核凭证、世界、外部经济及代理目录需要另行备份。SQLite 的批量管理、JSON 导入和第三方导入或撤销会先创建手工保护副本；备份失败则中止。外部库请在操作前自行建立一致副本。

## 故障保护

当 `onEnable` 已注册登录守卫，但平台初始化失败时，插件保持守卫并拒绝新登录。修复后完整重启。JAR 缺失、依赖加载阶段失败、其他插件主动禁用、已在线玩家不受此守卫兜底；生产环境仍须由代理或外部启动流程控制开放。运行中发现账务结果不明或健康检查无法连接数据库时，保留最后快照并暂停领地写入。不要把快照当作所有节点实时一致的证明。

`/yd admin integrity check full` 同时显示数据库和内存的领地数、未注册权限数、未加载世界、传送点告警及跨服状态。两个读数不是同一事务，写入或同步期间可能短暂不同；停写后复查。`teleportWarnings` 只提示核实传送点，不能据此自动改地或改坐标。`/yd admin audit` 查询本节点 UTC 日志，最多返回 50 条；日志可能含 UUID，需限制访问并自行管理留存。

`/yd admin report` 仅生成本地汇总文本，不包含原始配置、密码、连接串、玩家名、坐标或 UUID；分享前仍需检查。`/yd admin integrations` 查看可选依赖启用状态。[版本检查](CONFIGURATION.md#版本检查)默认开启，升级时保留已有的 `updates.enabled: false`。自动检查和手动执行 `/yd admin update check` 都只查询 GitHub 最近一页公开发行（最多 100 条），不下载、替换或运行远端代码。

## 资金复核

`UNCERTAIN` 立即需要核对；单服重启时未完成的流水也需核对。群组服和运行中的检查对普通处理中流水留五分钟。出现异常后停止相关操作，使用 `yd admin database payments [页码]` 比对外部经济账本、付款人与收款人、手续费以及实际差额。需要人工调整时先在经济系统处理并留凭证。

仅使用控制台，按显示的操作 UUID、行号、状态和 ISO 时间逐笔复核。流水至少静置五分钟，不要在凭证里写密钥或个人信息：

```text
yd admin finance review <操作UUID> <行号> <状态> <更新时间> confirm <核对凭证号>
```

只写入 `payment_review`，不修改原流水、不扣钱、不自动补偿。原记录发生变更后旧复核失效。所有节点核对完毕再完整重启，不通过反复重启绕过核对。

`yd admin finance incidents` 另列本节点提交结果不明的操作。即使没有对应的流水，也要核实数据库提交结果、外部余额和审计记录。确认处理完毕后，仅在该节点控制台执行 `yd admin finance ack <操作UUID> confirm <核对凭证号>`，再完整重启。此命令只归档故障锁，不等于逐行 `review`，也不会直接恢复写入。保留 `.reviewed` 和真实凭证以便追溯。

## 离线整库复制

仅支持当前基线的源库。源和目标只使用隔离副本。使用源码及 Java 25，将 [示例](examples/transfer.example.properties) 复制为根目录的 `transfer.properties`，限制读权限。SQLite 使用 `.file`；其他数据库使用 `.type`（MYSQL、MARIADB、POSTGRESQL）、`.host`、`.port`、`.database`、`.user`、`.password`。属性前缀是 `source` 或 `target`。Windows 路径用正斜杠。先创建空目标库或 SQLite 父目录，禁止使用生产库作为目标。

```text
./gradlew :yiyundomain-storage:offlineTransfer --args="transfer.properties preview"
./gradlew :yiyundomain-storage:offlineTransfer --args="transfer.properties confirm"
```

预览检查当前结构、节点、映射冲突和表行数，不创建目标文件。确认停服并备份后将 `offline-and-backed-up` 改为 `true`。确认阶段重新检查，复制 41 张本体表（含账务复核记录和附属玩家文档），在同一目标数据事务内核对行数和几何，提交后重新读取领地并检查关联。若失败可能留下已初始化或已复制但未通过最终校验的目标库，禁止切换；保留原库，另建空目标重试。不要在公开日志中贴出连接信息。

仅在已经核验身份、确认目标未占用时，添加 `player.<源UUID>=<目标UUID>` 或 `world.<源UUID>=<目标UUID>`。不按玩家名猜测，不合并身份。映射会改变副本中相应的账本引用和历史字段；请保留原始审计库。附属玩家文档的 `player_id` 随身份映射，但附属自建表、任意文本、附属私有数据内的 UUID、已发布的网络消息及外部经济余额不会改写。先核对数据和插件协议，迁服前排空消息和票据。`repair-areas=true` 只在目标库按实际区域重算派生面积；不会自动移动领地、裁剪重叠范围、改变产权或执行转账。
