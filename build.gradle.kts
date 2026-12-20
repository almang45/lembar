// Plugins are declared here (apply false) and applied in :app. Declaring the Kotlin plugins
// pins the Kotlin Gradle Plugin that AGP's built-in Kotlin compiles with.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}
