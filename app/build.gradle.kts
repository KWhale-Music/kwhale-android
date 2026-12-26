import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val appsDebugKeystore = providers.gradleProperty("APPS_DEBUG_KEYSTORE").orNull
val appsKeystore = providers.gradleProperty("APPS_KEYSTORE").orNull
val appsStorePassword = providers.gradleProperty("APPS_STORE_PASSWORD").orNull
val appsKeyAlias = providers.gradleProperty("APPS_KEY_ALIAS").orNull
val appsKeyPassword = providers.gradleProperty("APPS_KEY_PASSWORD").orNull

// Dev server URL override (gitignored `local.properties`):
//   API_BASE_URL=http://<your-lan-host>:19001/v1
// Defaults to the Android emulator loopback of the self-hosted KWhale API.
val localProperties = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val devApiBaseUrl = localProperties.getProperty("API_BASE_URL", "http://10.0.2.2:19001/v1")

android {
    namespace = "org.dueattendant149.kwhale"
    compileSdk = 35

    defaultConfig {
        applicationId = "org.dueattendant149.kwhale"
        minSdk = 31
        targetSdk = 35
        versionCode = 41
        versionName = "0.1.31"
        buildConfigField("String", "API_BASE_URL", "\"https://music.dueattendant149.org/v1\"")
    }

    signingConfigs {
        if (appsDebugKeystore != null) {
            create("sharedDebug") {
                storeFile = File(appsDebugKeystore)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (appsKeystore != null && appsStorePassword != null && appsKeyAlias != null && appsKeyPassword != null) {
            create("release") {
                storeFile = File(appsKeystore)
                storePassword = appsStorePassword
                keyAlias = appsKeyAlias
                keyPassword = appsKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.findByName("sharedDebug") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = false
            // Dev server: override via API_BASE_URL in (gitignored) local.properties;
            // default is the emulator loopback of the self-hosted KWhale API.
            // Cleartext is allowed for debug builds (see src/debug network config).
            buildConfigField("String", "API_BASE_URL", "\"$devApiBaseUrl\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Optional: without APPS_* in ~/.gradle/gradle.properties (or CI secrets)
            // the release APK is built unsigned; debug/lint/unit tests still work.
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        viewBinding = false
    }

    testOptions {
        unitTests.isIncludeAndroidResources = false
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("compose_compiler_config.conf"))
    if (project.findProperty("composeCompilerReports") == "true") {
        reportsDestination.set(layout.buildDirectory.dir("compose_compiler"))
        metricsDestination.set(layout.buildDirectory.dir("compose_compiler"))
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:design"))
    implementation(project(":core:player"))
    implementation(project(":core:network"))

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.google.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.coil)
    implementation(libs.coil.compose)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
