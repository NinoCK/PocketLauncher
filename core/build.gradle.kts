import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    // I1: the weather's Open-Meteo responses and its cache are read and written with kotlinx.serialization.
    alias(libs.plugins.kotlin.serialization)
    // Branch coverage of the JVM tests: ./gradlew :core:jacocoTestReport (build/reports/jacoco/test/html).
    jacoco
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    // L17: tonal palettes from a seed colour (Google's Material Color Utilities, Apache-2.0, in a Kotlin port).
    implementation(libs.material.color.utilities)
    testImplementation(libs.junit)
}

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}
