plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.bodix.terminal"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.bodix.terminal"
        minSdk = 24
        targetSdk = 28
        versionCode = 3
        versionName = "1.2-termux-vt"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
}

dependencies {
    // Official Termux terminal emulator and interactive VT terminal view.
    implementation("com.termux.termux-app:terminal-view:0.118.0")
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
}
