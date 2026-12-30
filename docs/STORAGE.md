# 存储、备份与迁移

> **破坏性更新：`1.0.0-beta.9` 与 beta.8 及更早版本不兼容。** 本版重新建立 V1 基线，不提供旧版迁移。请先停服并完整备份，使用全新的插件目录和空数据库；请勿覆盖旧数据、伪造标识或在新旧节点间混用。

[文档中心](README.md) · [快速开始](GETTING-STARTED.md) · [常见问题](FAQ.md)

后端在 [storage.yml](../yiyundomain-paper/src/main/resources/storage.yml) 中配置 `database.type`、连接参数及 `database.pool-size`。默认使用 SQLite，文件为 `data.db`，连接池固定为 1。更换连接需要重启，不会自动搬迁数据。群组服改用共享 MySQL、MariaDB 或 PostgreSQL，见[部署指南](NETWORK.md)。数据库结构版本为 V1，与跨服协议和领地 JSON 格式分别管理。先看[升级、离线迁服与故障恢复](UPGRADE.md)。

## 启用与备份

角色簿的 `authority_json` 与角色规则在同一版本事务内保存，包含管理覆盖、委派白名单、团队 UUID、成员期限及带产权时间的分组成员、单地及分组授权和授权期限。旧库即使也写 V1，脚本校验和或字段不符仍会拒绝打开。

**首次安装**：每个方言只执行一份 `V1__domain_storage.sql`，直接建立 39 张业务表和 7 个只读视图，包含账务复核与附属玩家文档。SQLite、MySQL 和 PostgreSQL 各有一份[迁移脚本](../yiyundomain-storage/src/main/resources/db/migration)，MariaDB 复用 MySQL 脚本。与其他插件共用非空数据库时，Flyway 可能先记录版本 0 的基线标记，这不是业务结构版本。

启动、SQLite 备份验证和离线整库复制都会检查迁移历史、脚本校验和、业务表及关键字段。升级已有服务器时，先核对[升级窗口](UPGRADE.md#升级窗口)，不要手改 Flyway 记录、校验和或补列绕过检查。

**备份与恢复**：领地 JSON 只接受同时带有 `"type":"yiyundomain:beta9/domains"` 和 `"format":1` 的文件。导出文件不包含完整的资金、历史和发件箱信息，不能代替整库备份。

1. SQLite 可用 `/yd admin backup` 生成一致副本。离线备份时先停服，一起保存 `data.db` 和可能存在的 `data.db-wal`、`data.db-shm`，不要只复制正在写入的主文件。
2. MySQL、MariaDB 和 PostgreSQL 由数据库管理员做一致性备份，在隔离库验证。首次建库需要建表、建索引、建视图及正常读写权限。
3. 恢复前停掉所有使用该库的节点，同时还原同一时间点的插件、配置、附属和数据库。群组服先启动一台后端，用 `/yd admin database status` 和 `/yd admin database check` 核对数据，再启动相同版本的其余后端和代理。

## 从 Dominion 或 Residence 导入

**迁移领地，不迁移旧服的管理规则。** 保留名称、领主 UUID、真实三维范围、父子关系、有效传送点，以及 Residence 存档中有效的创建时间。即使目标世界设置了 `FLAT`，也不会将外部领地扩大到无限高度。只补充成功导入的领主资料，不覆盖本服已有玩家。不导入成员、个人权限、身份、权限模板、欢迎语、外观、世界规则、限额或经济配置，也不生成这些配置文件。

1. 停服并备份两边的数据，先用隔离副本演练。保留旧插件数据目录，移走旧 JAR，重新启动；原插件还在运行时不能确认。群组服在对应的归属服操作，正式迁移期间不要开放玩家编辑。确认新旧服的玩家 UUID 体系一致，先处理原来的租户、余额、挂牌和隐私设置；**旧租约、资金、隐藏状态不会迁移或自动结算**。
2. 按下表运行预览。报告在 `plugins/YiyunDomain/import/dominion/` 或 `plugins/YiyunDomain/import/residence/` 下的 `report-preview.txt`，不写领地或玩家资料。核对跳过、自动改名、无效传送点、余额和租赁文件提醒；确认原服每一块地都得到妥善处理再开放服务器。
3. 最近一次预览仅在本次启动的 15 分钟内有效，由同一管理员确认。源数据或预览结果变化需重新预览。每 100 块顶层领地及其子树分批提交，实际提交时复核冲突。报告保存为 `report-<批次>.txt`。

| 来源 | 只读输入 | 预览 → 确认 |
|---|---|---|
| Dominion（`dom`） | `plugins/Dominion/config.yml` 指向的数据库，群组服使用 `multi-server.server-id` 筛选 | `/yd admin import dom` → `/yd admin import dom confirm` |
| Residence（`res`） | `plugins/Residence/Save/Worlds/res_*.yml` 的 `Residences`，不扫描临时文件或备份 | `/yd admin import res` → `/yd admin import res confirm` |

也可用完整名称 `dominion`、`residence`。没有改名时自动匹配已加载世界。需要换世界时，在对应的报告目录新建 `mapping.yml`，键为 Dominion 原世界 UUID（旧库用名称）或 Residence 文件名去掉 `res_` 和 `.yml` 后的部分，值为已加载的目标世界名称：

```yaml
worlds:
  old_world: survival
  old_world_nether: survival_nether
```

- **范围**：Dominion 的坐标上界不包含在内，Residence 的两端都包含。Residence 兼容冒号字符串和旧版 `X1` 到 `Z2`，同一领地全部 `Areas` 取精确并集，不填空洞、不裁剪。无法确认产权（含服务器领地、临时 UUID）、世界不明、区域损坏、越界、冲突或父级不合法时跳过并报告。失败的子领地不单独形成保护，务必检查报告。
- **规则**：访客与环境规则留空，跟随本服配置。父子同主按默认方式继承，异主子领地独立。导入不收费，可退款成本为零；绕过普通圈地额度、尺寸和间距，仍检查世界高度和 `advanced/system.yml` 的 `safety` 限制，包括区块数、嵌套深度、区域数量及连通性。默认 `NEARBY` 允许区域间隔 16 格。若预览提示不符合[连通规则](REGIONS.md#限制与计费)，可按需调整 `safety.max-gap`，或将 `safety.connectivity` 设为 `UNRESTRICTED` 以保留远距离飞地，重载后重新预览。导入后计入额度，后续编辑遵循本服限制。
- **重试和撤销**：中断后可重新预览并确认，已导入的领地不覆盖；未修改且范围和产权一致的父领地可补迁子领地。`/yd admin import list` 列出本服仍有领地的批次。`/yd admin import undo <批次>` 查看数量，加 `confirm` 才执行。已修改、出租或包含其他批次及新建子领地的树会保留。撤销不删除玩家资料、身份或模板，不代替整库备份。

## 清理失效附属权限

**临时停用附属不需要清理。** 移走附属 JAR 并完整重启服务器后，未重新注册的 Flag 不再参与权限判断，权限菜单和模板应用也会跳过它们。原有规则和配置默认保留；若附属加载失败，修好后用相同的键重新注册即可恢复。`/yd admin reload` 不会重新注册或卸载 Flag。

确定不再使用该附属时，在维护时段由有 `yiyundomain.admin` 权限的玩家或本服控制台执行。例如 `magic:cast.fire` 的命名空间是 `magic`，不一定等于插件名。

1. `/yd admin flag unused`：查看未注册的附属权限及其规则、申请和配置数量。先检查启动日志，排除附属临时加载失败。
2. `/yd admin flag clean magic`：只预览 `magic` 的失效项。两条查看命令均可在末尾追加页码。内置权限、其他命名空间和仍注册的权限（包括 `enabled: false`）不会清理。
3. `/yd admin flag clean magic confirm`：由同一管理员在最近一次指定命名空间预览后 **10 分钟内** 确认。操作覆盖该命名空间的**所有页**。预览内容变化需重新预览，备份失败不会开始清理。

清理在同一数据库事务中移除相关环境、访客、成员、租约、角色、单项授权和模板规则及字典项，将对应的待处理申请标为过期。保留领地、成员、租约、角色和模板本身，不改历史记录或附属自己的数据。提交后才处理 `flags/addons/<命名空间>/` 及 `cache/config/` 对应副本。只移除已失效且预览后内容未变化的条目，保留同文件中的有效权限；清空且不含引用的附属分类文件会被移除。手写分类和世界配置请自行核对。

- **备份**：插件目录 `backups/flags-<命名空间>-<随机编号>/` 保存清理前受影响的记录 `rules.json` 和匹配的配置文件。SQLite 另存全库一致副本 `data.db`。`rules.json` 不是 `/yd admin import json` 的输入，不支持一键撤销。MySQL、MariaDB、PostgreSQL 请先用数据库工具另做完整备份。
- **群组服只读**：启用跨服或数据库仍有已登记的节点（含离线节点）时，允许查看和预览，不允许确认。本服没有注册的 Flag 可能仍在其他节点使用。

## 表与关系

以下省略 `yiyundomain_` 前缀。每套脚本均有 39 张业务表、7 个视图，不含 Flyway 和数据库内部表。`payment_review` 按操作、行号、原状态和时间保留人工复核凭证，不覆盖原流水。

| 职责 | 表 | 关键约定 |
|---|---|---|
| 领地与区域 | `domain`、`region`、`attachment` | UUID 主键；`name_key` 全网唯一。主表存下一可用区域编号与水平投影并集面积，区域表按领地和区域编号存名称、顺序和闭区间坐标。附加数据按领地、命名空间和键隔离。 |
| 领地分组 | `role_book.authority_json` | 同一主人下组名唯一，按 UUID 引用。分组与玩家团队、授权一同乐观更新；转让、删除时在领地事务里清理旧关联。 |
| 权限和成员 | `flag`、`domain_rule`、`member`、`member_rule` | 字典按完整 `namespace:path` 分配持久编号，清理后重新写入可能获得新编号，不能当成运行时位集下标。未设置不占行。环境和访客分开，成员覆盖依赖成员复合主键。 |
| 角色与模板 | `role_book`、`role`、`role_rule`、`template`、`template_rule` | 角色簿按主人做版本检查，角色顺序独立存储；角色和模板规则都引用字典。 |
| 挂牌和当前租约 | `market_listing`、`sale`、`rental`、`lease`、`lease_rule`、`lease_guest` | 出售与出租共享挂牌元数据。签约后原条件保留但不在市场展示；主租户和朋友不混入领主原成员。 |
| 合约与账单 | `lease_contract`、`lease_invoice` | 合约保存签约方、期限、退款与托管条款、结束原因；账单用合约 ID 和序号去重，与产权变更、删除当前领地解耦。详见 [交易和租赁](TRADING.md)。 |
| 经济和审计 | `spent`、`upkeep`、`operation`、`history`、`payment`、`payment_review` | 实付、维护费、操作、逐领地差异、逐笔结算分开。删除当前领地不删除其历史和资金流水。 |
| 附属玩家数据 | `addon_player_data` | 插件名与玩家 UUID 组成主键。文档修订号用于并发校验，格式版本由附属管理；删除后保留版本。详见[玩家数据 API](api/addons.md)。 |
| 玩家和交互 | `player`、`draft`、`quota`、`inbox`、`request` | 玩家资料按最后出现时间更新，旧消息不覆盖更新的资料；导入不覆盖已有玩家。草稿按玩家、服务器、类型隔离。`workspace` 保存已应用的形状与父级绑定，不保存撤销栈。通知与申请可独立留存。 |
| 群组服 | `server`、`world`、`ticket`、`outbox`、`stream`、`sync_cursor`、`owner_guard` | 实例登记、世界、一次性票据、发件箱、来源序号、消费游标、玩家额度并发控制。 |

时间为 UTC 毫秒，租期为秒。UUID 在 SQLite 用 16 字节 BLOB、MySQL/MariaDB 用 BINARY(16)、PostgreSQL 用原生 UUID。`*_minor` 是放大 100 倍的非负有符号 64 位整数；`123.4500` 存 `12345`，`0.001` 不能直接入账，计价策略需在结算前明确舍入。展示外观、偏好、通知等不需要按字段筛选的内容仍使用结构化文本。

外键只在从属关系明确时级联。父领地关系由快照和诊断检查，不对 `parent_id` 做自动级联删除，避免把需要脱离、转移或保留的子领地一起删掉。SQLite 对成员、规则等复合主键小表使用 `WITHOUT ROWID`，开启外键检查和 WAL。历史以外的领地保护判定只读取不可变快照，不调用 JDBC。

区域变更按区域编号差量落库。读取时重建真实形状、核对面积；`/yd admin database check` 还检查区域顺序、编号、重叠、缺失和在用子领地是否严格落在父级并集内。该检查需要遍历区域，建议在低峰执行。`v_domains.area` 是水平投影面积，不是外包框面积。领地分组与授权一并进入不可变快照，编译时按领地标识和产权时间筛选有效绑定，移动事件不查询数据库。

## 写入与审计

启动时在同一个读事务内加载领地、身份、收件箱、申请、模板和额度。单写线程在写库前构造候选快照，校验版本，按差异更新从属表；后台提交按耗时自适应分组。字典缓存仅在事务提交后发布。纯维护费排期不写历史，欠款、豁免发生变化或存在收支时保留审计。

操作 ID 关联同次修改涉及的领地与资金。历史正文是版本 1 的 UTF-8 前后差异，至少 512 字节且压缩变小时才使用 zlib（`codec=1`），否则保留原文（`codec=0`）。解压后必须小于 16 MiB。列表读主题和可回退标记，不加载正文。回退从当前状态反推，最多检查 1000 条，不倒转经济、租售、所有权和冻结状态，不跨越所有权或世界变更。

七个视图：`v_domains` 查主人、世界、状态和面积；`v_members` 查成员；`v_permissions` 查环境、访客和成员的显式权限（不代表最终授权）；`v_history` 查操作来源和历史摘要；`v_transactions` 查资金流水与关联操作；`v_rentals` 查挂牌与当前租户；`v_lease_invoices` 查历史账单、收款人及租金流水状态。供运维只读查询，附属开发应使用 [公共 API](API.md)。

```sql
SELECT name, owner_name, server_id, world_name, state, area FROM yiyundomain_v_domains ORDER BY area DESC LIMIT 20;
SELECT domain_name, subject_type, flag_key, value FROM yiyundomain_v_permissions WHERE domain_name = 'Town';
SELECT status, COUNT(*) AS entries FROM yiyundomain_v_transactions GROUP BY status;
```

## 资金流水

`(operation_id, line_no)` 唯一。外部经济插件和数据库没有共同事务，不能承诺跨进程恰好一次。流程如下：

- 有付款人时，在调用经济插件前独立提交 `WITHDRAWING`；一组后台扣款合并预登记。明确未扣款标为 `FAILED`。允许系统垫付的退款若未从原付款人扣到钱，成功事务内将实际付款人记为空。
- 业务提交成功，无收款人则为 `SETTLED`；有收款人先记 `COMMITTED`，入账成功后改为 `SETTLED`。确认业务回滚后，只补偿已确认扣出的款项，状态为 `REFUND_PENDING` → `REFUNDED`。
- 外部调用结果不明或入账失败时保留 `UNCERTAIN`；若连状态更新都失败，可能仍停在前一状态。扣款或业务提交结果不明、补偿失败时暂停本进程修改，不盲目退款或重试。资金意图可能没有对应的已提交操作，因此不使用指向 `operation` 的强制外键。
- 启动时发现超过一分钟的未结算流水会告警。定期清理只清掉过期的 `SETTLED`、`REFUNDED`、`FAILED` 流水，仍关联未结算流水的操作元数据保留。历史正文按独立保留期清理。

**异常处理**：先停止相关交易或节点，按操作 ID、行号、付款人、收款人、金额、手续费和时间核对数据库、控制台与经济插件账本。短暂处理中并非故障；`COMMITTED` 不证明对方一定没有收到钱，`WITHDRAWING` 也不证明已经扣款。确认实际差额后再由管理员处理并留档。启动和运行中检查未复核的流水，详见[资金复核](UPGRADE.md#资金复核)。

## 跨服与运维

- 心跳登记比较旧实例和上次心跳，业务事务核验当前写入实例。正常下线可直接接管，崩溃后需等待旧心跳超时；各机器应同步时钟。全网额度下的普通圈地、扩缩及买入按玩家加锁并比较持有领地的 ID 和版本。冲突后刷新，原请求不自动视为成功。
- 同一事务写入业务数据、来源序号和发件箱；成功后逐条发布。非业务消息不占业务序号。增量对账每次最多读取 512 条，按签名消息定位变化，必要时从库重读，不重放历史经济调用。所有刷新成功才推进游标。序列缺口、超量、无法解码时改为全量复核。启动、重连、手动和每 15 个正常周期也做全量复核。发件箱保留约一小时，不是永久事件日志。
- `/yd admin database status`：记录数、未结算和未投递数量、是否暂停；SQLite 还显示主文件页容量与可复用空间，不含 WAL。
- `/yd admin database check`：父子关系、无效挂牌、异常游标、SQLite 外键违规数量。不是全库物理校验，也不自动修复。
- `/yd admin database payments [页码]`：按更新时间从早到晚列出未结算流水，每页 10 条。以上三个命令单服要求 `yiyundomain.admin`，群组服要求 `yiyundomain.admin.network`，由 IO 线程查询。
- `/yd admin reconcile`：手动全量对账；`/yd admin backup`：SQLite 一致副本。外部数据库使用各自备份工具。

排查写入或结算延迟时，先做[实服排查](PERFORMANCE.md#实服排查)。如需比较不同版本，请在隔离环境中使用独立的数据库副本做[交替对照](PERFORMANCE.md#如何比较结果)。

## 玩家显示偏好

[地形描边](BORDERS.md#地形描边)保存在玩家偏好 JSON 的 `terrain` 字段，可取 `AUTO`、`ON` 或 `OFF`；缺少此字段时使用 `AUTO`。禁用个人覆盖不会将服务器默认值写回玩家资料。
