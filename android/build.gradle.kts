plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.spotless)
}

subprojects {
    apply(plugin = rootProject.libs.plugins.spotless.get().pluginId)

    configure<com.diffplug.gradle.spotless.SpotlessExtension> {
        kotlin {
            target("src/**/*.kt")
            ktlint(libs.versions.ktlint.get())
            endWithNewline()
            lineEndings = com.diffplug.spotless.LineEnding.UNIX
        }
        kotlinGradle {
            target("*.gradle.kts", "**/*.gradle.kts")
            ktlint(libs.versions.ktlint.get())
            endWithNewline()
            lineEndings = com.diffplug.spotless.LineEnding.UNIX
        }
    }
}
