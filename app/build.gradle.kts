import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release signing: env vars (CI) win, else a properties file outside the repo; neither means an unsigned release.
val releaseSigning: Properties? =
    providers.environmentVariable("LEMBAR_KEYSTORE_FILE").orNull?.takeIf { it.isNotBlank() }?.let { storeFile ->
        fun env(name: String) = providers.environmentVariable(name).orNull ?: error("$name is not set")
        Properties().apply {
            setProperty("storeFile", storeFile)
            setProperty("storePassword", env("LEMBAR_KEYSTORE_PASSWORD"))
            setProperty("keyAlias", env("LEMBAR_KEY_ALIAS"))
            setProperty("keyPassword", env("LEMBAR_KEY_PASSWORD"))
        }
    } ?: providers.gradleProperty("lembar.signing.properties").orNull?.takeIf { it.isNotBlank() }?.let { path ->
        val source = file(path)
        check(source.isFile) { "lembar.signing.properties points to a missing file: $source" }
        Properties().apply { source.inputStream().use(::load) }
    }

if (releaseSigning == null) {
    logger.warn("Lembar: no release signing configured (LEMBAR_KEYSTORE_* or lembar.signing.properties); release APK will be unsigned.")
}

android {
    namespace = "io.github.almang45.lembar"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        // Final: changing it later forces users to uninstall and lose their data.
        applicationId = "io.github.almang45.lembar"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.0.1"
    }

    signingConfigs {
        releaseSigning?.let { props ->
            fun prop(key: String) = props.getProperty(key) ?: error("Release signing is missing '$key'")
            create("release") {
                storeFile = file(prop("storeFile"))
                storePassword = prop("storePassword")
                keyAlias = prop("keyAlias")
                keyPassword = prop("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Lets debug and release builds sit side by side on one device.
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    ksp(libs.kotlin.metadata.jvm)

    testImplementation(libs.junit)
}
