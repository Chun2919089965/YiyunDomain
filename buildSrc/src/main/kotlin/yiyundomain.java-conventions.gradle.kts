// 所有 Java 模块共用的构建约定：Java 25 字节码与语言级别、UTF-8、JUnit Platform、JaCoCo。
// 各 Java 模块共用的编译、测试与文档生成配置。

plugins {
    `java-library`
    jacoco
}

val libs = the<VersionCatalogsExtension>().named("libs")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    // 只用来取 Vault 的接口，不打进 jar。
    maven("https://repo.codemc.io/repository/creatorfromhell/") {
        content { includeGroup("net.milkbowl.vault") }
    }
    // 只用来取 CraftEngine 的接口，不打进 jar。
    maven("https://repo.momirealms.net/releases/") {
        content { includeGroup("net.momirealms") }
    }
    // 只用来取 PlaceholderAPI 的接口，不打进 jar。
    maven("https://repo.extendedclip.com/releases/") {
        content { includeGroup("me.clip") }
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    // 字节码与语言级别都是 Java 25；不使用预览特性（不加 --enable-preview）。
    options.release = 25
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-serial,-classfile", "-parameters"))
}

tasks.withType<Javadoc>().configureEach {
    options.encoding = "UTF-8"
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
}

dependencies {
    "compileOnly"(libs.findLibrary("jspecify").get())
    "testCompileOnly"(libs.findLibrary("jspecify").get())
    "testImplementation"(platform(libs.findLibrary("junit-bom").get()))
    "testImplementation"(libs.findLibrary("junit-jupiter").get())
    "testRuntimeOnly"(libs.findLibrary("junit-platform-launcher").get())
}

jacoco {
    toolVersion = libs.findVersion("jacoco").get().requiredVersion
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    maxHeapSize = "1g"
    // 测试类之间互不依赖，分到两个进程并行跑；4 核机器上再多会和其他模块的编译抢 CPU。
    maxParallelForks = 2
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    finalizedBy(tasks.named("jacocoTestReport"))
}

tasks.named<JacocoReport>("jacocoTestReport") {
    reports {
        xml.required = true
        html.required = true
    }
}
