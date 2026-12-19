import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vpnservice.app"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.vpnservice.app"
        minSdk = 26
        targetSdk = 33
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

// Xray core (libv2ray.aar): downloaded once at configuration time so it is on the compile classpath
val xrayAar = file("libs/libv2ray.aar")
if (!xrayAar.exists() || xrayAar.length() < 1_000_000L) {
    xrayAar.parentFile.mkdirs()
    URL("https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.12.11/libv2ray.aar")
        .openStream().use { input -> xrayAar.outputStream().use { out -> input.copyTo(out) } }
}

dependencies {
    implementation(files("libs/libv2ray.aar"))
}
