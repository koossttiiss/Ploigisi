plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "gr.ploigisi"
    compileSdk = 36
    defaultConfig {
        applicationId = "gr.ploigisi"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1"
        ndk { abiFilters += (findProperty("abi") as String? ?: "arm64-v8a") }
    }
    buildTypes {
        release { isMinifyEnabled = false } // signed outside the public repository
    }
    androidResources { noCompress += listOf("pmtiles", "tar", "db", "pbf", "ttf") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { abortOnError = false; checkReleaseBuilds = false }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("org.maplibre.gl:android-sdk:13.8.1")
    implementation("io.github.rallista:valhalla-mobile:0.6.1")
    implementation("androidx.core:core-ktx:1.13.1")
}
