# yiyundomain-paper · 后端服务

[模块导览](../CONTRIBUTING.md#代码导览) · [配置指南](../docs/CONFIGURATION.md) · [权限与环境保护](../docs/FEATURES.md#权限与环境保护)

Paper/Folia 适配层：入口、组装根、保护模块（`protection`）、命令（`command`）、魔杖与编辑会话（`editor`）、配置（`config`）、翻译（`text`）、玩家会话（`session`）、群组服（`network`）、管理命令（`admin`）、附属 API 的实现（`extension`）。

## 依赖与验证

- 依赖 `yiyundomain-core`、`yiyundomain-storage`、`yiyundomain-network`、`yiyundomain-map`、`yiyundomain-nms`（接口）；`paper-api` 只在编译期提供。
- 不引用 `velocity` 包和 Velocity API（`paperNeverTouchesVelocityCode`）。
- 不使用 `Bukkit.getScheduler()`，不在区域线程上 `join()` / `get()`。
