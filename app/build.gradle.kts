plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// CI passes the version (for example 1.0.42) so every published build is newer than the last.
// The code is derived from the name exactly like AppVersion.codeOf in :core.
val appVersionName: String = providers.environmentVariable("APP_VERSION_NAME").orElse("1.0.0").get()
val appVersionCode: Int = run {
    val (major, minor, patch) = appVersionName.split('.').map { it.toInt() }
    major * 1_000_000 + minor * 10_000 + patch
}

// Release signing comes from CI secrets. Without them, release builds are signed with the
// debug key so they can still be installed for testing, but are never published.
val releaseKeystore = providers.environmentVariable("RELEASE_KEYSTORE_PATH").orNull
val releaseKeystorePassword = providers.environmentVariable("RELEASE_KEYSTORE_PASSWORD").orNull

android {
    namespace = "io.github.aislopworks.tvremote"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.aislopworks.tvremote"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        buildConfigField("String", "UPDATE_OWNER", "\"aislopworks\"")
        buildConfigField("String", "UPDATE_REPO", "\"TvRemote\"")
    }

    signingConfigs {
        getByName("debug") {
            // A fixed debug key, committed on purpose, so debug builds from CI and from any
            // computer install over each other. It is not used for published releases.
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeystore != null && releaseKeystorePassword != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = releaseKeystorePassword
                keyAlias = "tvremote"
                keyPassword = releaseKeystorePassword
                // v1 (JAR) signing is not needed by Android 7+, but some phone makers'
                // installers and file managers (Xiaomi MIUI/HyperOS, some Samsung My Files
                // versions) still check it and reject the APK with "App not installed" or
                // "package appears to be invalid" when it is missing. Same key, so updates
                // still install over older versions.
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            buildConfigField("Boolean", "UPDATES_ENABLED", "false")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            buildConfigField("Boolean", "UPDATES_ENABLED", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/previous-compilation-data.bin")
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
    }

    dependenciesInfo {
        // Keep the APK free of the encrypted dependency block Google Play adds. This app is
        // never uploaded to a store.
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
}
