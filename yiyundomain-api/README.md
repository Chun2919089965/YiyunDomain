# yiyundomain-api · 公共开发接口

[模块导览](../CONTRIBUTING.md#代码导览) · [接入教程](../docs/api/getting-started.md) · [完整示例](../docs/examples) · [MIT](LICENSE)

公共 API 以 **MIT 协议**发布，不需要依赖主插件的内部实现。

完整说明与示例见 [API 开发指南](../docs/API.md)，包括本人圈地与成就去重、提交事件、审计查询、权限批查、编辑事务、自定义 Flag、附属生命周期、经济、编辑会话和跨服通信。

JDK 25。在根目录执行 `./gradlew :yiyundomain-api:build :yiyundomain-api:publishApiPublicationToLocalBuildRepository`，在模块的 `build/libs` 中取得 API、源码和 Javadoc，或使用 `build/repository` 中的 Maven 构件。接入方使用 `compileOnly`，不要打包另一份 API。

## 依赖与验证

- [地图接入](../docs/api/maps.md)：通过 `api.maps()` 查询公开领地、转换几何、订阅增量和注册第三方适配器。`MapFeature.renderVolume(context.mode())` 支持跟随世界模式，无须依赖任何内置地图插件。
- 多区域圈地提交用 `DomainClaimConfirmedEvent.shape()` 读取真实范围，`bounds()` 仅表示包围盒；可用 `DomainShape.uncovered(box)` 求选框未覆盖部分。
- 不依赖本体的任何其他模块，也不复制 GPLv3 部分的代码（ArchUnit 规则 `apiDependsOnNothingElseOfTheProject`）。
- `paper` 包包含 Bukkit 事件和服务入口，仅在 Paper / Folia 端使用。其余接口不依赖平台类；Velocity 代理不提供子服的 Bukkit 服务。
- 用 `YiyunDomain.api()` 获取服务，或在 `onEnable` 中用 `YiyunDomain.paper().attach(this)` 绑定插件，自动清理注册的资源。自定义 Flag 在 `onLoad` 注册。
- `advanced/settings.yml` 中的 `addons.trusted-plugins`、`addons.administrators`、`addons.policy-providers` 分别授权特殊创建选项、管理身份和价格/额度提供者。订阅业务事件和只读审计查询不需要这些权限。
- 内容：`domain`（DomainId、Cuboid、Face、DomainState、FreezeReason、DomainView）、`flag`（FlagKey、FlagSpec、TriState）、`result`（Result、Failure）。
