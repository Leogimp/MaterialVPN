plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.materialvpn"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.materialvpn"
        minSdk = 26
        targetSdk = 36
        versionCode = 14
        versionName = "0.2.11"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Telemetry collector bearer token: injected from the environment or
        // a git-ignored gradle property so the secret never enters source
        // control. Rotate by rebuilding with a new token value.
        //
        // SECURITY: this makes the token a plaintext dex constant — anyone
        // who decompiles the APK can extract it and POST to the collector
        // with any fingerprint. Acceptable only because the collector must
        // additionally rate-limit per fingerprint server-side; prefer a
        // per-install server-minted token before treating it as the sole
        // upload gate. The value is escaped so it cannot corrupt the
        // generated Kotlin literal at build time.
        val telemetryToken =
            providers
                .environmentVariable("MATERIALVPN_TELEMETRY_TOKEN")
                .orElse(providers.gradleProperty("materialvpnTelemetryToken"))
                .orElse("")
                .get()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
        buildConfigField("String", "TELEMETRY_BEARER_TOKEN", "\"$telemetryToken\"")
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Native libraries compress extremely well (libbox.so is ~58 MB stored but
    // ~18 MB deflated), so compress them in the APK instead of storing them
    // raw. Android extracts them at install time; this trades a larger
    // installed footprint for a much smaller download.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    // Release distribution builds per-ABI APKs (arm64-v8a, armeabi-v7a) via
    // `-PabiSplits` with no universal APK; day-to-day CI builds stay unsplit
    // so the debug artifact name remains stable.
    splits {
        abi {
            isEnable = providers.gradleProperty("abiSplits").isPresent
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:data"))
    implementation(project(":core:tunnel"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.window.size)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)

    debugImplementation(libs.compose.ui.tooling.debug)
    debugImplementation(libs.compose.ui.test.manifest.debug)

    testImplementation(libs.androidx.test.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

dependencyLocking {
    lockAllConfigurations()
}
