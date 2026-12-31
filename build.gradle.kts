import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import java.nio.file.Files
import java.security.MessageDigest
import java.util.HexFormat
import java.util.jar.JarFile
import java.util.zip.ZipFile

// 根项目：
// 1. 把各模块合并成一个通用 jar（Paper、Folia、Velocity 用同一个文件）；
// 2. 放跨模块的架构测试（ArchUnit），它需要同时看到所有模块的类。

plugins {
    id("yiyundomain.java-conventions")
    alias(libs.plugins.paperweight.userdev) apply false
    alias(libs.plugins.shadow) apply false
}

description = "YiyunDomain：为 Minecraft 26.1.2+ 设计的领地插件（Paper / Folia / Velocity 通用 jar）"

val shippedModules = listOf(
    ":yiyundomain-api",
    ":yiyundomain-core",
    ":yiyundomain-storage",
    ":yiyundomain-network",
    ":yiyundomain-paper",
    ":yiyundomain-map",
    ":yiyundomain-nms",
    ":yiyundomain-nms:v26_1",
    ":yiyundomain-velocity",
)

val universal = configurations.create("universal") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    // paperweight 会给 NMS 实现额外加一个 reobf 变体；26.x 不需要重混淆，明确取 runtimeElements（Mojang 映射）。
    fun shipped(path: String) = project(path, "runtimeElements")
    shippedModules.forEach { universal(shipped(it)) }
    universal(libs.bstats.bukkit)
    universal(libs.bstats.base)
    shippedModules.forEach { testImplementation(shipped(it)) { isTransitive = false } }
    testImplementation(libs.archunit.junit5)
}

tasks.jar {
    enabled = false
}

val universalJar = tasks.register<ShadowJar>("universalJar") {
    group = "build"
    description = "构建 Paper、Folia、Velocity 通用的单个插件 jar"
    archiveBaseName = "YiyunDomain"
    archiveClassifier = ""
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    configurations.set(setOf(universal))
    relocate("org.bstats", "cn.chlchun.yiyundomain.libs.bstats")
    from(rootDir) {
        include("LICENSE")
        into("META-INF")
    }
    from("yiyundomain-api/LICENSE") {
        into("META-INF")
        rename { "LICENSE-API-MIT" }
    }
    manifest {
        attributes(
            // 26.x 使用 Mojang 映射，告诉 Paper 不需要对插件做重映射。
            "paperweight-mappings-namespace" to "mojang",
            "Implementation-Title" to "YiyunDomain",
            "Implementation-Version" to project.version,
            "Build-Revision" to providers.environmentVariable("GITHUB_SHA").getOrElse("local"),
            "Build-Run" to providers.environmentVariable("GITHUB_RUN_ID").getOrElse("local"),
            "Implementation-Vendor" to "CHL_chun",
        )
    }
}

tasks.assemble {
    dependsOn(universalJar)
}

val publicSources = tasks.register<Zip>("publicSources") {
    group = "distribution"
    description = "打包可独立构建的公开源码、测试与使用文档"
    archiveBaseName = rootProject.name
    archiveClassifier = "sources"
    destinationDirectory = layout.buildDirectory.dir("distributions")
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    includeEmptyDirs = false
    listOf(".gitattributes", ".gitignore").forEach { filename ->
        val text = providers.fileContents(layout.projectDirectory.file(filename)).asText.get()
        from(resources.text.fromString(text).asFile("UTF-8")) { rename { filename } }
    }
    from(rootDir) {
        include(".github/workflows/build.yml", ".github/workflows/release.yml")
        include(".github/ISSUE_TEMPLATE/bug_report.md", ".github/ISSUE_TEMPLATE/feature_request.md", ".github/pull_request_template.md")
        include("LICENSE", "README.md", "README.en.md", "CHANGELOG.md", "CONTRIBUTING.md", "SECURITY.md")
        include("gradlew", "gradlew.bat", "gradle.properties", "gradle/libs.versions.toml")
        include("gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties")
        include("settings.gradle.kts", "build.gradle.kts", "src/test/java/**/*.java", "src/test/resources/archunit.properties")
        include("buildSrc/*.gradle.kts", "buildSrc/src/main/kotlin/**/*.gradle.kts")
        include("yiyundomain-paper/src/main/resources/META-INF/LICENSE-bStats-MIT")
        for (module in shippedModules) {
            val folder = module.removePrefix(":").replace(':', '/')
            include("$folder/build.gradle.kts", "$folder/LICENSE", "$folder/README.md")
            for (sourceSet in listOf("main", "test", "testFixtures")) {
                include("$folder/src/$sourceSet/java/**/*.java")
            }
            include("$folder/src/main/templates/**/*.java", "$folder/src/main/resources/**/*.yml")
            include("$folder/src/main/resources/**/index.txt", "$folder/src/test/resources/META-INF/services/*")
        }
        include("yiyundomain-paper/src/main/resources/rules/flags/categories.txt", "yiyundomain-paper/src/main/resources/ui/sprites.txt")
        include("yiyundomain-storage/src/main/resources/db/migration/*/V*__*.sql")
        include("docs/API.md", "docs/MAPS.md", "docs/REGIONS.md", "docs/STORAGE.md", "docs/TRADING.md", "docs/VERSIONING.md")
        include("docs/README.md", "docs/FEATURES.md", "docs/GETTING-STARTED.md", "docs/COMMANDS.md", "docs/CONFIGURATION.md", "docs/UI.md")
        include("docs/BORDERS.md", "docs/NETWORK.md", "docs/FAQ.md", "docs/PERFORMANCE.md", "docs/UPGRADE.md", "docs/PLACEHOLDERS.md")
        include("docs/api/addons.md", "docs/api/editing.md", "docs/api/events.md", "docs/api/extensions.md", "docs/api/getting-started.md")
        include("docs/api/integration.md", "docs/api/maps.md", "docs/api/queries.md", "docs/api/trading.md")
        include("docs/examples/*.java", "docs/examples/transfer.example.properties", "docs/examples/storage-queries.sql")
        include("docs/assets/banner.svg", "docs/assets/claims.svg", "docs/assets/logo.svg", "docs/assets/map-views.svg")
        exclude("**/build/**", "**/node_modules/**", "**/.gradle/**", "**/run/**", "**/.internal/**", "**/.env*")
        exclude("**/src/test/java/**/spike/**")
        exclude("**/.codex/**", "**/.agents/**", "**/.claude/**", "**/.tools/**", "**/backups/**", "**/logs/**")
        filesMatching("gradlew") { permissions { unix("rwxr-xr-x") } }
    }
}

tasks.register("verifyPublicSources") {
    group = "verification"
    description = "逐文件比对 Git 工作区候选文件与公开源码 ZIP，不检查提交历史"
    val archive = publicSources.flatMap { it.archiveFile }
    inputs.file(archive)
    val candidates = providers.exec {
        workingDir(rootDir)
        commandLine("git", "ls-files", "-z", "--cached", "--others", "--exclude-standard")
    }.standardOutput.asBytes
    doLast {
        val paths = candidates.get().toString(Charsets.UTF_8).split('\u0000')
            .filter { it.isNotEmpty() && rootDir.resolve(it).isFile }.toSet()
        ZipFile(archive.get().asFile).use { zip ->
            val entries = zip.entries().asSequence().filterNot { it.isDirectory }.associateBy { it.name }
            val differences = mutableListOf<String>()
            (paths - entries.keys).sorted().forEach { differences.add("仅工作区：$it") }
            (entries.keys - paths).sorted().forEach { differences.add("仅源码包：$it") }
            for (name in paths.intersect(entries.keys)) {
                val file = rootDir.resolve(name)
                if (Files.isSymbolicLink(file.toPath())) {
                    differences.add("不允许符号链接：$name")
                } else if (!zip.getInputStream(entries.getValue(name)).use { it.readBytes() }.contentEquals(file.readBytes())) {
                    differences.add("内容不同：$name")
                }
            }
            check(differences.isEmpty()) { differences.joinToString("\n") }
            logger.lifecycle("公开源码核对通过：${paths.size} 个文件")
        }
    }
}

tasks.test {
    val archive = publicSources.flatMap { it.archiveFile }
    val plugin = universalJar.flatMap { it.archiveFile }
    inputs.file(archive)
    inputs.file(plugin)
    systemProperty("universalJar", plugin.get().asFile.absolutePath)
    systemProperty("publicSources", archive.get().asFile.absolutePath)
    systemProperty("pluginVersion", project.version.toString())
}

val releaseVersion = project.version.toString()
val apiBuild = project(":yiyundomain-api").layout.buildDirectory
val mavenZip = tasks.register<Zip>("mavenZip") {
    dependsOn(":yiyundomain-api:publishApiPublicationToLocalBuildRepository")
    archiveFileName = "maven-repository.zip"
    destinationDirectory = layout.buildDirectory.dir("distributions/$releaseVersion")
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    from(apiBuild.dir("repository")) {
        include("cn/chlchun/yiyundomain/yiyundomain-api/$releaseVersion/**")
    }
}

tasks.register<Sync>("releaseBundle") {
    group = "distribution"
    description = "汇集当前版本插件、API、源码与校验清单，不发布"
    dependsOn(":yiyundomain-api:assemble")
    into(layout.buildDirectory.dir("release/$releaseVersion"))
    from(universalJar, publicSources, mavenZip)
    val apiNames = listOf("", "-javadoc", "-sources").map { "yiyundomain-api-$releaseVersion$it.jar" }
    from(apiBuild.dir("libs")) { include(apiNames) }
    from("CHANGELOG.md", "docs/UPGRADE.md")
    doLast {
        val folder = destinationDir
        val required = apiNames + listOf("maven-repository.zip", "YiyunDomain-$releaseVersion-sources.zip")
        required.forEach { check(folder.resolve(it).isFile) { "缺少发布产物：$it" } }
        JarFile(folder.resolve("YiyunDomain-$releaseVersion.jar")).use { jar ->
            val attributes = jar.manifest.mainAttributes
            check(attributes.getValue("Implementation-Version") == releaseVersion)
            folder.resolve("build.properties").writeText("version=$releaseVersion\ncommit=${attributes.getValue("Build-Revision")}\nrun=${attributes.getValue("Build-Run")}\n")
            val libraries = jar.getJarEntry("cn/chlchun/yiyundomain/libs/libraries.txt")
            jar.getInputStream(libraries).use { folder.resolve("libraries.txt").writeBytes(it.readBytes()) }
        }
        val artifacts = folder.listFiles()!!.filter { it.isFile && it.name != "SHA256SUMS" }.sortedBy { it.name }
        folder.resolve("SHA256SUMS").printWriter().use { output ->
            for (artifact in artifacts) {
                val hash = MessageDigest.getInstance("SHA-256").digest(artifact.readBytes())
                output.print("${HexFormat.of().formatHex(hash)}  ${artifact.name}\n")
            }
        }
    }
}
