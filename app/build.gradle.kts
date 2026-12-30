plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "de.rewuschel.tagesplan"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.rewuschel.tagesplan"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.8.1"
    }

    signingConfigs {
        // Same key as the earlier debug-built APKs, so installed copies update in place.
        // The key is ~/.android/debug.keystore on the build machine: back it up, never commit it.
        // Pinned by path: newer SDK tools may put a fresh debug key in ~/.config/.android,
        // and a release signed with that would not install over existing copies.
        create("release") {
            storeFile = file(System.getProperty("user.home") + "/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        // Same key for test builds, so they install over a released copy and back.
        debug { signingConfig = signingConfigs.getByName("release") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
