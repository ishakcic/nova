package com.novadesk.launcher

/**
 * Sistem denetim arka uçları için soyutlama katmanı (v1.6.0).
 * Mevcut SystemControl yapısını bozmadan Root (APatch/KernelSU/Magisk),
 * Shizuku ve AccessibilityService yeteneklerini tek tip arayüzle raporlar.
 */
enum class BackendType(val label: String) {
    ROOT("APatch / Root"),
    SHIZUKU("Shizuku"),
    ACCESSIBILITY("Erişilebilirlik"),
    NONE("Yalnızca Sistem Ayarları")
}

data class BackendStatus(
    val type: BackendType,
    val available: Boolean,
    val detail: String = ""
)

interface SystemBackend {
    val type: BackendType
    fun isAvailable(): Boolean
    fun describe(): String
}

object BackendRegistry {
    /**
     * Öncelik sırası: ROOT > SHIZUKU > ACCESSIBILITY > NONE.
     */
    fun resolve(backends: List<SystemBackend>): SystemBackend? =
        backends
            .sortedBy {
                when (it.type) {
                    BackendType.ROOT -> 0
                    BackendType.SHIZUKU -> 1
                    BackendType.ACCESSIBILITY -> 2
                    BackendType.NONE -> 3
                }
            }
            .firstOrNull { it.isAvailable() }

    fun snapshot(backends: List<SystemBackend>): List<BackendStatus> =
        backends.map { BackendStatus(it.type, it.isAvailable(), it.describe()) }
}

/**
 * Varsayılan etkin nokta adı / bilgisayar adı: "DESKTOP-XXXXXXX".
 * index.html içindeki PCN ile aynı algoritma (Java String.hashCode -> base36).
 */
fun defaultApSsid(): String {
    val h = android.os.Build.MODEL.hashCode().toLong() and 0xffffffffL
    return "DESKTOP-" + java.lang.Long.toString(h, 36).uppercase().padStart(7, '0').take(7)
}
