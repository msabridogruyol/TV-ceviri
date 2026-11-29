plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.msabri.tvceviri"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.msabri.tvceviri"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        // TV'ler ARM işlemcili: x86 kütüphanelerini çıkararak APK'yı küçült
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    signingConfigs {
        // Sabit anahtar: her derlemede aynı imza, böylece güncellemeler eski sürümün üstüne kurulur.
        create("sabit") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("sabit")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("sabit")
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
    // Cihaz üzerinde yazı tanıma (Latin alfabesi, model uygulamanın içinde)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Cihaz üzerinde ücretsiz çeviri (İngilizce -> Türkçe paketi ilk açılışta indirilir)
    implementation("com.google.mlkit:translate:17.0.3")
    // Cihaz üzerinde dil tanıma: yalnızca İngilizce metni çevirmek için (Türkçe menüler atlanır)
    implementation("com.google.mlkit:language-id:17.0.6")
}
