# yiyundomain-velocity · 代理服务

[模块导览](../CONTRIBUTING.md#代码导览) · [群组服部署](../docs/NETWORK.md) · [连接检查](../docs/NETWORK.md#连接检查)

Velocity 端：代理中转、网络目录、`/ydnet` 搜索与管理命令。

## 依赖与验证

- 依赖 `yiyundomain-core`、`yiyundomain-network`；`velocity-api` 只在编译期提供，注解处理器生成 `velocity-plugin.json`。
- 不引用 `paper`、`nms` 包和任何 Paper 类（`velocityNeverTouchesPaperCode`）。
- 资源放在 `velocity/` 目录下，避免和通用 jar 里子服的同名文件冲突。
- 目录逻辑在 `ProxyNode` 里，这里只有配置、文本和命令。用 `./gradlew :yiyundomain-velocity:test :yiyundomain-network:test` 验证两个模块，Redis 测试需要 Docker。
