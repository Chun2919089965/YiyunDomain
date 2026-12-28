plugins {
    id("yiyundomain.java-conventions")
}

description = "YiyunDomain NMS 层：接口与版本选择；各 26.x 小版本的实现是本项目的子项目"

dependencies {
    compileOnly(libs.paper.api)
    testImplementation(libs.paper.api)
}
