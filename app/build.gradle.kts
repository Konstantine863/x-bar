import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Подпись релиза: keystore.properties в корне (gitignored) либо его создаёт release-workflow
// из секретов. Файла нет — release собирается неподписанным (как раньше).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    // Properties.load(InputStream) читает ISO-8859-1 и ломает Windows-пути с кириллицей — читаем UTF-8.
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.reader(Charsets.UTF_8).use { load(it) }
    }
}

android {
    namespace = "com.xrayclient.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xrayclient.app"
        minSdk = 24
        targetSdk = 35
    versionCode = 27
    versionName = "1.0.26"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // CI собирает на JDK 17 (см. .github/workflows/ci.yml), поэтому цель — 17.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    // JVM unit-тесты: android-заглушки (android.util.Log) не бросают "not mocked";
    // поведение production-кода не меняется.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // Детектор InvalidFragmentVersionForActivityResult ложный для этого приложения:
    // Fragment не используется, ActivityResult приходит из Compose.
    lint {
        disable += "InvalidFragmentVersionForActivityResult"
    }

    // llama.cpp исполняется из nativeLibraryDir — библиотеки должны лежать на диске.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

}

// TV-режим: в release исключаем x86_64 — на приставках arm64, x86_64 нужен только эмулятору.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.packaging.jniLibs.excludes.add("lib/x86_64/**")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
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

    // DataStore для настроек
    implementation("androidx.datastore:datastore-preferences:1.0.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // Serialization для хранения списка серверов
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")

    // QR Code сканирование (CameraX + ML Kit)
    implementation("androidx.camera:camera-core:1.3.1")
    implementation("androidx.camera:camera-camera2:1.3.1")
    implementation("androidx.camera:camera-lifecycle:1.3.1")
    implementation("androidx.camera:camera-view:1.3.1")
    implementation("com.google.mlkit:barcode-scanning:17.2.0")
    implementation("com.google.zxing:core:3.5.3")

    // Ядро прокси: xray-core (gomobile) и tun2socks
    implementation(files("libs/libv2ray.aar"))
    implementation(files("libs/hevtunnel-1.0.1.aar"))
    implementation(files("libs/awg.aar"))
    // Экспериментальное Rust-ядро (xray-rust-mobile, MPL-2.0), выбирается в меню разработчика.
    implementation("io.github.aimalygin:xray-rust-mobile:0.12.0")

    // JVM unit-тесты
    testImplementation("junit:junit:4.13.2")

    // Instrumented smoke-тесты (эмулятор)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.09.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
