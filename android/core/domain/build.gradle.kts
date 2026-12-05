plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

group = "com.materialvpn"
version = "1.0-SNAPSHOT"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }

    sourceSets {
        val main by getting {
            kotlin.srcDirs(
                "model",
                "parser",
                "config",
                "subscription",
                "telemetry",
                "tunnel",
                "repository",
                "usecase",
                "util",
            )
        }
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

dependencyLocking {
    lockAllConfigurations()
}
