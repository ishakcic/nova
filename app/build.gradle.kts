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
        // SÜRÜM KURALI: her değişiklikte versionCode +1 ve SemVer sürümü artır (bkz. bump-version.sh).
        versionCode = 14
        versionName = "1.1.0"
    }

    // CI ortamında GitHub Secrets (NOVA_KEYSTORE_PATH, NOVA_STORE_PASSWORD, NOVA_KEY_ALIAS, NOVA_KEY_PASSWORD) önceliklidir.
    // Yerel derlemede app/nova.keystore mevcutsa kullanılır.
    val envKeystorePath = System.getenv("NOVA_KEYSTORE_PATH")
    val envStorePass = System.getenv("NOVA_STORE_PASSWORD")
    val envKeyAlias = System.getenv("NOVA_KEY_ALIAS")
    val envKeyPass = System.getenv("NOVA_KEY_PASSWORD")
    val hasEnvSigning = !envKeystorePath.isNullOrBlank() &&
        !envStorePass.isNullOrBlank() &&
        !envKeyAlias.isNullOrBlank() &&
        !envKeyPass.isNullOrBlank()

    signingConfigs {
        create("nova") {
            if (hasEnvSigning) {
                storeFile = file(envKeystorePath!!)
                storePassword = envStorePass
                keyAlias = envKeyAlias
                keyPassword = envKeyPass
            } else {
                storeFile = file("nova.keystore")
                storePassword = "novadesk"
                keyAlias = "nova"
                keyPassword = "novadesk"
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("nova")
        }
        release {
            isMinifyEnabled = false
            // Yan yükleme için sabit NovaDesk anahtarıyla veya CI secret anahtarıyla imzalanır.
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
        checkReleaseBuilds = true
        warningsAsErrors = false
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
