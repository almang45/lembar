// Plugins are declared here (apply false) and applied in :app. Declaring the Kotlin plugins
// pins the Kotlin Gradle Plugin that AGP's built-in Kotlin compiles with.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.ktlint) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.sonarqube)
}

// SonarQube Cloud; the token comes from SONAR_TOKEN in CI only.
sonar {
    properties {
        property("sonar.projectKey", "almang45_lembar")
        property("sonar.organization", "almang45")
        property("sonar.host.url", "https://sonarcloud.io")
    }
}
