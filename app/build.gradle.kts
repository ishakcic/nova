import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Yerel derlemede isteğe bağlı imza bilgileri için local.properties okunur (repoya eklenmez).
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

fun signingValue(envKey: String, propKey: String): String? =
    System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: localProps.getProperty(propKey)?.takeIf { it.isNotBlank() }

val ksPath = signingValue("NOVA_KEYSTORE_PATH", "nova.keystore.path")
val ksStorePass = signingValue("NOVA_STORE_PASSWORD", "nova.keystore.storePassword")
val ksAlias = signingValue("NOVA_KEY_ALIAS", "nova.keystore.alias")
val ksKeyPass = signingValue("NOVA_KEY_PASSWORD", "nova.keystore.keyPassword")
val hasSigningConfig = ksPath != null && ksStorePass != null && ksAlias != null && ksKeyPass != null && file(ksPath).isFile

android {
    namespace = "com.novadesk.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.novadesk.launcher"
        minSdk = 24
        // 28: Android 10+ yalnızca hedef sürümü 29+ olan uygulamaların Wi-Fi/Bluetooth'u doğrudan değiştirmesini engeller.
        // NOT: Play Store hedefi değildir; yan yükleme (sideload) / root masaüstü kullanımı için bilinçli bırakılmıştır.
        targetSdk = 28
        // SÜRÜM KURALI: her değişiklikte versionCode +1 ve SemVer sürümü artır (bkz. bump-version.sh).
        versionCode = 27
        versionName = "2.2.0"
    }

    signingConfigs {
        if (hasSigningConfig) {
            create("nova") {
                storeFile = file(ksPath!!)
                storePassword = ksStorePass
                keyAlias = ksAlias
                keyPassword = ksKeyPass
            }
        }
    }

    buildTypes {
        debug {
            if (hasSigningConfig) {
                signingConfig = signingConfigs.getByName("nova")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasSigningConfig) {
                signingConfig = signingConfigs.getByName("nova")
            }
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
    testImplementation("junit:junit:4.13.2")
}
