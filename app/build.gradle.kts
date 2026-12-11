plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val ciVersionCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val ciVersionName = (project.findProperty("versionName") as String?) ?: "1.0.0"

android {
    namespace = "com.tiptv.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.tiptv.app"
        minSdk = 26
        targetSdk = 34
        versionCode = ciVersionCode
        versionName = ciVersionName
        // Cloud sync (Firebase). Supplied by the FIREBASE_API_KEY / FIREBASE_PROJECT_ID repository
        // secrets in CI; when missing, the app builds fine and sync just shows as not set up.
        buildConfigField("String", "FIREBASE_API_KEY", "\"${System.getenv("FIREBASE_API_KEY").orEmpty().trim()}\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"${System.getenv("FIREBASE_PROJECT_ID").orEmpty().trim()}\"")
    }

    // Two apps from one codebase: "tv" (Android TV / Google TV; keeps the original package so
    // existing installs keep updating) and "mobile" (phones and tablets with their own touch
    // layout; a separate package, so it installs alongside).
    flavorDimensions += "device"
    productFlavors {
        create("tv") {
            dimension = "device"
            buildConfigField("boolean", "MOBILE", "false")
            buildConfigField("String", "APK_NAME", "\"Slate.apk\"")
        }
        create("mobile") {
            dimension = "device"
            applicationIdSuffix = ".mobile"
            buildConfigField("boolean", "MOBILE", "true")
            buildConfigField("String", "APK_NAME", "\"Slate-Mobile.apk\"")
        }
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("TIPTV_KEYSTORE")
            if (ks != null && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("TIPTV_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TIPTV_KEY_ALIAS")
                keyPassword = System.getenv("TIPTV_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val rel = signingConfigs.getByName("release")
            // No debug-key fallback: a release signed with another key could never update the installed app.
            if (rel.storeFile != null) signingConfig = rel
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Frosted-glass background blur (real blur on Android 12+, frosted tint below).
    implementation("dev.chrisbanes.haze:haze:1.0.2")

    val media3 = "1.4.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
}

// Fail closed: refuse to package a release APK without the permanent signing key.
tasks.matching { it.name.startsWith("package") && it.name.endsWith("Release") }.configureEach {
    doFirst {
        if (System.getenv("TIPTV_KEYSTORE").isNullOrBlank()) {
            throw GradleException("Release signing key missing (TIPTV_KEYSTORE). Refusing to build an APK that can't update the installed app.")
        }
    }
}
