plugins {
    id("yiyundomain.java-conventions")
}

description = "YiyunDomain 跨服协议与传输：Redis / 代理中转 / 数据库轮询"

dependencies {
    implementation(project(":yiyundomain-core"))
    // Paper 和 Velocity 都自带 Gson。
    compileOnly(libs.gson)

    testImplementation(testFixtures(project(":yiyundomain-core")))
    testImplementation(project(":yiyundomain-storage"))
    testImplementation(libs.gson)
    testImplementation(libs.hikari)
    testImplementation(libs.flyway.core)
    testRuntimeOnly(libs.sqlite)
    testImplementation(libs.testcontainers.junit)
}
