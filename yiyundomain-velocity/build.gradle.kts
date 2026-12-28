plugins {
    id("yiyundomain.java-conventions")
}

description = "YiyunDomain Velocity 端：消息中转、全网目录与管理命令"

dependencies {
    implementation(project(":yiyundomain-core"))
    implementation(project(":yiyundomain-network"))
    compileOnly(libs.velocity.api)
    // Velocity 的注解处理器根据 @Plugin 生成 velocity-plugin.json。
    annotationProcessor(libs.velocity.api)

    testImplementation(libs.velocity.api)
}

// 把版本号写进源码常量，供 @Plugin(version = ...) 使用。
val generateTemplates = tasks.register<Sync>("generateTemplates") {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    from("src/main/templates")
    into(layout.buildDirectory.dir("generated/sources/templates/java/main"))
    expand(props)
}

sourceSets.main {
    java.srcDir(generateTemplates.map { it.destinationDir })
}
