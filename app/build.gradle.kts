plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "com.xrayclient.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xrayclient.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.4"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_24
        targetCompatibility = JavaVersion.VERSION_24
    }

    buildFeatures {
        compose = true
    }

    // llama.cpp РёСЃРїРѕР»РЅСЏРµС‚СЃСЏ РёР· nativeLibraryDir вЂ” Р±РёР±Р»РёРѕС‚РµРєРё РґРѕР»Р¶РЅС‹ Р»РµР¶Р°С‚СЊ РЅР° РґРёСЃРєРµ.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")

    // Jetpack Compose
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")

    // Navigation
    implementation("androidx.navigation:navigation-compose:2.7.6")

    // DataStore РґР»СЏ РЅР°СЃС‚СЂРѕРµРє
    implementation("androidx.datastore:datastore-preferences:1.0.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // Serialization РґР»СЏ С…СЂР°РЅРµРЅРёСЏ СЃРїРёСЃРєР° СЃРµСЂРІРµСЂРѕРІ
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")

    // QR Code СЃРєР°РЅРёСЂРѕРІР°РЅРёРµ (CameraX + ML Kit)
    implementation("androidx.camera:camera-core:1.3.1")
    implementation("androidx.camera:camera-camera2:1.3.1")
    implementation("androidx.camera:camera-lifecycle:1.3.1")
    implementation("androidx.camera:camera-view:1.3.1")
    implementation("com.google.mlkit:barcode-scanning:17.2.0")

    // РЇРґСЂРѕ РїСЂРѕРєСЃРё: xray-core (gomobile) Рё tun2socks
    implementation(files("libs/libv2ray.aar"))
    implementation(files("libs/hevtunnel-1.0.1.aar"))
}

