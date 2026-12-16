import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * Slate for Windows: Compose for Desktop, with the same data layer as the Android app
 * (sources, add-ons, cloud sync) compiled straight from app/src/main/java/com/tiptv/app/data.
 * Video plays through VLC's engine (vlcj), bundled into the installer by the CI build.
 */
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val appVersion = (findProperty("versionName") as String?) ?: "1.0.0"
val appCode = (findProperty("versionCode") as String?) ?: "1"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// The Android app's BuildConfig, for the shared code (Firebase project, version).
val buildConfigDir = layout.buildDirectory.dir("generated/buildconfig")
val generateBuildConfig by tasks.registering {
    val firebaseKey = System.getenv("FIREBASE_API_KEY").orEmpty().trim()
    val firebaseProject = System.getenv("FIREBASE_PROJECT_ID").orEmpty().trim()
    val version = appVersion
    val code = appCode
    inputs.property("version", version)
    inputs.property("code", code)
    inputs.property("firebaseKey", firebaseKey)
    inputs.property("firebaseProject", firebaseProject)
    outputs.dir(buildConfigDir)
    doLast {
        val f = buildConfigDir.get().file("com/tiptv/app/BuildConfig.kt").asFile
        f.parentFile.mkdirs()
        f.writeText(
            """
            package com.tiptv.app

            object BuildConfig {
                const val VERSION_NAME = "$version"
                const val VERSION_CODE = $code
                const val FIREBASE_API_KEY = "$firebaseKey"
                const val FIREBASE_PROJECT_ID = "$firebaseProject"
                const val MOBILE = false
                const val APK_NAME = "Slate-Windows.msi"
            }
            """.trimIndent()
        )
    }
}

sourceSets {
    main {
        kotlin {
            // Shared with Android: everything in the data package except the Android drive scanner
            // (Windows has its own LocalFiles in DesktopFiles.kt).
            srcDir("../app/src/main/java/com/tiptv/app/data")
            exclude("**/LocalFiles.kt")
            srcDir(generateBuildConfig)
        }
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")

    // Same libraries the shared data layer uses on Android.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
    implementation("net.sf.kxml:kxml2:2.3.0")

    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    implementation("dev.chrisbanes.haze:haze:1.0.2")

    implementation("uk.co.caprica:vlcj:4.7.3")
}

compose.desktop {
    application {
        mainClass = "com.tiptv.desktop.MainKt"
        jvmArgs += listOf("-Xmx2g", "-Dfile.encoding=UTF-8")
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "Slate"
            packageVersion = appVersion
            description = "Slate"
            vendor = "Slate"
            // VLC (libvlc + plugins) is downloaded into appResources/windows/vlc by the CI build.
            appResourcesRootDir.set(project.layout.projectDirectory.dir("appResources"))
            modules(
                "java.instrument", "java.management", "java.naming", "java.net.http", "java.sql",
                "java.prefs", "jdk.crypto.ec", "jdk.unsupported", "jdk.accessibility", "jdk.charsets",
            )
            windows {
                menuGroup = "Slate"
                shortcut = true
                menu = true
                perUserInstall = true
                dirChooser = false
                // Fixed forever: lets each new installer upgrade the installed app in place.
                upgradeUuid = "8f2c1d3e-5b7a-4c9e-9a61-2f4e8b7c0d15"
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}
