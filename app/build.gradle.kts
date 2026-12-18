plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.novadesk.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.novadesk.launcher"
        minSdk = 24
        // 28: Android 10+ yalnızca hedef sürümü 29 ve üstü olan uygulamaların Wi-Fi/Bluetooth'u doğrudan değiştirmesini engeller.
        targetSdk = 28
        // SÜRÜM KURALI: her değişiklikte versionCode +1 ve versionName'in son rakamı +1 (bkz. AGENTS.md).
        versionCode = 12
        versionName = "1.9"
    }

    // Güncellemenin eski sürümün üstüne kurulabilmesi için her derleme AYNI anahtarla imzalanır.
    signingConfigs {
        create("nova") {
            storeFile = file("nova.keystore")
            storePassword = "novadesk"
            keyAlias = "nova"
            keyPassword = "novadesk"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("nova")
        }
        release {
            isMinifyEnabled = false
            // Yan yükleme için sabit NovaDesk anahtarıyla imzalanır (app/nova.keystore).
            // Mağaza yayını için kendi anahtarınızı signingConfigs içinde tanımlayın.
            signingConfig = signingConfigs.getByName("nova")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
