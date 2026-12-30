# 成员、权限角色与交易

[API 目录](../API.md) · [接入教程](getting-started.md) · [生命周期与线程](extensions.md)

## 成员与权限角色

| 入口 | 主要用途 |
|---|---|
| `memberships()` | `list`、`find`、`isMember` 查看成员；`relation` 区分主人、租户、成员、领地管理员和有效管理角色。`request` / `invite` 返回申请 ID，`resolve` 审批，`manager` / `assign` 变更领地管理员或角色 |
| `roles()` | 按主人列出、创建、重命名和删除角色，换图标、设置规则、指定新成员默认角色 |
| `limits()` | `resolve` 返回匹配档案、来源、尺寸、层级、数量、面积、成员等限制；`usage` 读取实际用量。非玩家所属线程使用最近同步的档案，可能比刚变更的权限稍晚 |
| `pricing()` | `rates` 查询计费档案与来源，`quoteUnits` 按格数试算，`quoteCreate`、`quoteResize`、`deleteRefund` 查询实际选区报价。扩缩差价为负表示退款 |
| `market()` | `sale` 读取挂牌，`sell` 上架，`withdrawSale` 撤销，`buy(actor, expected)` 按确认过的挂牌成交 |
| `rentals()` | `rental`、`list`、`withdrawRental`、`rent`、`renew`、`autoRenew`、`addGuest`、`removeGuest`、`quit`、`reclaim` |
| `upkeep()` | `status` 查询费用、欠费、下次收费时间、免征状态；`pay` 补缴 |

`memberships().requestPermission` 用于申请具体权限。`requestById` 读取单条申请，`pending` 按创建时间列出该领地待处理的申请，`withdraw` 由申请人撤回。展示申请附言等资料前，应由接入方判断玩家是否有查看资格。

金额以 `BigDecimal` 表示，单位与本体经济配置一致。购买传入先前展示的 `Sale`，租用传入确认过的 `Terms`，不要在玩家按下确认后悄悄读取一个新价格替换旧报价。规则变化时应提示重新确认。`DomainLimits.Limit.maximum() == -1` 表示无限制，可直接使用 `isUnlimited()`、`allows(used)`、`remaining(used)`；无限时剩余量为 `Long.MAX_VALUE`。

## 费率与价格明细

```java
var pricing = api.pricing();
var rates = pricing.rates(playerId, worldId);
var source = rates.sources().get("claim-multiplier");
var estimate = pricing.quoteUnits(playerId, worldId, 1000L);
var tiered = estimate.base();
var beforeDiscount = estimate.quote().original();
var payable = estimate.quote().total();
```

`rates` 使用最近同步的计费档案，离线玩家沿用上次记录，档案不存在时回退到 `default`。`sources` 指向 `economy.yml` 的实际继承来源。单价已应用本服已加载世界的覆盖，尚未乘倍率。`tradeFeeRate()` 是已折扣的卖家费率，`tradeFeeMultiplier()` 才是倍率；`effectiveClaimMultiplier()` 已计算当前活动。未接入经济服务时 `economyAvailable()` 为 `false`，仍可查看费率。仅 `unavailable.claim: FREE` 会让未接入时的圈地报价归零，默认拒绝需要实际扣款的操作。

`quoteUnits` 只接受正整数，按面积或体积提供计价格数。它包含阶梯、已有顶层领地数量、活动及附属调价，不验证位置、余额或额度，也不扣款。实际选区可能是子领地，请改用 `quoteCreate` 查询。不要用单价自行重算应付金额，也不要把预览视为锁价。

## 交易与合约快照

`api.market().reprice(actor, expected, price)` 仅允许领主在归属服对仍有效的公开出售挂牌调价。提交 `sale(id)` 取得的完整 `Sale`，不要拼装报价。核心校验挂牌、同主子树版本、编辑权限、交付锁和价格规则；成功时更换挂牌 ID，保留原上架时间、截止时间及成员策略，不发生转账。旧报价不能继续成交或调价；发生冲突时停止旧任务，重新检查报价并取得授权。调度、定价策略及玩家授权由附属负责。

`market().sale` 提供挂牌编号和同主子树版本；`sell` 有指定 `Duration` 的重载。`rentals().rental` 返回 `Terms` 及可能存在的 `Contract`：前者含 `LeaseOptions` 和当前 `Offer`（版本、权限和截止时间），后者含合约 ID、签约时间、截止上限、阶段、预算、保留余额和账单序号。`Terms` 的简化构造器只用于发布，成交必须原样传回服务端给出的 `Terms`。展示私有挂牌时检查 `target`。`quote(domain, periods)` 返回计费区间和金额，首签含押金，续费不含；报价不代表余额和人员资格验证通过。`autoRenew` 的预算重载以 `null` 表示不限。`LeasePhaseChangedEvent` 在同份合约进入宽限、补交恢复、进入搬离等阶段转换时触发；开始和终止仍使用已有事件。详见 [租约配置和资金语义](../TRADING.md)。

- `api.rentals().rentedBy(tenant)` 使用租户索引，`letBy(owner)` 包括出租挂牌和在租领地。`invoices(player, offset, limit)` 异步读账单，每页 1–200 条。按调用者权限限制账单展示。
- 需要交付锁时，先核对[扩展授权](extensions.md#附属授权与生命周期)。
