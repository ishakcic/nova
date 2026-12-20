package com.novadesk.launcher

/**
 * Arşiv çıkarma işlemlerinde Zip Bomb ve aşırı kaynak tüketimine karşı sınır denetimleri.
 * Android çerçevesine bağımlı değildir; birim testleriyle doğrudan doğrulanabilir.
 */
internal object ZipSafety {
    const val MAX_ENTRIES = 2_000
    const val MAX_TOTAL_BYTES = 512L * 1024L * 1024L      // 512 MB
    const val MAX_ENTRY_BYTES = 256L * 1024L * 1024L      // 256 MB
    const val MAX_COMPRESSION_RATIO = 100.0

    fun isSafeEntryName(name: String): Boolean {
        if (name.isBlank() || name.contains('\u0000')) return false
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith("/")) return false
        val parts = normalized.split('/')
        return parts.none { it == ".." }
    }

    fun isSafeRatio(compressedSize: Long, uncompressedBytes: Long): Boolean {
        if (compressedSize <= 0L) return uncompressedBytes <= MAX_ENTRY_BYTES
        return (uncompressedBytes.toDouble() / compressedSize.toDouble()) <= MAX_COMPRESSION_RATIO
    }
}
