# 接入第一个插件

[API 目录](../API.md) · [生命周期与线程](extensions.md) · [完整示例](../examples/ClaimNotice.java)

目标：在 Paper 或 Folia 上记录玩家本人成功创建的领地。无需管理员能力、数据库权限或地图插件。准备一个 JDK 25 的插件工程，保留已有的 Paper API 编译依赖。

## 取得 API

[GitHub Releases](https://github.com/Chun2919089965/YiyunDomain/releases) 仅提供服主安装的通用插件 JAR。附属开发请检出与目标服务器一致的版本标签（如 `v1.0.0-beta.3`），或解压该版本的 `Source code (zip)`，在源码根目录执行（Windows 使用 `.\gradlew.bat`）：

```sh
./gradlew :yiyundomain-api:build :yiyundomain-api:publishApiPublicationToLocalBuildRepository
```

`yiyundomain-api/build/libs/` 包含 API、源码和 Javadoc 三个 JAR。发布任务只写本地 Maven 目录 `yiyundomain-api/build/repository/`，不会上传到远程。以下选择一种方式即可，假设两个工程位于同一父目录。

### Gradle Kotlin DSL

```kotlin
repositories {
    maven { url = uri("../YiyunDomain/yiyundomain-api/build/repository") }
    mavenCentral()
}
dependencies {
    compileOnly("cn.chlchun.yiyundomain:yiyundomain-api:1.0.0-beta.3")
}
```

### Gradle Groovy DSL

```groovy
repositories {
    maven { url = uri('../YiyunDomain/yiyundomain-api/build/repository') }
    mavenCentral()
}
dependencies {
    compileOnly 'cn.chlchun.yiyundomain:yiyundomain-api:1.0.0-beta.3'
}
```

也可以只复制 API 主 JAR 到接入方的 `libs/`，将上面的依赖替换为 `compileOnly(files("libs/yiyundomain-api-1.0.0-beta.3.jar"))`。不要复制 `-sources` 或 `-javadoc` 文件作为编译依赖。

### Maven

把下列内容合并到接入工程的 `pom.xml`。`url` 必须指向实际的本地仓库；目录布局不同时请调整为对应的 `file:` URL。

```xml
<repositories>
  <repository>
    <id>yiyundomain-local</id>
    <url>file://${project.basedir}/../YiyunDomain/yiyundomain-api/build/repository</url>
  </repository>
</repositories>
<dependencies>
  <dependency>
    <groupId>cn.chlchun.yiyundomain</groupId>
    <artifactId>yiyundomain-api</artifactId>
    <version>1.0.0-beta.3</version>
    <scope>provided</scope>
  </dependency>
</dependencies>
```

> [!IMPORTANT]
> 运行时由本体提供 API。不要把 API 打进自己的 JAR，也不要单独安装 API 模块。同名接口由两个类加载器加载时可能无法取得同一服务。

## 声明加载顺序

若使用 `plugin.yml`，将以下完整文件放到 `src/main/resources/`：

```yaml
name: ClaimNotice
version: '1.0.0'
main: example.ClaimNotice
api-version: '26.1.2'
folia-supported: true
depend: [YiyunDomain]
```

若使用 `paper-plugin.yml`，保留前五项，将 `depend` 替换为以下段落，不要同时注册两个入口：

```yaml
dependencies:
  server:
    YiyunDomain:
      load: BEFORE
      required: true
      join-classpath: true
```

只做可选兼容时，传统描述文件改用 `softdepend`，Paper 描述文件改为 `required: false`。把引用 API 类型的类隔离开，先判断 `getServer().getPluginManager().isPluginEnabled("YiyunDomain")`，再加载接入类。`YiyunDomain.find()` 只处理**类已可见、服务未注册**的情形，不能替代可选依赖检查。

## 监听一次成功创建

将 [ClaimNotice.java](../examples/ClaimNotice.java) 放进 `src/main/java/example/`。它在 `onEnable()` 中绑定插件并注册以下监听，停用时关闭上下文：

```java
scope = YiyunDomain.paper().attach(this);
scope.onPersonalCreation(creation ->
        getLogger().info("玩家创建了领地：" + creation.domain().name()));
```

1. 构建接入方，把它和 YiyunDomain 通用 JAR 放到测试服 `plugins/`，完整重启。
2. 以普通玩家身份[创建一块领地](../GETTING-STARTED.md#用金锄圈地)，控制台应记录名称。只选点、取消或创建失败不应打印。
3. 再建一块会再次通知。要实现「首次圈地奖励」，请按[事件去重规则](events.md#首次成功圈地)自行保存进度。

## 下一步

- 只读查询使用 `YiyunDomain.api()`。`api.domain`、`api.flag`、`api.result` 分别定义领域数据、权限和结果；`api.paper` 下的 Bukkit 入口与事件只供 Paper / Folia 使用，Velocity 不提供子服的 Bukkit 服务。
- 自定义 Flag 需要在 `onLoad()` 更早注册，见[权限与规则](queries.md#自定义-flag)。异步修改先阅读[失败与并发处理](editing.md)。
- 在本仓库执行 `./gradlew :yiyundomain-api:compileDocExamples` 可验证示例对公开接口的编译兼容性；此任务不启动服务器，也不发布插件。
