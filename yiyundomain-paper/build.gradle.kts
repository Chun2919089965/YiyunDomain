plugins {
    id("yiyundomain.java-conventions")
}

description = "YiyunDomain Paper/Folia 适配层：保护模块、命令、魔杖、可视化"

repositories {
    exclusiveContent {
        forRepository { maven("https://repo.bluecolored.de/releases/") }
        filter { includeGroup("de.bluecolored") }
    }
}

dependencies {
    implementation(project(":yiyundomain-map"))
    testImplementation("xyz.jpenilla:squaremap-api:1.4.4") { isTransitive = false }
    testImplementation("de.bluecolored:bluemap-api:2.8.4")
    implementation(project(":yiyundomain-core"))
    implementation(project(":yiyundomain-nms"))
    implementation(project(":yiyundomain-storage"))
    implementation(project(":yiyundomain-network"))
    compileOnly(libs.paper.api)
    compileOnly(libs.bstats.bukkit)
    // Paper 26.3 及更早的服务端自带 Configurate，更新的由加载器下载。
    compileOnly(libs.configurate.yaml)
    compileOnly(libs.vault) { isTransitive = false }
    compileOnly(libs.craftengine.bukkit) { isTransitive = false }
    compileOnly(libs.craftengine.core) { isTransitive = false }
    compileOnly(libs.placeholderapi) { isTransitive = false }
    compileOnly(libs.miniplaceholders) { isTransitive = false }

    testImplementation(testFixtures(project(":yiyundomain-core")))
    testImplementation(libs.paper.api)
    testImplementation(libs.configurate.yaml)
    testRuntimeOnly(libs.hikari)
    testRuntimeOnly(libs.flyway.core)
    testRuntimeOnly(libs.sqlite)
    testImplementation(libs.craftengine.core) { isTransitive = false }
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("paper-plugin.yml") {
        expand(props)
    }
}
