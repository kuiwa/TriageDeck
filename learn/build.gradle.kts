import org.gradle.api.tasks.testing.Test

plugins {
    id("java-library")
}

group = "com.triagedeck"
version = "0.1.0"

dependencies {
    implementation(libs.spring.boot.web)
    implementation(libs.spring.boot.validation)
    implementation(libs.spring.boot.data.jpa)
    implementation(libs.spring.boot.security)
    // 教材检索用 NamedParameterJdbcTemplate（spring-jdbc 随 data-jpa 传递引入）
    implementation(project(":platform"))
    implementation(project(":security"))
    // 教材导入：docx / pdf 解析（ADR-0039）
    implementation(libs.poi.ooxml)
    implementation(libs.pdfbox)
    // 教材导入 v2：MinerU Markdown 参考文件解析（ADR-0045）
    implementation(libs.commonmark)
    testImplementation(libs.spring.boot.test)
    testImplementation(libs.archunit)
    // 学习中心 SQL 回归（ADR-0038）：真库跑 Flyway + 具名参数查询
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.flyway.core)
    testImplementation(libs.flyway.postgresql)
    testRuntimeOnly(libs.postgresql)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    include("**/*Test.class", "**/*IT.class")
}

sourceSets {
    test {
        resources.srcDir("../app/src/main/resources/db/migration")
    }
}
