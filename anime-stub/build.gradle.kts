plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "eu.kanade.tachiyomi.animestub"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

dependencies {
    // androidx.preference + NetworkHelper stubs live in :stub
    compileOnly(project(":stub"))
    compileOnly("org.jetbrains.kotlin:kotlin-stdlib:2.2.21")
    compileOnly("com.squareup.okhttp3:okhttp:5.1.0")
    compileOnly("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
}
