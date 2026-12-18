package com.novadesk.launcher

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Uygulama içi bellek tabanlı teşhis günlüğü (en fazla 150 satır).
 * Sistem anahtarları, root kabuğu, güncelleme ve yaşam döngüsü olaylarını kaydetmek için.
 */
object DiagLog {
    private const val MAX_LINES = 150
    private val lines = ArrayDeque<String>(MAX_LINES)
    private val fmt = ThreadLocal.withInitial { SimpleDateFormat("HH:mm:ss", Locale.US) }

    @Synchronized
    fun log(tag: String, msg: String) {
        val ts = fmt.get()?.format(Date()) ?: ""
        val clean = msg.replace('\n', ' ').take(300)
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast("[$ts] [$tag] $clean")
    }

    @Synchronized
    fun add(msg: String) {
        log("Bridge", msg)
    }

    @Synchronized
    fun dump(): String = if (lines.isEmpty()) "Kayıt yok." else lines.joinToString("\n")

    @Synchronized
    fun clear() {
        lines.clear()
    }
}
