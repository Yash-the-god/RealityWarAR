plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 7
val persistentKeystore = file("realitywar.p12")

android {
    namespace = "com.realitywar.ar"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.realitywar.ar"
        minSdk = 26
        targetSdk = 35
        versionCode = ciRunNumber
        versionName = "6.0.$ciRunNumber-pro-flawless"
    }

    signingConfigs {
        if (persistentKeystore.exists()) {
            create("consistent") {
                storeFile = persistentKeystore
                storePassword = System.getenv("KEYSTORE_PASS") ?: "RealityWarAR2026"
                keyAlias = "realitywar"
                keyPassword = System.getenv("KEYSTORE_PASS") ?: "RealityWarAR2026"
            }
        }
    }

    buildTypes {
        getByName("debug") {
            if (persistentKeystore.exists()) {
                signingConfig = signingConfigs.getByName("consistent")
            }
        }
        getByName("release") {
            isMinifyEnabled = false
            if (persistentKeystore.exists()) {
                signingConfig = signingConfigs.getByName("consistent")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.ar:core:1.48.0")
    implementation("org.java-websocket:Java-WebSocket:1.5.7")
}
