plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.mrsogib.anywallpaper"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.mrsogib.anywallpaper"
        minSdk = 23        // Android 6
        targetSdk = 36     // Android 16
        versionCode = 1
        versionName = "1.0"
    }
    // Fixed key, so a newer build installs over the old one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.p12")
            storeType = "pkcs12"
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.caverock:androidsvg-aar:1.4")             // SVG images
    implementation("androidx.exifinterface:exifinterface:1.3.7")  // photo rotation info
}
