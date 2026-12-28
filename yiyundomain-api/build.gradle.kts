plugins {
    id("yiyundomain.java-conventions")
    `maven-publish`
}

java {
    withSourcesJar()
    withJavadocJar()
}

publishing {
    publications {
        create<MavenPublication>("api") {
            from(components["java"])
        }
    }
    repositories {
        maven {
            name = "localBuild"
            url = layout.buildDirectory.dir("repository").get().asFile.toURI()
        }
    }
}

description = "YiyunDomain 公共 API（MIT 协议；不能依赖本体的任何其他模块）"

dependencies {
    compileOnlyApi(libs.jspecify)
    // 只有 api.paper 包使用；Velocity 端不加载它。
    compileOnly(libs.paper.api)
}

val compileDocExamples = tasks.register<JavaCompile>("compileDocExamples") {
    group = "verification"
    description = "仅使用公共 API 和编译期依赖检查文档中的完整示例"
    source(rootProject.fileTree("docs/examples") { include("*.java") })
    classpath = sourceSets.main.get().let { it.output + it.compileClasspath }
    destinationDirectory = layout.buildDirectory.dir("classes/docExamples")
}

tasks.check { dependsOn(compileDocExamples) }
