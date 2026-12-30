import java.security.MessageDigest

plugins {
    id("yiyundomain.java-conventions")
}

description = "YiyunDomain 持久化：JDBC、数据库迁移、仓储实现，以及运行时依赖加载器"

tasks.processTestResources {
    from(rootProject.file("docs/examples/storage-queries.sql"))
}

tasks.register<JavaExec>("offlineTransfer") {
    group = "application"
    mainClass = "cn.chlchun.yiyundomain.storage.OfflineTransfer"
    classpath = sourceSets.test.get().runtimeClasspath
    workingDir = rootProject.projectDir
}

/// 运行时下载的库按用途分组：`common` 总是需要，其余只在选用对应数据库时下载。
val librarySets = mapOf(
    "common" to listOf(libs.hikari, libs.flyway.core),
    "sqlite" to listOf(libs.sqlite),
    "mysql" to listOf(libs.mysql, libs.flyway.mysql),
    "mariadb" to listOf(libs.mariadb, libs.flyway.mysql),
    "postgresql" to listOf(libs.postgresql, libs.flyway.postgresql),
    // 只在服务端没有自带时下载：Paper 从 26.4 起换成了改过包名的分支。
    "configurate" to listOf(libs.configurate.yaml),
)

val libraryConfigurations = librarySets.map { (set, modules) ->
    set to configurations.create("library_$set") {
        isCanBeConsumed = false
        isCanBeResolved = true
        // 服务端和代理自带日志门面与 Gson，不重复下载。
        exclude(group = "org.slf4j")
        exclude(group = "com.google.code.gson")
        // 只有 MySQL X DevAPI 用到 protobuf，checker-qual 只有注解，都不需要下载。
        exclude(group = "com.google.protobuf")
        exclude(group = "org.checkerframework")
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        }
    }.also { configuration -> modules.forEach { dependencies.add(configuration.name, it) } }
}.toMap()

dependencies {
    implementation(project(":yiyundomain-core"))
    compileOnly(libs.hikari)
    compileOnly(libs.flyway.core)
    compileOnly(libs.gson)

    testImplementation(testFixtures(project(":yiyundomain-core")))
    testImplementation(libs.gson)
    testImplementation(libs.hikari)
    testImplementation(libs.flyway.core)
    testRuntimeOnly(libs.flyway.mysql)
    testRuntimeOnly(libs.flyway.postgresql)
    testRuntimeOnly(libs.sqlite)
    testRuntimeOnly(libs.mysql)
    testRuntimeOnly(libs.mariadb)
    testRuntimeOnly(libs.postgresql)
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.mysql)
    testImplementation(libs.testcontainers.mariadb)
    testImplementation(libs.testcontainers.postgresql)
}

/// 生成依赖清单：每行"分组 group:artifact:version SHA-256"，运行时据此下载并校验。
abstract class LibraryManifest : DefaultTask() {
    @get:Input
    abstract val entries: MapProperty<String, List<String>>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val files: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val byName = files.files.associateBy { it.name }
        val lines = entries.get().toSortedMap().flatMap { (set, modules) ->
            modules.sorted().map { module ->
                val (_, artifact, version) = module.split(":")
                val file = byName.getValue("$artifact-$version.jar")
                val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                "$set $module ${digest.joinToString("") { "%02x".format(it) }}"
            }
        }
        val target = output.get().file("cn/chlchun/yiyundomain/libs/libraries.txt").asFile
        target.parentFile.mkdirs()
        target.writeText(lines.joinToString("\n", postfix = "\n"))
    }
}

val libraryManifest = tasks.register<LibraryManifest>("libraryManifest") {
    libraryConfigurations.forEach { (set, configuration) ->
        entries.put(set, configuration.incoming.artifacts.resolvedArtifacts.map { artifacts ->
            artifacts.map { (it.id.componentIdentifier as ModuleComponentIdentifier).let { id -> "${id.group}:${id.module}:${id.version}" } }
        })
        files.from(configuration)
    }
    output = layout.buildDirectory.dir("generated/resources/libraries")
}

sourceSets.main {
    resources.srcDir(libraryManifest)
}
