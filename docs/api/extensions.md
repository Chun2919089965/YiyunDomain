# 插件扩展、授权与线程

[API 目录](../API.md) · [接入教程](getting-started.md) · [生命周期与线程](extensions.md)

## 附属授权与生命周期

`YiyunDomain.paper().attach(this)` 仅用于已启用、由 Bukkit 注册的真实插件实例。相同插件在有效期内复用上下文。优先通过 `scope` 注册监听、占位符、命令、约束、页面、按钮、频道和政策回调；插件停用后自动逆序清理。也可提前调用返回的 `Registration.close()`，或在 `onDisable` 主动 `scope.close()`。用全局 API 取得的其他注册句柄需要自行关闭，也可用 `scope.track(handle)` 托管。`scope.onReload` 只在整套新配置成功发布后通知，适合清理自己的缓存。

`advanced/settings.yml` 中按插件描述文件的实际名称授权，例如：

```yaml
addons:
  trusted-plugins:
    - MyClaimTool

  administrators:
    - MyDomainAdmin

  policy-providers:
    - MyRewards

  delivery-providers: []
  share-database: false
```

- `trusted-plugins`：允许用 `scope.editor()` 提交 `DomainEditor.Options.of(getName()).chargePrice(false).ignoreSizeLimit(true)`。不等于管理员权限；仍检查冲突、数量、世界高度等。未授权返回 `Failure.NoPermission`。
- `administrators`：允许使用 `scope.editor()` 和 `DomainActor.plugin(getName())` 做管理操作，包括直接过户和绕过检查。全局 `api.editor()` 不接受这类身份，仅填写一个名称不能获得授权。
- `delivery-providers`：默认空。授权后通过 `scope.delivery()` 操作，写入前检查 `scope.has(AddonContext.Capability.MANAGE_DELIVERY)`。在有效租约期间调用 `acquire(domain, contractId, reason)`，同插件同合约重复申请幂等；用 `pending(domain)` 核对，结束且处理完毕后由原插件 `release(domain, contractId)`。必须检查异步结果。附属自行持久化任务和恢复进度，参见[交付锁](../TRADING.md#多区域和交付锁)。
- `policy-providers`：允许 `scope.priceModifier` 和 `scope.extraQuota`。前者返回调整后的应付金额，按注册顺序接收前一个结果，只处理正价圈地和扩张，不修改退款；后者返回数量与面积的**增量**，此处 `-1` 是减少一份，不是无限制。配置取消授权后已注册的提供者也不再调整价格和额度。
- `share-database`：控制 `storage().dataSource()` 是否可用，是全局开关。只在自己的 IO 任务中使用并尽快关闭连接；表名使用 `yiyundomain_<附属名>_<表名>`，不要关闭连接池或读写本体内部表。授权是协作接口，不是同一 JVM 内的安全沙箱。图鉴接入不需要以上特殊授权。

```java
if (scope.has(AddonContext.Capability.MODIFY_POLICIES)) {
    scope.priceModifier(charge -> charge.amount().multiply(new BigDecimal("0.90")));
    scope.extraQuota((playerId, worldId) -> new AddonContext.Quota(1, 256));
}
```

回调应快速、确定、无副作用。报价和预览可能重复调用；不要在回调中扣钱、发奖、访问世界或进行网络请求。约束用 `scope.constraint`，返回空表示通过，返回翻译键表示拒绝。

## 类型化附加数据

```java
DataKey<Integer> level = DataKey.integer(scope.namespace(), "level");
int current = api.attachments().get(domain.id(), level).orElse(0);
api.attachments().put(domain.id(), level, 3).thenAccept(this::handleEdit);
```

`DataKey` 支持文本、整数、长整数、小数、布尔、UUID、Instant 和自定义编解码。命名空间和键使用 1–64 位小写字母、数字、点、短横线或下划线，`yiyundomain` 保留。单值最多 16,384 个字符。`all` 读取一个命名空间，`update` 用 `Map<String, Optional<String>>` 一次改多个键，空值表示删除。先读后写不是原子计数器；编解码失败不会自动修正数据。

附加数据跟随领地过户和归档，删除领地时清除。玩家的终身成就不能只存在领地上。

- `api.attachments().compareAndSet(domainId, version, namespace, values)` 在写线程核对领地版本，成功才一起修改该命名空间中的键。冲突后重新取快照、计算新值，勿重发过期补丁。

## 线程与性能

1. 只读快照可跨线程读取，但连续两次调用可能观察到不同版本。缓存稳定 ID 和版本；不要把 `DomainSearch`、`DomainEdit`、批次或跨界游标共享给多个线程。
2. 领地提交和对应事件通常在写线程执行，传送结果可能在玩家线程或 IO 线程通知。异步完成回调也可能直接在注册回调的线程执行。不要在写线程、玩家线程或区域线程调用 `join()`、阻塞式 `get()` 或同步访问数据库。回调中的 Bukkit 操作应投递回对应实体或区域调度器，处理离线、退休和插件已停用的情形。
3. UI 渲染、按钮和图形点击在玩家线程执行。`ui().open` 在目标玩家线程调用。`players()` 接收 UUID 并安排玩家操作。编辑会话失败时可能立刻回调空值，不要假定所有路径都能访问在线玩家。
4. 成就采用实时订阅和附属侧持久化去重；大区域检测用短生命周期的批次，不要把排行榜、历史或全服搜索放入移动事件。
