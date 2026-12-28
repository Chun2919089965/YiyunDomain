plugins {
    id("yiyundomain.java-conventions")
    id("io.papermc.paperweight.userdev")
}

description = "YiyunDomain NMS 实现：对着 26.1.2 的 Paper 开发包编译，适用于 26.1.2 及兼容的后续版本"

dependencies {
    paperweight.paperDevBundle(libs.versions.paper.dev.bundle.get())
    implementation(project(":yiyundomain-nms"))
}

// 26.x 起服务端本身就是 Mojang 映射，不需要重混淆。
tasks.matching { it.name == "reobfJar" }.configureEach {
    enabled = false
}
