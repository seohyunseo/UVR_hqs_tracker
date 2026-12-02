plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.uvr.watchsensor"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.uvr.watchsensor"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    // ── Google Health Services ──────────────────────────────────────────────
    implementation("androidx.health:health-services-client:1.0.0-rc02")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.7.3")

    // ── WearOS / Compose ────────────────────────────────────────────────────
    implementation(libs.play.services.wearable)
    implementation(platform(libs.compose.bom))
    implementation(libs.ui)
    implementation(libs.ui.graphics)
    implementation(libs.ui.tooling.preview)
    implementation(libs.compose.material)
    implementation(libs.compose.foundation)
    implementation(libs.wear.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.core.splashscreen)
    implementation(libs.compose.navigation)

    // ── Lifecycle / ViewModel ───────────────────────────────────────────────
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.lifecycle.runtime.ktx)

    // ── Coroutines ──────────────────────────────────────────────────────────
    implementation(libs.coroutines.android)

    // ── WebSocket client ────────────────────────────────────────────────────
    implementation(libs.java.websocket)

    // ── JSON serialization ──────────────────────────────────────────────────
    implementation(libs.kotlinx.serialization.json)

    // ── Activity Recognition (ActivityRecognitionClient) ────────────────────
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // ── Test ────────────────────────────────────────────────────────────────
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.ui.test.junit4)
    debugImplementation(libs.ui.tooling)
    debugImplementation(libs.ui.test.manifest)
}