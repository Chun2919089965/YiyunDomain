rootProject.name = "YiyunDomain"

pluginManagement {
    repositories {
        gradlePluginPortal()
        maven("https://repo.papermc.io/repository/maven-public/")
    }
}

include(
    "yiyundomain-api",
    "yiyundomain-core",
    "yiyundomain-storage",
    "yiyundomain-network",
    "yiyundomain-paper",
    "yiyundomain-map",
    "yiyundomain-nms",
    // NMS 各小版本的实现是 yiyundomain-nms 的子项目：一个 Gradle 项目只能挂一个 Paper 开发包。
    // 新的小版本和已有实现兼容时直接复用，不兼容才新增。
    "yiyundomain-nms:v26_1",
    "yiyundomain-velocity",
)
