plugins {
    alias(libs.plugins.android.library)
}

group = "com.materialvpn"
version = "1.0-SNAPSHOT"

android {
    namespace = "com.materialvpn.core.tunnel"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    // Engine controller unit tests exercise the consent/launch seams without a
    // device; stubbed android.jar calls return defaults instead of throwing.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core:domain"))
    // Local AAR consumed as a file dependency so AGP merges its classes and
    // jni libraries into consuming app builds; the AAR lives next to the
    // reproducible build script under android/native/libbox/.
    implementation(files("${rootProject.projectDir}/native/libbox/libbox.aar"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

dependencyLocking {
    lockAllConfigurations()
}
