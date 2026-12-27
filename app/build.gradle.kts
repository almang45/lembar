import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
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
    logger.warn(
        "Lembar: no release signing configured (LEMBAR_KEYSTORE_* or lembar.signing.properties); release APK will be unsigned.",
    )
}

android {
    namespace = "org.coepoe.app.lembar"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        // Final: changing it later forces users to uninstall and lose their data.
        applicationId = "org.coepoe.app.lembar"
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

    compileOptions {
        // Readium's AARs require it (checkAarMetadata fails otherwise).
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // MigrationTestHelper reads the exported schemas from assets; Robolectric only sees the debug variant's.
    sourceSets
        .getByName("debug")
        .assets.directories
        .add("schemas")

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        // Every warning fails the build (covers Security and Correctness): lint's error DSL takes
        // issue ids only, not categories.
        warningsAsErrors = true
        // These fire whenever a newer release ships, so they would break CI over time; Dependabot covers them.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

// Without this, tests run right after a schema change read the previous export.
tasks.matching { it.name == "mergeDebugAssets" }.configureEach { dependsOn("copyRoomSchemas") }

ktlint {
    version = libs.versions.ktlint.get()
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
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
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.timber)
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.readium.shared)
    implementation(libs.readium.streamer)
    implementation(libs.readium.navigator)
    implementation(libs.jsoup)
    implementation(libs.androidx.fragment.compose)
    implementation(libs.coil.compose)
    implementation(libs.androidx.exifinterface)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.work.testing)
}
