import org.springframework.boot.gradle.tasks.bundling.BootJar
import org.gradle.api.tasks.testing.Test

plugins {
    id("org.springframework.boot")
}

apply(plugin = "java")

group = "com.triagedeck"
version = "0.1.0"

repositories {
    mavenCentral()
}

dependencies {
    implementation(libs.spring.boot.web)
    implementation(libs.spring.boot.actuator)
    implementation(libs.spring.boot.validation)
    implementation(libs.spring.boot.data.jpa)
    implementation(libs.postgresql)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgresql)
    implementation(libs.spring.kafka)
    implementation(project(":platform"))
    implementation(project(":security"))
    implementation(project(":alert"))
    implementation(project(":audit"))
    implementation(project(":ai"))
    implementation(project(":notify"))
    implementation(project(":site"))
    implementation(project(":learn"))
    implementation(project(":retail"))
    implementation(project(":invest"))
    testImplementation(libs.spring.boot.test)
    testImplementation(libs.archunit)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.named<BootJar>("bootJar") {
    launchScript()
}
