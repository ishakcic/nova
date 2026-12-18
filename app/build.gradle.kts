import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Yerel veya CI imzalama bilgileri: ortam değişkenleri / local.properties önceliklidir.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

fun signingValue(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

val envKeystorePath = signingValue("NOVA_KEYSTORE_PATH", "nova.keystore.path")
val envStorePass = signingValue("NOVA_STORE_PASSWORD", "nova.keystore.storePassword")
val envKeyAlias = signingValue("NOVA_KEY_ALIAS", "nova.keystore.alias")
val envKeyPass = signingValue("NOVA_KEY_PASSWORD", "nova.keystore.keyPassword")
val hasEnvSigning = envKeystorePath != null && envStorePass != null && envKeyAlias != null && envKeyPass != null && file(envKeystorePath).isFile

android {
    namespace = "com.novadesk.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.novadesk.launcher"
        minSdk = 24
        // 28: Android 10+ yalnızca hedef sürümü 29+ olan uygulamaların Wi-Fi/Bluetooth'u doğrudan değiştirmesini engeller.
        targetSdk = 28
        // SÜRÜM KURALI: her değişiklikte versionCode +1 ve SemVer sürümü artır (bkz. bump-version.sh).
        versionCode = 34
        versionName = "3.1.0"
    }

    signingConfigs {
        create("nova") {
            if (hasEnvSigning) {
                storeFile = file(envKeystorePath!!)
                storePassword = envStorePass
                keyAlias = envKeyAlias
                keyPassword = envKeyPass
            } else {
                // Mevcut v2.1.0 güncellemeleriyle aynı imzayı korumak için varsayılan keystore kullanılır.
                storeFile = file("nova.keystore")
                storePassword = "novadesk"
                keyAlias = "nova"
                keyPassword = "novadesk"
            }
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("nova")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("nova")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = true
        warningsAsErrors = false
    }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    compileOnly("de.robv.android.xposed:api:82")
    testImplementation("junit:junit:4.13.2")
}
