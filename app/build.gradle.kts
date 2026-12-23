plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "gr.ploigisi"
    compileSdk = 36
    (findProperty("ndk") as String?)?.let { ndkVersion = it } // lets the build strip debug data from the libraries
    packaging { jniLibs { useLegacyPackaging = true } }
    defaultConfig {
        applicationId = "gr.ploigisi"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "3"
        ndk { abiFilters += (findProperty("abi") as String? ?: "arm64-v8a") }
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        release { isMinifyEnabled = false } // signed outside the public repository
    }
    androidResources { noCompress += listOf("pmtiles", "bin", "pbf", "ttf") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    lint { abortOnError = false; checkReleaseBuilds = false }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("org.maplibre.gl:android-sdk:13.8.1")
    implementation("io.github.rallista:valhalla-mobile:0.6.6")
    implementation("io.github.rallista:valhalla-models:0.6.0")
    implementation("io.github.rallista:valhalla-models-config:0.6.0")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.1")
    implementation("org.tukaani:xz:1.10")
    implementation(files("libs/sherpa-onnx.aar")) // speech recognition, fetched by the build
    implementation("androidx.core:core-ktx:1.13.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
