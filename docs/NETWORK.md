# 群组服部署

[文档中心](README.md) · [快速开始](GETTING-STARTED.md) · [常见问题](FAQ.md)

> [!IMPORTANT]
> 先[按来源版本确认升级路径](UPGRADE.md#升级窗口)。每个后端使用独立节点标识，全部后端共用一个外部数据库。不要把多台服务器接到同一份 SQLite 文件。

所有后端和代理统一使用协议 1。升级时先停服并完成[数据库备份与迁移](STORAGE.md)，再让所有节点使用同一份 JAR。即使插件版本号或协议数字相同，也不要混用不同构建。

领地分组、玩家团队、独立授权与管理例外随权限角色的乐观版本原子同步。自动授权条件由各节点在玩家所在区域取样，不传输其他插件的整份权限缓存。各服应配置相同的 `rules/access.yml` 和身份提供者。个人旁路不随转服携带，远程管理按归属服授权复核。

消息信封与中转握手签名均使用 `yiyundomain:v1/network` 和协议号 1。不能识别的消息会被拒绝，不作为已投递消息确认。停服前等待跨服操作结束，按[升级窗口](UPGRADE.md#升级窗口)安排停机与恢复。

可以在后端 `storage.yml` 用 `database.password-env`、`network.secret-env`、`network.redis.password-env`，在代理 `config.yml` 用 `secret-env`、`redis.password-env`。值是启动进程可读的环境变量名，例如 `YD_NETWORK_SECRET`，不是密钥本身。对应明文字段必须清空，尤其是代理首启生成的 `secret`。变量名无效、未定义、内容为空或两种来源同时填写时拒绝启动。各节点必须读取同一网络密钥；改动后重启，不要将凭据粘贴到诊断报告。

代理 `config.yml` 使用 `schema-version: 1`。启动时自动展开配置和语言文件中的行内集合，改写前在同目录保存 `config-format-*.bak` 或 `<地区>.yml-format-*.bak`；同时补写版本号时只备份一次，文件名为 `config-unversioned-*.bak`。配置备份含敏感凭据，请妥善保管。

`guarded-servers` 指定需要守卫的 Velocity 服务器，默认空列表 `[]` 关闭。服务器名应与后端节点标识一致。仅列入通过代理中转或 Redis 与此代理通信的后端，保留独立的大厅或维护入口。修改后重启代理。

```yaml
guarded-servers:
  - survival
  - plots
```

代理连接正常且收发时间都在有效期内才接受在线心跳。`RUNNING` 和 `DEGRADED` 放行；`READ_ONLY` 仅在 `guard-allow-read-only: true` 时放行，默认拒绝；`STARTING`、`OBSERVE_ONLY`、`UNKNOWN`、停机及离线均拒绝。旧心跳缺少状态时按 `UNKNOWN` 处理。守卫只控制新接入，不踢出已有玩家，也不能替代后端权限检查或防火墙。

可在代理 `config.yml` 中添加 [启动日志设置](CONFIGURATION.md#启动日志)。未填写 `logging` 时默认显示标准面板，不需要重新生成密钥。

## 使用 Velocity

1. 在 Velocity 和每台后端安装**同一份通用 JAR**。代理首次启动生成 `plugins/yiyundomain/config.yml`，包含随机密钥。已有单服先阅读[迁入现有领地](#迁入现有领地)。
2. 后端只需编辑 `plugins/YiyunDomain/storage.yml`。先保持 `network.enabled: false`，在 `database` 下填写同一个 MySQL、MariaDB 或 PostgreSQL 数据库的连接设置。先用一台后端初始化并核对数据。
3. 为每台后端分别填写 `network.server-id`（对应 `velocity.toml` 的服务器名，不能重复），将代理的 `secret` 复制到 `network.secret`。
4. 代理的 `transport` 和后端的 `network.transport` 统一为 `PROXY`（代理中转）或 `REDIS`。核对 `network.proxy` 或 `network.redis` 下的地址和端口；经过不受信任的网络时启用 TLS。
5. 在所有后端的 `storage.yml` 中设置 `network.enabled: true`，重启代理与后端。通过 `/yd admin servers` 或 `/ydnet servers` 确认所有节点在线，再验证跨服查询与传送。

出售、出租、传送收费要求经济插件在各服之间共享余额。领地数量要按全网合计时，设置额度方案的 `domains.scope: NETWORK`，默认 `SERVER` 只按本服统计。管理员可按[本服、指定服或全网](COMMANDS.md#权限节点)分开授权。

跨服传送在玩家进入目标服后复核票据、当前领地及管理员范围，再执行传送。跨服调整他人领地时，目标服还需 `yiyundomain.admin.bypass`。临时授权限定当前单区域或多区域编辑草稿和领地版本，最长 5 分钟，退出编辑、失去资格或版本变化后失效，不会开启全局绕过。合并、拆分成独立领地等其他操作仍使用常规授权。

## 迁入现有领地

保留组合、租约和流水时优先使用[离线整库复制](UPGRADE.md#离线整库复制)，只向新的空库迁移。下面的 JSON 方式仅供部分数据交换。

> [!WARNING]
> JSON 是领地交换格式，不是全量迁移。它不含组合、完整账本或历史，带有效合约或交付锁的领地会跳过。导入后检查报告和冲突，确认保护范围再开放玩家访问。

- **从 SQLite 迁入**：先备份原库，在切换数据库前执行 `/yd admin export`。配置共享库并重启后执行 `/yd admin import json <文件>`。逐服操作，先在副本上核对导入报告，完成后再开启群组服。
- **已使用共享库，仅更改标识**：确认旧节点不再写入。使用新标识开启群组服后，在对应后端执行 `/yd admin migrate <旧标识>`。从未改过标识的单服默认为 `default`；多台服务器曾使用相同标识时不要盲目批量迁移。

## 连接检查

- **世界名与筛选**：新领地的增量消息会带上已知的世界名称。可用 `/ydnet info <领地>` 和 `/ydnet search world:<世界名>` 核对。后端上线或增量缺少映射时，代理合并补查目录的请求，每十秒最多发起一次此类补查；正常情况下仍每五分钟刷新。若长期显示 `?`，请检查归属服的世界是否加载、登记成功，并核对节点连接。
- `PROXY`：代理默认只监听本机的 25580 端口。跨主机时让子服连接可达的内网地址；启用代理 TLS 后，把代理日志里的指纹填入子服的 `network.proxy.fingerprint`。
- `REDIS`：核对连接、认证、TLS 和频道。不同群组使用不同频道。
- `DATABASE`：仅后端之间轮询，不是 Velocity 的传输模式。代理不直接连接数据库。
- 所有节点配置相同的私密 `secret`（至少 16 个字符），每台后端的标识必须唯一。调整网络配置后重启。节点失联先检查时钟、心跳与端口，再按[跨服与运维](STORAGE.md#跨服与运维)对账。

配置对照：[子服](../yiyundomain-paper/src/main/resources/storage.yml) · [代理](../yiyundomain-velocity/src/main/resources/velocity/config.yml) · [网页地图世界映射](MAPS.md#跨服世界映射)
