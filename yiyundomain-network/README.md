# yiyundomain-network · 跨服通信

[模块导览](../CONTRIBUTING.md#代码导览) · [群组服部署](../docs/NETWORK.md) · [跨服 API](../docs/api/integration.md#跨服与诊断)

跨服协议 1 支持 Redis、代理中转和数据库轮询。代理与所有后端使用同一份构建，消息与握手签名均使用 `yiyundomain:beta9/network` 标识。

## 依赖与验证

- 依赖 `yiyundomain-core`；不引用任何平台类（两端共用）。
- `NetworkNode` 是后端服的一端：发布和应用修改、转发请求、心跳、对账。`ProxyNode` 是代理的一端：只读目录和管理命令转发，不连接数据库。
- `Message` 列出全部消息；`EnvelopeCodec` 用共享密钥签名并核对协议版本，`ReplayGuard` 拒绝重放。
- `RedisTransport` 实现所需的 Redis 命令；`RelayTransport` 连接代理上的 `RelayServer`。业务消息通过事务发件箱和增量游标补齐，缺口或超限时全量对账。详见[存储与运维](../docs/STORAGE.md)。
- 测试在内存里连接多个节点，随机断开之后核对内容一致；Redis 集成用例需要 Docker。
