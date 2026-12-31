# PlaceholderAPI 与 MiniPlaceholders

[文档中心](README.md) · [后端配置](CONFIGURATION.md#领地占位符) · [菜单定制](UI.md) · [附属开发](api/integration.md)

在 Paper / Folia 后端安装接收插件所支持的 PlaceholderAPI 或 MiniPlaceholders，重启后检查启动面板的「接入」一行。两者可同时使用，不需要从 eCloud 下载领地扩展。Velocity 不解析这些变量。

**57 个固定变量 · 5 类动态变量**。除全局表外，请传入在线玩家，位置取该玩家脚下方块，重叠的父子领地取最深一层。PAPI 无在线玩家时，玩家变量返回空串；MiniPlaceholders 需要玩家受众。数值不带单位、千分位或百分号，布尔值为小写 `true` / `false`，文本按玩家语言显示。

## 快速验证

站在领地内，用有对应测试命令权限的玩家执行：

```text
/papi parse me %yiyundomain_domain% · %yiyundomain_role% · %yiyundomain_domain_area%
/papi parse me %yiyundomain_can_raw_build.break%
/miniplaceholders parse me <yiyundomain_domain> · <yiyundomain_role> · <yiyundomain_domain_area>
```

再走到荒野，确认 `in_domain` 为 `false`、`domain` 为空、`domain_or_wilderness` 显示荒野名称。若看到变量原文，先检查接收插件支持的格式、注册状态、变量拼写和规则类别。不要把 `%…%` 和 `<…>` 混写在同一个不支持双重解析的模板里。

## 当前位置

荒野中，本表及层级、交易表里的布尔值为 `false`，除 `domain_or_wilderness` 外的文本和数值为空。**空值不等于数字零**，做数值比较前先判断 `in_domain`。

| PlaceholderAPI | MiniPlaceholders | 类型与含义 |
| --- | --- | --- |
| `%yiyundomain_in_domain%` | `<yiyundomain_in_domain>` | 布尔 · 是否在领地内 |
| `%yiyundomain_domain%` | `<yiyundomain_domain>` | 文本 · 显示名，未设置时用原名 |
| `%yiyundomain_domain_or_wilderness%` | `<yiyundomain_domain_or_wilderness>` | 文本 · 同上，荒野有回退名称 |
| `%yiyundomain_domain_name%` | `<yiyundomain_domain_name>` | 文本 · 用于命令的原始名称 |
| `%yiyundomain_domain_id%` | `<yiyundomain_domain_id>` | 文本 · 领地 UUID |
| `%yiyundomain_owner%` | `<yiyundomain_owner>` | 文本 · 领主名 |
| `%yiyundomain_owner_uuid%` | `<yiyundomain_owner_uuid>` | 文本 · 领主 UUID |
| `%yiyundomain_domain_world%` | `<yiyundomain_domain_world>` | 文本 · 世界名 |
| `%yiyundomain_domain_created%` | `<yiyundomain_domain_created>` | 文本 · 创建日期和时间 |
| `%yiyundomain_size%` | `<yiyundomain_size>` | 文本 · 尺寸、多区域或平面概况 |
| `%yiyundomain_domain_area%` | `<yiyundomain_domain_area>` | 整数 · 水平投影去重面积，不是玩家额度 |
| `%yiyundomain_domain_volume%` | `<yiyundomain_domain_volume>` | 整数 · 区域实际总体积；平面领地为空 |
| `%yiyundomain_domain_regions%` | `<yiyundomain_domain_regions>` | 整数 · 组成领地的区域数 |
| `%yiyundomain_domain_mode%` | `<yiyundomain_domain_mode>` | 文本 · 平面领地或立体领地 |
| `%yiyundomain_domain_mode_key%` | `<yiyundomain_domain_mode_key>` | 标识 · `FLAT` / `CUBOID` |
| `%yiyundomain_state%` | `<yiyundomain_state>` | 文本 · 当前状态 |
| `%yiyundomain_state_key%` | `<yiyundomain_state_key>` | 标识 · `ACTIVE` / `FROZEN`；归档后不再占地 |
| `%yiyundomain_members%` | `<yiyundomain_members>` | 整数 · 直接生效的成员数，不是在线人数；出租期间取租户及其朋友 |
| `%yiyundomain_is_owner%` | `<yiyundomain_is_owner>` | 布尔 · 是否为产权人，不含父级继承 |
| `%yiyundomain_is_member%` | `<yiyundomain_is_member>` | 布尔 · 是否在本级生效成员名单中，不含父级继承 |
| `%yiyundomain_role%` | `<yiyundomain_role>` | 文本 · 管理身份，包含继承 |
| `%yiyundomain_role_key%` | `<yiyundomain_role_key>` | 标识 · `OWNER` / `MANAGER` / `MEMBER` / `GUEST` |

`members` 和 `joined` 按快照中的直接成员名单统计，临时成员到期后随定时清理移出计数。`is_member` 和管理身份在判断时检查有效期。

## 子领地与层级

| PlaceholderAPI | MiniPlaceholders | 类型与含义 |
| --- | --- | --- |
| `%yiyundomain_is_subdomain%` | `<yiyundomain_is_subdomain>` | 布尔 · 是否为子领地 |
| `%yiyundomain_domain_parent%` | `<yiyundomain_domain_parent>` | 文本 · 直属父领地显示名，顶层默认空 |
| `%yiyundomain_domain_root%` | `<yiyundomain_domain_root>` | 文本 · 顶层领地显示名，顶层显示自己 |
| `%yiyundomain_domain_depth%` | `<yiyundomain_domain_depth>` | 整数 · 顶层为 0，逐层加 1 |
| `%yiyundomain_domain_children%` | `<yiyundomain_domain_children>` | 整数 · 未归档的直属子领地数 |
| `%yiyundomain_domain_path%` | `<yiyundomain_domain_path>` | 文本 · 例如 `主城 / 商业街 / 花店` |

## 玩家与额度

| PlaceholderAPI | MiniPlaceholders | 类型与含义 |
| --- | --- | --- |
| `%yiyundomain_profile%` | `<yiyundomain_profile>` | 标识 · 当前限制档案，例如 `vip` |
| `%yiyundomain_owned%` | `<yiyundomain_owned>` | 整数 · 已用领地数量额度 |
| `%yiyundomain_owned_limit%` | `<yiyundomain_owned_limit>` | 整数或无限标记 · 数量上限 |
| `%yiyundomain_owned_remaining%` | `<yiyundomain_owned_remaining>` | 整数或无限标记 · 总额度和当前世界独立限额中较少的剩余名额 |
| `%yiyundomain_owned_percent%` | `<yiyundomain_owned_percent>` | 数值 · `owned / owned_limit` 的百分比 |
| `%yiyundomain_area%` | `<yiyundomain_area>` | 整数 · 已用面积额度，按顶层领地投影面积计算 |
| `%yiyundomain_area_limit%` | `<yiyundomain_area_limit>` | 整数或无限标记 · 面积上限 |
| `%yiyundomain_area_remaining%` | `<yiyundomain_area_remaining>` | 整数或无限标记 · 剩余面积 |
| `%yiyundomain_area_percent%` | `<yiyundomain_area_percent>` | 数值 · 已用面积百分比 |
| `%yiyundomain_has_domain%` | `<yiyundomain_has_domain>` | 布尔 · 全网是否拥有未归档领地，不受所在世界限额口径限制 |
| `%yiyundomain_joined%` | `<yiyundomain_joined>` | 整数 · 全网直接加入的未归档领地数，按生效成员名单统计 |
| `%yiyundomain_rented%` | `<yiyundomain_rented>` | 整数 · 全网作为承租人的未归档领地数 |
| `%yiyundomain_inbox%` | `<yiyundomain_inbox>` | 整数 · 需关注的邮件数，不是所有未读邮件 |

数量沿用档案的世界、本服或全网范围及子领地计数规则，面积按本服或全网统计。附加额度计入上限。无限时上限与剩余默认显示 `∞`，百分比为 `0`；上限为零表示没有可用额度，百分比为 `100`。超额时剩余为 `0`，百分比可超过 `100`，最多保留一位小数。名额只表示额度，不保证所选位置、尺寸或费用符合圈地要求。

## 交易与租约

| PlaceholderAPI | MiniPlaceholders | 类型与含义 |
| --- | --- | --- |
| `%yiyundomain_for_sale%` | `<yiyundomain_for_sale>` | 布尔 · 有对当前玩家可见的有效出售挂牌 |
| `%yiyundomain_sale_price%` | `<yiyundomain_sale_price>` | 数值 · 可见挂牌售价，否则空 |
| `%yiyundomain_for_rent%` | `<yiyundomain_for_rent>` | 布尔 · 有对当前玩家可见的有效出租挂牌 |
| `%yiyundomain_rent_price%` | `<yiyundomain_rent_price>` | 数值 · 可见挂牌每期租金，否则空 |
| `%yiyundomain_is_rented%` | `<yiyundomain_is_rented>` | 布尔 · 有正在处理的租约，含宽限或搬离阶段 |
| `%yiyundomain_is_tenant%` | `<yiyundomain_is_tenant>` | 布尔 · 是否为承租人，租户朋友不算 |
| `%yiyundomain_lease_remaining%` | `<yiyundomain_lease_remaining>` | 文本 · 租期剩余时间，不足一分钟显示秒 |
| `%yiyundomain_lease_remaining_seconds%` | `<yiyundomain_lease_remaining_seconds>` | 整数 · 租期剩余秒数，最低为 0 |
| `%yiyundomain_lease_expire%` | `<yiyundomain_lease_expire>` | 文本 · 合同租期到期时间，不含宽限或搬离期 |

定向挂牌只对指定对象显示，过期后不再显示。最后三个租期变量只向产权人和承租人返回数据，其余玩家得到空串。请使用**按查看者分别渲染**的界面，不要把某名玩家解析出的价格或租期缓存后广播给其他玩家。交易仍须通过[交易系统](TRADING.md)校验。

## 无需玩家的全局变量

| PlaceholderAPI | MiniPlaceholders | 类型与含义 |
| --- | --- | --- |
| `%yiyundomain_version%` | `<yiyundomain_version>` | 文本 · 当前插件版本 |
| `%yiyundomain_server%` | `<yiyundomain_server>` | 文本 · 本服显示名 |
| `%yiyundomain_server_id%` | `<yiyundomain_server_id>` | 标识 · 本服内部 ID |
| `%yiyundomain_server_domains%` | `<yiyundomain_server_domains>` | 整数 · 本服未归档领地数 |
| `%yiyundomain_network_domains%` | `<yiyundomain_network_domains>` | 整数 · 全网未归档领地数 |
| `%yiyundomain_server_for_sale%` | `<yiyundomain_server_for_sale>` | 整数 · 本服有效公开出售数 |
| `%yiyundomain_server_for_rent%` | `<yiyundomain_server_for_rent>` | 整数 · 本服有效公开出租数 |

领地数包含冻结领地和子领地，不含归档；单服的全网数即本服数。市场总数排除定向交易，按快照和秒刷新。使用本节点已同步的内存数据；同步中断或玩家跨区传送时可能短暂滞后。异步解析使用玩家线程最近采集的位置、语言和档案，不等待数据库。

## 动态变量

| PlaceholderAPI 示例 | MiniPlaceholders 示例 | 返回值 |
| --- | --- | --- |
| `%yiyundomain_can_build.break%` | `<yiyundomain_can:build.break>` | 玩家能否破坏方块，本地化文本 |
| `%yiyundomain_can_raw_build.break%` | `<yiyundomain_can_raw:build.break>` | 同一玩家行为规则，布尔 |
| `%yiyundomain_env_explosion.tnt%` | `<yiyundomain_env:explosion.tnt>` | TNT 爆炸环境规则，本地化文本 |
| `%yiyundomain_env_raw_explosion.tnt%` | `<yiyundomain_env_raw:explosion.tnt>` | 同一环境规则，布尔 |
| `%yiyundomain_addon_magic_level%` | `<yiyundomain_addon:magic_level>` | 附属注册的文本，示例命名空间 `magic`、键 `level` |

按需替换[玩家行为](../yiyundomain-paper/src/main/resources/rules/flags/privilege)或[环境规则](../yiyundomain-paper/src/main/resources/rules/flags/environment)的具体键。荒野也会判断当地规则。未知键、分类或类别不匹配不解析。规则结果不含管理员绕过、其他插件和具体事件限制，**不能代替操作时的权限检查**。附属开发见[扩展接口](api/integration.md)。

## 显示设置与模板

后端 `config.yml` 默认值如下。修改后执行 `/yd admin reload`。提示按纯文本插入；`wilderness`、`allowed`、`denied` 留空时使用语言包；`none` 仅用于顶层领地的父级名称，不替换荒野空值或隐藏的交易信息。日期按服务器时区和 Java 日期格式输出。

```yaml
placeholders:
  wilderness: ""
  none: ""
  unlimited: "∞"
  allowed: ""
  denied: ""
  date-format: "yyyy-MM-dd HH:mm"
```

**计分板**：把以下行填入接收插件的文本列表，具体配置键以该插件为准。

```yaml
- "所在区域  %yiyundomain_domain_or_wilderness%"
- "限制档案  %yiyundomain_profile%"
- "领地数量  %yiyundomain_owned% / %yiyundomain_owned_limit%"
- "剩余面积  %yiyundomain_area_remaining%"
```

**菜单条件**：`%yiyundomain_for_rent%` 等于 `true` 时再显示 `每期租金：%yiyundomain_rent_price%`。检查玩家身份可比较 `%yiyundomain_role_key%` 与 `MANAGER`，不要比较翻译后的文本。在逸云领地自己的[界面模板](UI.md)中可用 `<papi:yiyundomain_domain_area>` 引用 PAPI。

**全息显示**：无需指定玩家，直接显示 `本服领地 %yiyundomain_server_domains% · 公开出售 %yiyundomain_server_for_sale%`。
