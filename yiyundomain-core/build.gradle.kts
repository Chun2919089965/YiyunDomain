plugins {
    id("yiyundomain.java-conventions")
    `java-test-fixtures`
}

description = "YiyunDomain 领域核心：模型、不变量、空间索引、权限引擎（纯 Java，不依赖任何平台）"

dependencies {
    api(project(":yiyundomain-api"))
    compileOnly(libs.snakeyaml)

    testFixturesCompileOnly(libs.jspecify)
    testImplementation(libs.jqwik)
    testImplementation(libs.snakeyaml)
}
