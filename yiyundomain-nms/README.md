# yiyundomain-nms · 版本适配

[模块导览](../CONTRIBUTING.md#代码导览) · [安装与验证](../docs/GETTING-STARTED.md#验证与管理) · [边界显示](../docs/BORDERS.md)

NMS 层：`NmsAccess` 接口和按服务器版本选择实现的 `NmsSelector`。各 26.x 小版本的实现是本项目的子项目，例如 `v26_1`。

## 依赖与验证

- 子项目各挂一个 Paper 开发包编译（paperweight-userdev 一个项目只能挂一个开发包）。
- 新的小版本与已有实现兼容时直接复用，不兼容才新增子项目并登记到 `NmsSelector.IMPLEMENTATIONS`。
- 业务代码只依赖接口，不直接引用版本实现（`nmsImplementationsOnlyThroughTheInterface`）。
- 自检失败时降级到 Paper API，插件其他部分照常运行。
