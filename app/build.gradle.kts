plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.parcelize")
}

// PS5 Remote Play için açık kaynak chiaki-ng (AGPL-3.0). CI'da sabit bir sürümü ../chiaki-ng klasörüne indirilir.
val chiakiKlasoru = rootProject.file("chiaki-ng")

android {
    namespace = "com.msabri.tvceviri"
    compileSdk = 34
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.msabri.tvceviri"
        minSdk = 26
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "2.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        // TV'ler ARM işlemcili: x86 kütüphanelerini çıkararak APK'yı küçült
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }

        externalNativeBuild {
            cmake {
                // chiaki-ng'nin kendi Android derlemesiyle aynı seçenekler
                arguments += listOf(
                    "-DCHIAKI_ENABLE_TESTS=OFF",
                    "-DCHIAKI_ENABLE_CLI=OFF",
                    "-DCHIAKI_ENABLE_GUI=OFF",
                    "-DCHIAKI_ENABLE_SETSU=OFF",
                    "-DCHIAKI_ENABLE_ANDROID=ON",
                    "-DCHIAKI_ENABLE_FFMPEG_DECODER=OFF",
                    "-DCHIAKI_ENABLE_PI_DECODER=OFF",
                    "-DCHIAKI_LIB_ENABLE_OPUS=OFF",
                    "-DCHIAKI_ENABLE_SPEEX=OFF",
                    "-DCHIAKI_LIB_OPENSSL_EXTERNAL_PROJECT=ON",
                    "-DCHIAKI_LIB_JSONC_EXTERNAL_PROJECT=ON",
                    "-DCHIAKI_LIB_MINIUPNPC_EXTERNAL_PROJECT=ON",
                    "-DCHIAKI_ENABLE_STEAM_SHORTCUT=OFF",
                    "-DCHIAKI_ENABLE_STEAMDECK_NATIVE=OFF",
                    "-DANDROID_STL=c++_shared",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                    "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
                )
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = File(chiakiKlasoru, "CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets {
        getByName("main") {
            // Yalnızca yerel kütüphanenin Kotlin köprüsü (com.metallic.chiaki.lib.Chiaki.kt)
            java.srcDir(File(chiakiKlasoru, "android/app/src/main/java/com/metallic/chiaki/lib"))
        }
    }

    buildFeatures {
        prefab = true // oboe (ses kütüphanesi) yerel derlemeye buradan bağlanır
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

    packaging {
        jniLibs { useLegacyPackaging = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=kotlin.ExperimentalUnsignedTypes")
    }
}

dependencies {
    // Cihaz üzerinde yazı tanıma (Latin alfabesi, model uygulamanın içinde)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Cihaz üzerinde ücretsiz çeviri (İngilizce -> Türkçe paketi ilk açılışta indirilir)
    implementation("com.google.mlkit:translate:17.0.3")
    // Cihaz üzerinde dil tanıma: yalnızca İngilizce metni çevirmek için (Türkçe menüler atlanır)
    implementation("com.google.mlkit:language-id:17.0.6")
    // Remote Play yerel kütüphanesinin ses bağımlılığı (ses çalınmaz ama bağlantı için gerekli)
    implementation("com.google.oboe:oboe:1.10.0")
    // PSN girişini telefondan yapmak için QR kod
    implementation("com.google.zxing:core:3.5.3")
}
