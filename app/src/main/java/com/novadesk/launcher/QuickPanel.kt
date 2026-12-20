package com.novadesk.launcher

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Metin eşleştirme için: küçük harf, Türkçe karakterleri ve tire çeşitlerini sadeleştirir. */
internal object Tx {
    fun norm(s: CharSequence?): String {
        if (s == null) return ""
        val sb = StringBuilder(s.length)
        for (ch in s) {
            sb.append(
                when (ch) {
                    'İ', 'I', 'ı' -> 'i'
                    'ç', 'Ç' -> 'c'
                    'ş', 'Ş' -> 's'
                    'ğ', 'Ğ' -> 'g'
                    'ö', 'Ö' -> 'o'
                    'ü', 'Ü' -> 'u'
                    '\u2010', '\u2011', '\u2012', '\u2013', '\u00AD' -> '-'
                    '\u00A0' -> ' '
                    else -> ch.lowercaseChar()
                }
            )
        }
        return sb.toString()
    }
}

/**
 * Hızlı Ayarlar panelindeki bir kutucuğun nasıl bulunacağını anlatır.
 * Etiketler hem sabit anahtar kelimelerden hem de SystemUI'nin kendi (dile uygun) dizelerinden gelir.
 */
internal class TileSpec(
    val key: String,
    private val resNames: List<String>,
    include: List<String>,
    exclude: List<String> = emptyList(),
    /** Android 12+ "İnternet" kutucuğu Wi-Fi / mobil veri anahtarını bir iletişim kutusunda gösterir. */
    val internetFallback: Boolean = false,
    val dialogIds: List<String> = emptyList()
) {
    val include: MutableList<String> = include.map { Tx.norm(it) }.toMutableList()
    private val exclude: List<String> = exclude.map { Tx.norm(it) }

    fun matches(label: String): Boolean =
        include.any { label.contains(it) } && exclude.none { label.contains(it) }

    fun addSystemLabels(svc: AccessibilityService) {
        try {
            val res = svc.packageManager.getResourcesForApplication(SYSUI)
            for (n in resNames) {
                val id = res.getIdentifier(n, "string", SYSUI)
                if (id != 0) {
                    val s = Tx.norm(res.getString(id)).trim()
                    if (s.length >= 3 && s !in include) include.add(s)
                }
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val SYSUI = "com.android.systemui"

        fun of(svc: AccessibilityService, key: String): TileSpec? {
            val spec = when (key) {
                "wifi" -> TileSpec(
                    "wifi", listOf("quick_settings_wifi_label"),
                    listOf("wi-fi", "wifi", "wlan"),
                    listOf("hotspot", "etkin nokta", "erisim noktasi", "baglanti noktasi", "tether", "paylas", "sharing", "direct", "calling"),
                    true, listOf("wifi_toggle")
                )
                "bt" -> TileSpec("bt", listOf("quick_settings_bluetooth_label"), listOf("bluetooth"))
                "hotspot" -> TileSpec(
                    "hotspot", listOf("quick_settings_hotspot_label"),
                    listOf(
                        "hotspot", "etkin nokta", "erisim noktasi", "baglanti noktasi", "tether", "internet paylasimi",
                        "wi-fi paylasimi", "wifi paylasimi", "portable", "tasinabilir"
                    )
                )
                "air" -> TileSpec(
                    "air", listOf("airplane_mode", "quick_settings_airplane_mode_label"),
                    listOf("airplane", "flight mode", "ucak", "ucus", "flugmodus", "modo avi", "mode avion")
                )
                "data" -> TileSpec(
                    "data", listOf("mobile_data", "quick_settings_cellular_detail_title"),
                    listOf("mobile data", "mobil veri", "cellular", "hucresel", "mobilfunk", "mobile daten", "datos moviles", "donnees mobiles", "kullanilan", "data usage"),
                    listOf("hotspot", "baglanti noktasi", "kullanilamiyor"), true, listOf("mobile_toggle")
                )
                "loc" -> TileSpec(
                    "loc", listOf("quick_settings_location_label"),
                    listOf("location", "konum", "standort", "ubicacion", "localisation")
                )
                "rot" -> TileSpec(
                    "rot", listOf("quick_settings_rotation_unlocked_label"),
                    listOf("auto-rotate", "auto rotate", "autorotate", "otomatik dondur", "oto. dondur", "oto dondur", "dondurme", "rotate", "rotation", "automatisch drehen", "yonu kilitle", "yon kilit", "dikey kilit", "portrait lock", "rotation lock")
                )
                "dnd" -> TileSpec(
                    "dnd", listOf("quick_settings_dnd_label"),
                    listOf("do not disturb", "rahatsiz etmeyin", "dnd", "nicht storen", "no molestar", "ne pas deranger")
                )
                "torch" -> TileSpec(
                    "torch", listOf("quick_settings_flashlight_label"),
                    listOf("flashlight", "el feneri", "fener", "torch", "taschenlampe", "linterna", "lampe torche")
                )
                "saver" -> TileSpec(
                    "saver", listOf("battery_detail_switch_title", "quick_settings_battery_saver_label"),
                    listOf("battery saver", "pil tasarrufu", "guc tasarrufu", "power saving", "energy saver", "akkusparmodus", "ahorro de bateria", "economiseur")
                )
                else -> null
            }
            spec?.addSystemLabels(svc)
            return spec
        }
    }
}

internal class QsResult(val ok: Boolean, val state: Int, val msg: String)

/**
 * Android'in Hızlı Ayarlar panelini açar, istenen kutucuğu bulur, gerekiyorsa dokunur ve paneli kapatır.
 * Yalnızca bir erişilebilirlik hizmetinin içinden, arka plan iş parçacığında çağrılır.
 */
internal class QuickPanelDriver(private val svc: AccessibilityService) {

    private val own: String = svc.packageName
    private val stateWords: Pair<Set<String>, Set<String>> by lazy { loadStateWords() }

    private class Found(val node: AccessibilityNodeInfo, val viaInternet: Boolean, val lab: String = "")

    // ------------------------------------------------------------------ ana akış

    fun run(spec: TileSpec, want: Int): QsResult {
        var res = QsResult(false, -1, "tile_missing")
        var dialog = false
        try {
            if (!svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) {
                return QsResult(false, -1, "panel_failed")
            }
            var found = waitFor(3500) { find(spec) }
            var swipes = 0
            while (found == null && swipes < 3) {
                swipe()
                swipes++
                found = waitFor(900) { find(spec) }
            }
            if (found == null) return QsResult(false, -1, "tile_missing")
            Thread.sleep(250)   // panel animasyonu otursun
            if (found.viaInternet) {
                dialog = true
                res = handleDialog(spec, found.node, want)
            } else {
                // "Yönü kilitle" kutucuğu açıkken döndürme KAPALI demektir: durum ters okunur.
                val inv = spec.key == "rot" && (found.lab.contains("kilit") || found.lab.contains("lock"))
                res = handleTile(found.node, want, inv)
            }
        } finally {
            closePanel(dialog)
        }
        return res
    }

    private fun handleTile(n: AccessibilityNodeInfo, want: Int, inv: Boolean = false): QsResult {
        val fix = { v: Int -> if (inv && v >= 0) 1 - v else v }
        val st = fix(stateOf(n))
        if (st == want) return QsResult(true, st, "ok")
        if (!click(n)) return QsResult(false, st, "click_failed")
        Thread.sleep(700)
        n.refresh()
        val st2 = fix(stateOf(n))
        return if (st2 == -1 || st2 == want) QsResult(true, if (st2 == -1) want else st2, "ok")
        else QsResult(false, st2, "no_change")
    }

    private fun handleDialog(spec: TileSpec, tile: AccessibilityNodeInfo, want: Int): QsResult {
        if (!click(tile)) return QsResult(false, -1, "click_failed")
        val sw = waitFor(2200) { findSwitch(spec) } ?: return QsResult(false, -1, "tile_missing")
        val st = if (sw.isChecked) 1 else 0
        if (st == want) return QsResult(true, st, "ok")
        if (!click(sw)) return QsResult(false, st, "click_failed")
        Thread.sleep(700)
        sw.refresh()
        val st2 = if (sw.isChecked) 1 else 0
        return QsResult(st2 == want, st2, if (st2 == want) "ok" else "no_change")
    }

    private fun closePanel(dialogOpen: Boolean) {
        try {
            // Android 12+: önce açık iletişim kutusu, sonra panel. Daha eski sürümlerde GERİ paneli kapatır.
            if (dialogOpen || Build.VERSION.SDK_INT < 31) {
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                Thread.sleep(300)
            }
            if (Build.VERSION.SDK_INT >= 31) {
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                Thread.sleep(250)
            }
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------------ arama

    private fun roots(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        try {
            for (w in svc.windows) {
                val r = w.root ?: continue
                if (r.packageName?.toString() == own) continue   // kendi penceremize (arayüz / perde) dokunma
                out.add(r)
            }
        } catch (_: Throwable) {
        }
        if (out.isEmpty()) {
            val r = svc.rootInActiveWindow
            if (r != null && r.packageName?.toString() != own) out.add(r)
        }
        return out
    }

    private fun collect(root: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        var n = 0
        while (q.isNotEmpty() && n < 4000) {
            val x = q.removeFirst()
            n++
            out.add(x)
            for (i in 0 until x.childCount) x.getChild(i)?.let { q.add(it) }
        }
    }

    private fun label(n: AccessibilityNodeInfo): String =
        Tx.norm((n.text?.toString() ?: "") + " " + (n.contentDescription?.toString() ?: ""))

    private fun onScreen(n: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        n.getBoundsInScreen(r)
        return r.width() > 4 && r.height() > 4
    }

    private val notificationIds = listOf(
        "expandable_notification_row", "notification_stack_scroller", "notification_shelf",
        "status_bar_notification", "notification_row", "notification_guts"
    )

    /** Bildirim satırlarındaki "Bluetooth bağlandı" gibi metinlere yanlışlıkla dokunmamak için. */
    private fun inNotification(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        var d = 0
        while (x != null && d < 18) {
            val id = x.viewIdResourceName
            if (id != null && notificationIds.any { id.contains(it) }) return true
            x = x.parent
            d++
        }
        return false
    }

    private fun clickableAncestor(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var x: AccessibilityNodeInfo? = n
        var d = 0
        while (x != null && d < 7) {
            if (x.isClickable) return x
            x = x.parent
            d++
        }
        return null
    }

    private fun recycleExcept(all: List<AccessibilityNodeInfo>, keep: AccessibilityNodeInfo?) {
        if (Build.VERSION.SDK_INT >= 33) return
        @Suppress("DEPRECATION")
        for (n in all) {
            if (n !== keep) {
                try { n.recycle() } catch (_: Throwable) {}
            }
        }
    }

    private fun find(spec: TileSpec): Found? {
        val all = ArrayList<AccessibilityNodeInfo>()
        for (r in roots()) collect(r, all)
        for (n in all) {
            if (!onScreen(n)) continue
            val lab = label(n)
            if (lab.isEmpty() || !spec.matches(lab) || inNotification(n)) continue
            val c = clickableAncestor(n) ?: continue
            recycleExcept(all, c)
            return Found(c, false, lab)
        }
        if (spec.internetFallback) {
            for (n in all) {
                if (!onScreen(n)) continue
                val lab = label(n)
                if (lab.isEmpty() || !lab.contains("internet") || inNotification(n)) continue
                val c = clickableAncestor(n) ?: continue
                recycleExcept(all, c)
                return Found(c, true)
            }
        }
        recycleExcept(all, null)
        return null
    }

    /** "İnternet" iletişim kutusundaki Wi-Fi / mobil veri anahtarı. */
    private fun findSwitch(spec: TileSpec): AccessibilityNodeInfo? {
        val all = ArrayList<AccessibilityNodeInfo>()
        var kept: AccessibilityNodeInfo? = null
        try {
            for (r in roots()) collect(r, all)
            val sw = all.filter { it.isCheckable && onScreen(it) }
            for (n in sw) {
                val id = n.viewIdResourceName ?: continue
                if (spec.dialogIds.any { id.endsWith(it) }) {
                    kept = n
                    return n
                }
            }
            for (n in sw) {
                val p = n.parent ?: continue
                val sb = StringBuilder()
                for (i in 0 until p.childCount) p.getChild(i)?.let { sb.append(label(it)).append(' ') }
                if (spec.matches(sb.toString())) {
                    kept = n
                    return n
                }
            }
            return null
        } finally {
            recycleExcept(all, kept)
        }
    }

    // ------------------------------------------------------------------ durum okuma

    private fun loadStateWords(): Pair<Set<String>, Set<String>> {
        val on = hashSetOf("on", "acik", "etkin", "enabled", "an", "ein", "encendido", "activado", "active", "actif", "allume")
        val off = hashSetOf("off", "kapali", "devre disi", "disabled", "aus", "apagado", "desactivado", "inactive", "desactive", "eteint", "pasif")
        try {
            val res = svc.packageManager.getResourcesForApplication(TileSpec.SYSUI)
            for ((names, set) in listOf(listOf("switch_bar_on") to on, listOf("switch_bar_off") to off)) {
                for (n in names) {
                    val id = res.getIdentifier(n, "string", TileSpec.SYSUI)
                    if (id != 0) set.add(Tx.norm(res.getString(id)).trim())
                }
            }
        } catch (_: Throwable) {
        }
        return Pair(on, off)
    }

    private fun parse(text: CharSequence?): Int {
        if (text == null) return -1
        val (on, off) = stateWords
        val tokens = Tx.norm(text).split(',', ';', '\n', '|').map { it.trim().trimEnd('.') }
        for (t in tokens) if (t in off) return 0
        for (t in tokens) if (t in on) return 1
        return -1
    }

    /** 1 = açık, 0 = kapalı, -1 = anlaşılamadı. */
    private fun stateOf(n: AccessibilityNodeInfo): Int {
        if (n.isCheckable) return if (n.isChecked) 1 else 0
        if (Build.VERSION.SDK_INT >= 30) {
            val s = parse(n.stateDescription)
            if (s != -1) return s
        }
        val d = parse(n.contentDescription)
        if (d != -1) return d
        val t = parse(n.text)
        if (t != -1) return t
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            if (c.isCheckable) return if (c.isChecked) 1 else 0
            val s = parse(c.text)
            if (s != -1) return s
            val cd = parse(c.contentDescription)
            if (cd != -1) return cd
        }
        return -1
    }

    // ------------------------------------------------------------------ dokunma ve kaydırma

    private fun click(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        var d = 0
        while (x != null && d < 5) {
            if (x.isClickable && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            x = x.parent
            d++
        }
        val r = Rect()
        n.getBoundsInScreen(r)
        if (r.width() <= 0 || r.height() <= 0) return false
        val p = Path()
        p.moveTo(r.exactCenterX(), r.exactCenterY())
        return gesture(p, 60)
    }

    private fun swipe() {
        val dm = svc.resources.displayMetrics
        val p = Path()
        p.moveTo(dm.widthPixels * 0.85f, dm.heightPixels * 0.30f)
        p.lineTo(dm.widthPixels * 0.15f, dm.heightPixels * 0.30f)
        gesture(p, 260)
    }

    private fun gesture(p: Path, dur: Long): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
        val sent = svc.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                ok = true
                latch.countDown()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                latch.countDown()
            }
        }, null)
        if (!sent) return false
        latch.await(1500, TimeUnit.MILLISECONDS)
        return ok
    }

    private fun <T> waitFor(ms: Long, f: () -> T?): T? {
        val t0 = System.currentTimeMillis()
        while (true) {
            val v = try { f() } catch (_: Throwable) { null }
            if (v != null) return v
            if (System.currentTimeMillis() - t0 > ms) return null
            Thread.sleep(150)
        }
    }
}
