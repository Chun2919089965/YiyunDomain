plugins {
    id("yiyundomain.java-conventions")
}

description = "只使用公开领地 API 的网页地图适配器"

repositories {
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven/") }
        filter { includeModule("maven.modrinth", "pl3xmap") }
    }
    exclusiveContent {
        forRepository { maven("https://repo.mikeprimm.com/") }
        filter { includeGroup("us.dynmap") }
    }
    exclusiveContent {
        forRepository { maven("https://repo.bluecolored.de/releases/") }
        filter { includeGroup("de.bluecolored") }
    }
}

dependencies {
    api(project(":yiyundomain-api"))
    compileOnly("maven.modrinth:pl3xmap:26.1.2-550") { isTransitive = false }
    compileOnly("us.dynmap:DynmapCoreAPI:3.7-beta-6") { isTransitive = false }
    compileOnly("xyz.jpenilla:squaremap-api:1.4.4") { isTransitive = false }
    compileOnly("de.bluecolored:bluemap-api:2.8.4")
}
