import java.io.File
import java.net.URL
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.vpnservice.app"
    compileSdk = 35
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

// Xray core: download libv2ray.aar once and unpack classes.jar + native libs (no AAR handling needed)
val xrayJar = file("libs/libv2ray-classes.jar")
if (!xrayJar.exists() || !file("src/main/jniLibs/arm64-v8a/libgojni.so").exists()) {
    val tmp = File(xrayJar.parentFile, "libv2ray.aar.tmp")
    xrayJar.parentFile.mkdirs()
    URL("https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.12.11/libv2ray.aar")
        .openStream().use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
    ZipInputStream(tmp.inputStream()).use { z ->
        var e = z.nextEntry
        while (e != null) {
            val target: File? = when (e.name) {
                "classes.jar" -> xrayJar
                "jni/arm64-v8a/libgojni.so" -> file("src/main/jniLibs/arm64-v8a/libgojni.so")
                "jni/armeabi-v7a/libgojni.so" -> file("src/main/jniLibs/armeabi-v7a/libgojni.so")
                else -> null
            }
            if (target != null) {
                target.parentFile.mkdirs()
                target.outputStream().use { o -> z.copyTo(o) }
            }
            e = z.nextEntry
        }
    }
    tmp.delete()
}

dependencies {
    implementation(files("libs/libv2ray-classes.jar"))
}
