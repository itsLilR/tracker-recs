import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// ---------------------------------------------------------------------------------------------
// The only two numbers to touch when releasing:
//  - extLib:     the anime extensions-lib version (hosters + seasons = 16). Kanshō accepts 12..16.
//  - extVersion: bump on every release so the app offers the update.
// ---------------------------------------------------------------------------------------------
val extLib = "16"
val extVersion = 1
val extName = "Anime Tracker Recs"
val pkgSuffix = "all.animetrackerrecs"

val signing = Properties().apply {
    val f = rootProject.file("signing.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "eu.kanade.tachiyomi.animeextension"
    compileSdk = 36

    defaultConfig {
        applicationId = "eu.kanade.tachiyomi.animeextension.$pkgSuffix"
        minSdk = 26
        targetSdk = 36
        // Same scheme as the community repos: versionName = "<lib>.<ext>"
        versionCode = extVersion
        versionName = "$extLib.$extVersion"
        manifestPlaceholders["extName"] = extName
        manifestPlaceholders["extLib"] = extLib
        manifestPlaceholders["extClass"] = "eu.kanade.tachiyomi.animeextension.all.animetrackerrecs.AnimeTrackerRecsSource"
        // 1 = may show 18+ entries (only when the user turns NSFW on in settings)
        manifestPlaceholders["extNsfw"] = "1"
    }

    signingConfigs {
        create("release") {
            val ks = signing.getProperty("storeFile") ?: System.getenv("KEYSTORE_FILE")
            if (ks != null) {
                storeFile = rootProject.file(ks)
                storePassword = signing.getProperty("storePassword") ?: System.getenv("KEYSTORE_PASSWORD")
                keyAlias = signing.getProperty("keyAlias") ?: System.getenv("KEY_ALIAS")
                keyPassword = signing.getProperty("keyPassword") ?: System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // Nothing to shrink: everything but our own classes is compileOnly (provided by the app).
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
                ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
        // The app supplies the Kotlin stdlib at runtime, and forks lag behind the app's Kotlin version.
        // Restricting the API level keeps us off stdlib functions an older app wouldn't have.
        apiVersion.set(KotlinVersion.KOTLIN_2_0)
        languageVersion.set(KotlinVersion.KOTLIN_2_0)
    }
}

base {
    archivesName.set("aniyomi-$pkgSuffix-v$extLib.$extVersion")
}

dependencies {
    // All provided by the app at runtime. Nothing here is bundled.
    compileOnly(project(":stub"))
    compileOnly(project(":anime-stub"))
    compileOnly("org.jetbrains.kotlin:kotlin-stdlib:2.2.21")
    compileOnly("com.squareup.okhttp3:okhttp:5.1.0")
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // JSON is parsed with Android's built-in org.json, so we don't depend on the app's serialization version.

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    testImplementation("org.jetbrains.kotlin:kotlin-stdlib:2.2.21")
    testImplementation("com.squareup.okhttp3:okhttp:5.1.0")
}
