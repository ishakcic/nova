package com.novadesk.launcher

import android.Manifest
import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.media.ExifInterface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.util.Base64
import android.util.LruCache
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Arayüzün (assets/index.html) Android'e açılan kapısı: window.Android.<yöntem>().
 *
 * Güvenlik: bu nesne YALNIZCA ana WebView'e eklenir ve o WebView yalnızca yerel assets sayfasını yükler.
 * Gerçek web sayfaları ayrı WebView'lerde (BrowserHost) açılır; onlara köprü verilmez.
 *
 * Dayanıklılık: @JavascriptInterface yöntemlerinde yakalanmayan bir istisna uygulamayı çökertir;
 * bu yüzden hepsi guard() ile sarılıdır.
 */
/** Güncellemelerin denetlendiği GitHub deposu (kullanici/depo). Başka depoya taşırsan burayı değiştir. */
const val UPDATE_REPO = "ishakcic/nova"

class Bridge(private val act: MainActivity) {

    private val root: File = Environment.getExternalStorageDirectory()
    private val textExt = setOf(
        "txt", "md", "json", "csv", "html", "htm", "js", "css", "xml", "log",
        "ini", "conf", "kt", "java", "py", "yml", "yaml", "sh"
    )
    private val iconCache = object : LruCache<String, String>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: String): Int = value.length * 2
    }

    private inline fun <T> guard(def: T, block: () -> T): T = try {
        block()
    } catch (e: Throwable) {
        def
    }

    private fun toast(msg: String) = act.runOnUiThread { Toast.makeText(act, msg, Toast.LENGTH_SHORT).show() }
    private fun isText(name: String) = name.substringAfterLast('.', "").lowercase() in textExt
    private fun start(i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); act.startActivity(i); true
    } catch (e: Exception) {
        false
    }

    /** Sırayla dener, ilk açılabilen etkinlikte durur. */
    private fun startAny(vararg intents: Intent): Boolean {
        for (i in intents) if (start(i)) return true
        return false
    }

    /** Dahili depolama kökünün dışına çıkan yolları reddeder. */
    private fun safe(rel: String): File? = try {
        val r = root.canonicalFile
        val f = File(r, rel).canonicalFile
        if (f == r || f.path.startsWith(r.path + File.separator)) f else null
    } catch (e: Exception) {
        null
    }

    private fun iconToBase64(d: Drawable, size: Int = 72): String {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    // ------------------------------------------------------------- cihaz

    @JavascriptInterface
    fun info(): String = guard("{}") {
        val ui = act.getSystemService(Context.UI_MODE_SERVICE) as android.app.UiModeManager
        val tv = ui.currentModeType == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION
        val bi = act.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        val plugged = (bi?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val present = bi?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: true
        val name = guard("") { Settings.Global.getString(act.contentResolver, "device_name") ?: "" }
        JSONObject().put("tv", tv).put("battery", pct).put("charging", plugged).put("hasBattery", present && !tv)
            .put("model", Build.MODEL).put("brand", Build.MANUFACTURER).put("name", name)
            .put("sdk", Build.VERSION.SDK_INT).put("rel", Build.VERSION.RELEASE)
            .put("cores", Runtime.getRuntime().availableProcessors())
            .toString()
    }

    @JavascriptInterface
    fun storage(): String = guard("{\"t\":0,\"f\":0}") {
        val s = StatFs(root.path)
        JSONObject().put("t", s.totalBytes).put("f", s.availableBytes).toString()
    }

    @JavascriptInterface
    fun mem(): String = guard("{\"t\":0,\"a\":0}") {
        val mi = ActivityManager.MemoryInfo()
        (act.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        JSONObject().put("t", mi.totalMem).put("a", mi.availMem).toString()
    }

    @JavascriptInterface
    fun net(): String = guard("{\"t\":\"none\"}") {
        val cm = act.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val nw = cm.activeNetwork
        val caps = if (nw != null) cm.getNetworkCapabilities(nw) else null
        val t = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "eth"
            else -> "other"
        }
        JSONObject().put("t", t).toString()
    }

    @JavascriptInterface
    fun secure(): Boolean = guard(false) {
        (act.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isDeviceSecure
    }

    @JavascriptInterface
    fun getVolume(): Int = guard(0) {
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max == 0) 0 else am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
    }

    /** Bazı cihazlarda "Rahatsız Etmeyin" açıkken setStreamVolume SecurityException atar. */
    /** Tek tıkla tüm gerekli izinleri, erişilebilirliği ve bildirim dinleyiciyi root ile açar (APatch zip gerekmez). */
    @JavascriptInterface
    fun autoGrantAllRoot() {
        thread(name = "nd-autogrant") {
            val pkg = act.packageName
            val a11y = "$pkg/${NovaAccessibilityService::class.java.name}"
            val notif = "$pkg/${NovaNotificationListener::class.java.name}"
            val cmd = buildString {
                append("pm grant ").append(pkg).append(" android.permission.WRITE_SECURE_SETTINGS; ")
                append("appops set ").append(pkg).append(" SYSTEM_ALERT_WINDOW allow; ")
                append("cmd deviceidle whitelist +").append(pkg).append("; ")
                append("settings put secure enabled_accessibility_services '").append(a11y).append("'; ")
                append("settings put secure accessibility_enabled 1; ")
                append("settings put secure enabled_notification_listeners '").append(notif).append("'; ")
                append("settings put global novadesk_full_win 1; ")
                append("settings put global heads_up_notifications_enabled 0; ")
                append("settings put global novadesk_block_shade 1; ")
                append("settings put global novadesk_redirect_power 1; ")
                append("settings put global enable_freeform_support 1; ")
                append("settings put global force_resizable_activities 1; ")
                append("settings put global enable_non_resizable_multi_window 1")
            }
            val ok = suRun(cmd).first
            DiagLog.log("AutoGrant", "ok=$ok")
            if (ok) {
                act.getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE).edit()
                    .putBoolean("full_win", true)
                    .putBoolean("block_shade", true)
                    .putBoolean("redirect_power", true)
                    .apply()
                if (FloatingTaskbarService.canDraw(act)) FloatingTaskbarService.start(act)
            }
            act.runJs("window.__autoGrantDone&&window.__autoGrantDone($ok)")
        }
    }

    /** LSPosed hook değişikliklerini test etmek için SystemUI'yi yeniden başlatır. */
    @JavascriptInterface
    fun restartSystemUi() {
        thread(name = "nd-sysui") {
            val ok = suRun("killall com.android.systemui || pkill -f com.android.systemui").first
            DiagLog.log("SysUI", "restart ok=$ok")
            act.runJs("window.__sysuiRestarted&&window.__sysuiRestarted($ok)")
        }
    }

    @JavascriptInterface
    fun systemHubStatus(): String = guard("{}") {
        val sys = act.sys.state()
        JSONObject()
            .put("root", sys.optBoolean("root", false))
            .put("shz", sys.optInt("shz", 0))
            .put("a11y", NovaAccessibilityService.isConnected())
            .put("notif", NovaNotificationListener.isEnabled(act))
            .put("overlay", FloatingTaskbarService.canDraw(act))
            .put("overlayOn", FloatingTaskbarService.running)
            .put("fullWin", getWinFlag("full_win"))
            .put("hideSb", getWinFlag("hide_sb"))
            .put("blockShade", getWinFlag("block_shade"))
            .put("redirPower", getWinFlag("redirect_power"))
            .toString()
    }

    @JavascriptInterface
    fun getFullWindowsMode(): Boolean = guard(true) {
        act.getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE).getBoolean("full_win", true)
    }

    @JavascriptInterface
    fun getWinFlag(key: String): Boolean = guard(false) {
        val prefs = act.getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE)
        when (key) {
            "full_win" -> prefs.getBoolean("full_win", true)
            "hide_sb" -> prefs.getBoolean("hide_sb", false)
            "block_shade" -> prefs.getBoolean("block_shade", true)
            "redirect_power" -> prefs.getBoolean("redirect_power", true)
            else -> false
        }
    }

    @JavascriptInterface
    fun setWinFlag(key: String, on: Boolean): Boolean = guard(false) {
        val globalKey = when (key) {
            "hide_sb" -> "novadesk_hide_statusbar"
            "block_shade" -> "novadesk_block_shade"
            "redirect_power" -> "novadesk_redirect_power"
            else -> return@guard false
        }
        act.getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE)
            .edit()
            .putBoolean(key, on)
            .apply()
        val v = if (on) 1 else 0
        thread(name = "nd-flag-$key") {
            val ok = suRun("settings put global $globalKey $v").first
            DiagLog.log("WinMode", "$globalKey=$v root=$ok")
        }
        true
    }

    @JavascriptInterface
    fun getHideStatusBar(): Boolean = getWinFlag("hide_sb")

    @JavascriptInterface
    fun setHideStatusBar(on: Boolean): Boolean = setWinFlag("hide_sb", on)

    @JavascriptInterface
    fun setFullWindowsMode(on: Boolean): Boolean = guard(false) {
        val prefs = act.getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("full_win", on).apply()
        if (on && FloatingTaskbarService.canDraw(act)) {
            FloatingTaskbarService.start(act)
        } else if (!on) {
            FloatingTaskbarService.stop(act)
        }
        val v = if (on) 1 else 0
        val hu = if (on) 0 else 1
        val bs = if (on && prefs.getBoolean("block_shade", true)) 1 else 0
        val rp = if (on && prefs.getBoolean("redirect_power", true)) 1 else 0
        thread(name = "nd-winmode") {
            val cmd = "settings put global novadesk_full_win $v; " +
                "settings put global heads_up_notifications_enabled $hu; " +
                "settings put global novadesk_block_shade $bs; " +
                "settings put global novadesk_redirect_power $rp"
            val ok = suRun(cmd).first
            DiagLog.log("WinMode", "Tam Windows Modu=$on syncRoot=$ok")
        }
        true
    }

    /** Gerçek donanım ekran parlaklığını okur (0..100). */
    @JavascriptInterface
    fun getBrightness(): Int = guard(-1) {
        val raw = Settings.System.getInt(act.contentResolver, Settings.System.SCREEN_BRIGHTNESS, -1)
        if (raw < 0) -1 else (raw * 100 / 255).coerceIn(0, 100)
    }

    /** Gerçek donanım ekran parlaklığını ayarlar (WRITE_SETTINGS veya root). */
    @JavascriptInterface
    fun setBrightness(pct: Int): Boolean = guard(false) {
        val v = (pct.coerceIn(5, 100) * 255 / 100).coerceIn(10, 255)
        if (Settings.System.canWrite(act)) {
            Settings.System.putInt(act.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(act.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
            true
        } else {
            thread(name = "nd-br") {
                suRun("settings put system screen_brightness_mode 0; settings put system screen_brightness $v")
            }
            true
        }
    }

    private fun streamType(name: String): Int = when (name) {
        "music" -> AudioManager.STREAM_MUSIC
        "ring" -> AudioManager.STREAM_RING
        "notif" -> AudioManager.STREAM_NOTIFICATION
        "alarm" -> AudioManager.STREAM_ALARM
        else -> AudioManager.STREAM_MUSIC
    }

    /** Windows 11 Ses Karıştırıcı için 4 kanalın yüzdesini döndürür. */
    @JavascriptInterface
    fun getAudioMixer(): String = guard("{}") {
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val o = JSONObject()
        for (k in listOf("music", "ring", "notif", "alarm")) {
            val st = streamType(k)
            val max = am.getStreamMaxVolume(st)
            val pct = if (max <= 0) 0 else am.getStreamVolume(st) * 100 / max
            o.put(k, pct)
        }
        o.toString()
    }

    /** Belirli bir ses kanalını değiştirir (flags=0 -> yerel Android ses paneli gizli). */
    @JavascriptInterface
    fun setStreamVolume(stream: String, pct: Int): Boolean = guard(false) {
        val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val st = streamType(stream)
        val max = am.getStreamMaxVolume(st)
        am.setStreamVolume(st, (pct.coerceIn(0, 100) * max / 100).coerceIn(0, max), 0)
        true
    }

    @JavascriptInterface
    fun setVolume(p: Int) {
        guard(Unit) {
            val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, p.coerceIn(0, 100) * max / 100, 0)
        }
    }

    @JavascriptInterface
    fun btState(): String = guard("{\"on\":false,\"perm\":true,\"devs\":[]}") {
        val ad = (act.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        val perm = Build.VERSION.SDK_INT < 31 ||
            act.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        val devs = JSONArray()
        var on = false
        if (perm && ad != null) {
            try {
                on = ad.isEnabled
                for (d in ad.bondedDevices) devs.put(JSONObject().put("n", d.name ?: "").put("a", d.address ?: ""))
            } catch (e: SecurityException) {
            }
        }
        JSONObject().put("on", on).put("perm", perm).put("devs", devs).toString()
    }

    @JavascriptInterface
    fun requestBt() {
        if (Build.VERSION.SDK_INT >= 31)
            act.runOnUiThread { act.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 3) }
    }

    // ------------------------------------------- sistem anahtarları (Wi-Fi, Bluetooth, hotspot…)

    /** {"wifi":1,"bt":0,"hotspot":-1,…,"a11y":true,…}  1 açık, 0 kapalı, -1 bilinmiyor, -2 cihazda yok. */
    @JavascriptInterface
    fun sysState(): String = guard("{}") { act.sys.state().toString() }

    /** want: 1 aç, 0 kapat, -1 tersine çevir. Hemen "started" döner; sonuç window.__sys(json) ile gelir. */
    @JavascriptInterface
    fun sysSet(key: String, want: Int): String = guard("failed") { act.sys.set(key, want) }

    /** kind: a11y | appinfo | write | dnd | location. Dönüş: enabled | opened | asked | failed */
    @JavascriptInterface
    fun sysSetup(kind: String): String = guard("failed") { act.sys.setup(kind) }

    @JavascriptInterface
    fun wifiInfo(): String = guard("{}") { act.sys.wifiInfo().toString() }

    @JavascriptInterface
    fun diagLog(): String = guard("Kayıt yok.") { DiagLog.dump() }

    @JavascriptInterface
    fun diagClear() {
        guard(Unit) { DiagLog.clear() }
    }

    // ------------------------------------------- Windows SystemUI (Bildirimler, Overlay, Root Güç)

    @JavascriptInterface
    fun notifPerm(): Boolean = guard(false) { NovaNotificationListener.isEnabled(act) }

    @JavascriptInterface
    fun openNotifPerm() {
        act.runOnUiThread { start(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }

    @JavascriptInterface
    fun realNotifs(): String = guard("[]") { NovaNotificationListener.listJson(act) }

    @JavascriptInterface
    fun openNotif(key: String): Boolean = guard(false) { NovaNotificationListener.open(key) }

    @JavascriptInterface
    fun clearNotif(key: String): Boolean = guard(false) { NovaNotificationListener.clear(key) }

    @JavascriptInterface
    fun clearAllNotifs(): Boolean = guard(false) { NovaNotificationListener.clearAll() }

    @JavascriptInterface
    fun overlayPerm(): Boolean = guard(false) { FloatingTaskbarService.canDraw(act) }

    @JavascriptInterface
    fun overlayRunning(): Boolean = FloatingTaskbarService.running

    @JavascriptInterface
    fun openOverlayPerm() {
        act.runOnUiThread {
            start(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.packageName)))
        }
    }

    @JavascriptInterface
    fun setTaskbarOverlay(on: Boolean): String = guard("fail") {
        if (on) {
            if (!FloatingTaskbarService.canDraw(act)) {
                openOverlayPerm()
                "perm"
            } else {
                FloatingTaskbarService.start(act)
                "on"
            }
        } else {
            FloatingTaskbarService.stop(act)
            "off"
        }
    }

    @JavascriptInterface
    fun mediaState(): String = guard("{\"active\":false}") { MediaControl.stateJson(act) }

    @JavascriptInterface
    fun mediaAction(action: String): Boolean = guard(false) { MediaControl.action(act, action) }

    @JavascriptInterface
    fun getHotspotCfg(): String = guard("{\"ssid\":\"" + defaultApSsid() + "\",\"hasPass\":false}") {
        val prefs = act.getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE)
        val ssid = prefs.getString("ap_ssid", defaultApSsid()) ?: defaultApSsid()
        val pass = SecureStore.getString(act, "ap_pass", "")
        JSONObject().put("ssid", ssid).put("hasPass", pass.length >= 8).toString()
    }

    @JavascriptInterface
    fun setHotspotCfg(ssid: String, pass: String): Boolean = guard(false) {
        val cleanSsid = ssid.trim().replace(Regex("[^A-Za-z0-9_-]"), "").take(32)
        if (cleanSsid.isEmpty() || pass.length < 8) return@guard false
        act.getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE)
            .edit()
            .putString("ap_ssid", cleanSsid)
            .apply()
        val saved = SecureStore.putString(act, "ap_pass", pass)
        DiagLog.log("Sys", "Hotspot ayarları güncellendi: $cleanSsid (şifreli=$saved)")
        saved
    }

    /** APatch/root güç işlemleri: shutdown | reboot | recovery | bootloader */
    @JavascriptInterface
    fun rootPower(action: String): String = guard("fail") {
        val cmd = when (action) {
            "shutdown" -> "svc power shutdown"
            "reboot" -> "svc power reboot"
            "recovery" -> "svc power reboot recovery"
            "bootloader" -> "svc power reboot bootloader"
            else -> return@guard "unsupported"
        }
        thread(name = "nd-pwr") {
            val ok = suRun(cmd).first
            DiagLog.log("Power", "$action ok=$ok")
            if (!ok) toast("Root izni alınamadı (APatch'ten izin verin)")
        }
        "started"
    }

    // ---------------------------------------------------------- uygulamalar

    private fun iconFor(ri: ResolveInfo, pkg: String): String {
        val pm = act.packageManager
        val stamp = try { pm.getPackageInfo(pkg, 0).lastUpdateTime } catch (e: Throwable) { 0L }
        val key = "$pkg@$stamp"
        val hit = iconCache.get(key)
        if (hit != null) return hit
        val v = try { iconToBase64(ri.loadIcon(pm)) } catch (e: Throwable) { "" }
        if (v.isNotEmpty()) iconCache.put(key, v)
        return v
    }

    private fun buildApps(): String {
        val pm = act.packageManager
        val seen = HashSet<String>()
        val rows = ArrayList<ResolveInfo>()
        for (cat in listOf(Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER)) {
            for (ri in pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                val p = ri.activityInfo.packageName
                if (p != act.packageName && seen.add(p)) rows.add(ri)
            }
        }
        val labelled = rows.map { Pair(it.loadLabel(pm).toString(), it) }.sortedBy { it.first.lowercase() }
        val arr = JSONArray()
        for (pr in labelled) {
            val p = pr.second.activityInfo.packageName
            arr.put(JSONObject().put("n", pr.first).put("p", p).put("i", iconFor(pr.second, p)))
        }
        return arr.toString()
    }

    /** Eşzamanlı sürüm (geriye uyumluluk). Çok uygulamalı cihazlarda arayüzü bloke eder; getAppsAsync tercih edilir. */
    @JavascriptInterface
    fun getApps(): String = guard("[]") { buildApps() }

    /** Liste arka planda hazırlanır, bitince window.__apps(json) çağrılır. */
    @JavascriptInterface
    fun getAppsAsync() {
        thread(name = "nd-apps") {
            val json = guard("[]") { buildApps() }
            act.runJs("window.__apps&&window.__apps(" + JSONObject.quote(json) + ")")
        }
    }

    @JavascriptInterface
    fun launch(pkg: String) {
        act.runOnUiThread {
            val pm = act.packageManager
            val i = pm.getLaunchIntentForPackage(pkg) ?: pm.getLeanbackLaunchIntentForPackage(pkg)
            if (i == null || !start(i)) Toast.makeText(act, "Açılamadı: $pkg", Toast.LENGTH_SHORT).show()
        }
    }

    /** Cihaz serbest biçimli (masaüstü) pencereleri destekliyor mu? */
    private fun freeformOk(): Boolean = guard(false) {
        act.packageManager.hasSystemFeature("android.software.freeform_window_management") ||
            Settings.Global.getInt(act.contentResolver, "enable_freeform_support", 0) == 1
    }

    @JavascriptInterface
    fun freeform(): Boolean = freeformOk()

    private fun launchIntent(pkg: String): Intent? {
        val pm = act.packageManager
        return (pm.getLaunchIntentForPackage(pkg) ?: pm.getLeanbackLaunchIntentForPackage(pkg))?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun report(pkg: String, mode: String) {
        DiagLog.log("Win", "$pkg -> $mode")
        act.runJs("window.__rwres&&window.__rwres(" + JSONObject.quote(pkg) + "," + JSONObject.quote(mode) + ")")
    }

    /** Uygulamayı NovaDesk ile yan yana (bölünmüş ekran) açar; olmazsa Android zaten tam ekran açar. */
    private fun openBeside(pkg: String, needToggle: Boolean) {
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        if (needToggle) {
            val ok = NovaAccessibilityService.instance?.toggleSplit() ?: false
            if (!ok) {
                launchIntent(pkg)?.let { try { act.startActivity(it) } catch (_: Throwable) {} }
                report(pkg, "full")
                return
            }
        }
        h.postDelayed({
            try {
                val j = launchIntent(pkg)
                if (j == null) {
                    report(pkg, "fail")
                } else {
                    j.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                    act.startActivity(j)
                    h.postDelayed({
                        report(pkg, if (act.isInMultiWindowMode) "split" else "full")
                    }, 1200)
                }
            } catch (_: Throwable) {
                report(pkg, "fail")
            }
        }, if (needToggle) 1000L else 0L)
    }

    /**
     * Uygulamayı NovaDesk içinde pencere gibi açmaya çalışır. Android başka uygulamayı WebView'e gömmeye
     * izin vermediğinden sırayla: (1) serbest biçimli pencere, (2) bölünmüş ekran (NovaDesk üstte/yanda, uygulama
     * yanında), (3) tam ekran denenir. Sonuç hemen "try" döner; gerçek sonuç window.__rwres ile bildirilir.
     */
    @JavascriptInterface
    fun launchWin(pkg: String, l: Int, t: Int, w: Int, h: Int): String = guard("fail") {
        val i = launchIntent(pkg)
        if (i == null) {
            toast("Açılamadı: $pkg")
            "fail"
        } else {
            val inMulti = Build.VERSION.SDK_INT >= 24 && act.isInMultiWindowMode
            val ff = !inMulti && freeformOk() && w > 120 && h > 120
            act.runOnUiThread {
                try {
                    if (inMulti) {
                        openBeside(pkg, false)
                    } else if (ff) {
                        val o = ActivityOptions.makeBasic()
                        o.setLaunchBounds(Rect(l, t, l + w, t + h))
                        try {
                            ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType).invoke(o, 5)
                        } catch (_: Throwable) {
                        }
                        act.startActivity(i, o.toBundle())
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                            // Pencere açıldıysa NovaDesk odağı kaybeder; hâlâ odaktaysa cihaz sınırı yok saymıştır.
                            if (act.hasWindowFocus()) openBeside(pkg, true) else report(pkg, "win")
                        }, 1400)
                    } else {
                        openBeside(pkg, true)
                    }
                } catch (e: Exception) {
                    Toast.makeText(act, "Açılamadı: $pkg", Toast.LENGTH_SHORT).show()
                    report(pkg, "fail")
                }
            }
            "try"
        }
    }

    // ------------------------------------------------------------ root ile pencerede açma

    /** Root iznini ister ve Android'in pencere ayarlarını açar. Sonuç window.__root ile bildirilir. */
    @JavascriptInterface
    fun rootEnable() {
        thread {
            val ok = suRun(
                "settings put global enable_freeform_support 1 && " +
                    "settings put global force_resizable_activities 1"
            ).first
            act.runJs("window.__root&&window.__root($ok)")
        }
    }

    @JavascriptInterface
    fun rdWarm() = act.runOnUiThread { act.rd.warm() }

    /** Uygulamayı NovaDesk penceresinin içinde (sanal ekranda) açar. Koordinatlar WebView'a göre piksel. */
    @JavascriptInterface
    fun rdOpen(pkg: String, x: Int, y: Int, w: Int, h: Int) {
        val comp = launchIntent(pkg)?.component?.flattenToString()
        if (comp == null) {
            report(pkg, "fail")
            return
        }
        act.runOnUiThread { act.rd.open(pkg, comp, x, y, w, h) }
    }

    @JavascriptInterface
    fun rdMove(pkg: String, x: Int, y: Int, w: Int, h: Int) = act.runOnUiThread { act.rd.move(pkg, x, y, w, h) }

    @JavascriptInterface
    fun rdShow(pkg: String, visible: Boolean) = act.runOnUiThread { act.rd.show(pkg, visible) }

    @JavascriptInterface
    fun rdClose(pkg: String) = act.runOnUiThread { act.rd.close(pkg) }

    // ------------------------------------------------------------ güncelleme (GitHub Releases)

    @Suppress("DEPRECATION")
    @JavascriptInterface
    fun appVersion(): String = guard("{}") {
        val pi = act.packageManager.getPackageInfo(act.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        JSONObject().put("name", pi.versionName ?: "").put("code", code).put("repo", UPDATE_REPO).toString()
    }

    /** En son sürümü GitHub'dan sorar. Sonuç window.__upd(json) ile gelir. */
    @JavascriptInterface
    fun updCheck() {
        thread(name = "nd-upd") {
            val res = JSONObject()
            try {
                val c = URL("https://api.github.com/repos/$UPDATE_REPO/releases/latest").openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = 10000
                    c.readTimeout = 15000
                    c.setRequestProperty("Accept", "application/vnd.github+json")
                    c.setRequestProperty("User-Agent", "NovaDesk")
                    if (c.responseCode != 200) {
                        res.put("ok", false).put("msg", "http" + c.responseCode)
                    } else {
                        val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                        val assets = j.optJSONArray("assets")
                        var url = ""
                        var size = 0L
                        if (assets != null) for (i in 0 until assets.length()) {
                            val a = assets.getJSONObject(i)
                            if (a.optString("name").endsWith(".apk")) {
                                url = a.optString("browser_download_url")
                                size = a.optLong("size")
                                break
                            }
                        }
                        res.put("ok", true).put("tag", j.optString("tag_name")).put("notes", j.optString("body"))
                            .put("url", url).put("size", size)
                    }
                } finally {
                    c.disconnect()
                }
            } catch (e: Throwable) {
                res.put("ok", false).put("msg", "net")
            }
            act.runJs("window.__upd&&window.__upd(" + JSONObject.quote(res.toString()) + ")")
        }
    }

    private fun updDone(status: String) =
        act.runJs("window.__updd&&window.__updd(" + JSONObject.quote(status) + ")")

    /** APK'yı indirir (ilerleme: window.__updp(yüzde)), bitince kurulum ekranını açar (sonuç: window.__updd). */
    @JavascriptInterface
    fun updInstall(url: String) {
        if (!url.startsWith("https://github.com/$UPDATE_REPO/releases/download/")) {
            updDone("fail")
            return
        }
        thread(name = "nd-upd-dl") {
            try {
                val dir = File(act.cacheDir, "update").apply { mkdirs() }
                val out = File(dir, "NovaDesk.apk")
                val c = URL(url).openConnection() as HttpURLConnection
                var expectedTotal = -1L
                try {
                    c.connectTimeout = 15000
                    c.readTimeout = 30000
                    c.instanceFollowRedirects = true
                    c.setRequestProperty("User-Agent", "NovaDesk")
                    val code = c.responseCode
                    if (code !in 200..299) {
                        DiagLog.log("Update", "HTTP $code")
                        updDone("dlfail")
                        return@thread
                    }
                    val total = c.contentLengthLong
                    expectedTotal = total
                    var got = 0L
                    var last = -1
                    c.inputStream.use { ins ->
                        out.outputStream().use { os ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                os.write(buf, 0, n)
                                got += n
                                if (total > 0) {
                                    val p = (got * 100 / total).toInt()
                                    if (p != last) {
                                        last = p
                                        act.runJs("window.__updp&&window.__updp($p)")
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    c.disconnect()
                }
                val actualLen = out.length()
                if (actualLen < 100_000 || (expectedTotal > 0 && actualLen != expectedTotal)) {
                    out.delete()
                    DiagLog.log("Update", "Boyut uyuşmazlığı: $actualLen (beklenen=$expectedTotal)")
                    updDone("dlfail")
                } else if (!verifySha256IfAvailable(url, out)) {
                    out.delete()
                    DiagLog.log("Update", "SHA-256 doğrulaması başarısız")
                    updDone("hashfail")
                } else {
                    updDone(installApk(out))
                }
            } catch (e: Throwable) {
                DiagLog.log("Update", "İndirme hatası: ${e.message}")
                updDone("dlfail")
            }
        }
    }

    private fun verifySha256IfAvailable(apkUrl: String, apkFile: File): Boolean {
        val c = try {
            URL("$apkUrl.sha256").openConnection() as HttpURLConnection
        } catch (_: Throwable) {
            return true
        }
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "NovaDesk")
            if (c.responseCode != 200) return true // eski sürümlerde .sha256 olmayabilir
            val line = c.inputStream.bufferedReader().use { it.readText() }.trim()
            val expected = Regex("^([A-Fa-f0-9]{64})").find(line)?.groupValues?.get(1)?.lowercase()
                ?: return true
            val md = java.security.MessageDigest.getInstance("SHA-256")
            apkFile.inputStream().use { ins ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            val actual = md.digest().joinToString("") { "%02x".format(it) }
            val match = actual == expected
            DiagLog.log("Update", "SHA-256 kontrol: match=$match")
            match
        } catch (_: Throwable) {
            true
        } finally {
            c.disconnect()
        }
    }

    /** İndirilmiş APK'yı yeniden kurmayı dener ("bilinmeyen kaynak" izni verildikten sonra). */
    @JavascriptInterface
    fun updInstallLocal() {
        val f = File(File(act.cacheDir, "update"), "NovaDesk.apk")
        updDone(if (f.isFile) installApk(f) else "dlfail")
    }

    private fun installApk(f: File): String {
        if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
            act.runOnUiThread {
                start(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.packageName)))
            }
            return "perm"
        }
        val uri = Uri.parse("content://" + act.packageName + ".files/u/" + f.name)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val latch = java.util.concurrent.CountDownLatch(1)
        val ok = java.util.concurrent.atomic.AtomicBoolean(false)
        act.runOnUiThread {
            ok.set(start(i))
            latch.countDown()
        }
        latch.await(2000, java.util.concurrent.TimeUnit.MILLISECONDS)
        return if (ok.get()) "ok" else "fail"
    }

    @JavascriptInterface
    fun appInfo(pkg: String) {
        act.runOnUiThread {
            if (!start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))))
                Toast.makeText(act, "Uygulama bilgisi açılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun uninstall(pkg: String) {
        act.runOnUiThread {
            if (!start(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))))
                Toast.makeText(act, "Kaldırma başlatılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun openUrl(url: String) {
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return
        act.runOnUiThread {
            if (!start(Intent(Intent.ACTION_VIEW, Uri.parse(url))))
                Toast.makeText(act, "Tarayıcı bulunamadı", Toast.LENGTH_SHORT).show()
        }
    }

    @JavascriptInterface
    fun openSystem(kind: String) {
        val action = when (kind) {
            "wifi" -> Settings.ACTION_WIFI_SETTINGS
            "bt" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "home" -> Settings.ACTION_HOME_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "appsall" -> Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS
            "defaults" -> Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS
            "accounts" -> Settings.ACTION_SYNC_SETTINGS
            "air" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "vpn" -> Settings.ACTION_VPN_SETTINGS
            "print" -> Settings.ACTION_PRINT_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "privacy" -> Settings.ACTION_PRIVACY_SETTINGS
            "security" -> Settings.ACTION_SECURITY_SETTINGS
            "input" -> Settings.ACTION_INPUT_METHOD_SETTINGS
            "locale" -> Settings.ACTION_LOCALE_SETTINGS
            "access" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            "dev" -> Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            "notif" -> "android.settings.NOTIFICATION_SETTINGS"
            "battery" -> "android.settings.BATTERY_SAVER_SETTINGS"
            "hotspot" -> "android.settings.TETHER_SETTINGS"
            "update" -> "android.settings.SYSTEM_UPDATE_SETTINGS"
            else -> Settings.ACTION_SETTINGS
        }
        act.runOnUiThread {
            if (!startAny(Intent(action), Intent(Settings.ACTION_SETTINGS)))
                Toast.makeText(act, "Ayar sayfası açılamadı", Toast.LENGTH_SHORT).show()
        }
    }

    /** Termux'a yönlendirir. Dönüş: ok | missing | perm | denied */
    @JavascriptInterface
    fun openTermux(cmd: String): String {
        val pm = act.packageManager
        val installed = try { pm.getPackageInfo("com.termux", 0); true } catch (e: Exception) { false }
        if (!installed) {
            act.runOnUiThread { start(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux/"))) }
            return "missing"
        }
        if (cmd.isNotBlank()) {
            val perm = "com.termux.permission.RUN_COMMAND"
            if (act.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
                act.runOnUiThread { act.requestPermissions(arrayOf(perm), 2) }
                return "perm"
            }
            try {
                val i = Intent("com.termux.RUN_COMMAND")
                i.setClassName("com.termux", "com.termux.app.RunCommandService")
                i.putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
                i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-lc", cmd))
                i.putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
                i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false)
                if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(i) else act.startService(i)
            } catch (e: Exception) {
                act.runOnUiThread { pm.getLaunchIntentForPackage("com.termux")?.let { start(it) } }
                return "denied"
            }
        }
        act.runOnUiThread { pm.getLaunchIntentForPackage("com.termux")?.let { start(it) } }
        return "ok"
    }

    // --------------------------------------------------------------- dosyalar

    @JavascriptInterface
    fun hasStorage(): Boolean = guard(false) {
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else act.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    @JavascriptInterface
    fun requestStorage() {
        act.runOnUiThread {
            if (Build.VERSION.SDK_INT >= 30) {
                // Bazı cihazlarda (özellikle TV) uygulamaya özel sayfa yoktur; genel sayfaya, sonra Ayarlar'a düş.
                startAny(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + act.packageName)),
                    Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
                    Intent(Settings.ACTION_SETTINGS)
                )
            } else {
                try {
                    act.requestPermissions(
                        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1
                    )
                } catch (e: Exception) {
                    start(Intent(Settings.ACTION_SETTINGS))
                }
            }
        }
    }

    @JavascriptInterface
    fun list(rel: String): String = guard("[]") {
        val arr = JSONArray()
        val d = safe(rel)
        if (d != null) {
            for (f in (d.listFiles() ?: emptyArray()).take(5000)) {
                if (f.name.startsWith(".")) continue
                arr.put(
                    JSONObject().put("n", f.name).put("d", f.isDirectory)
                        .put("s", if (f.isFile) f.length() else 0L).put("m", f.lastModified())
                )
            }
        }
        arr.toString()
    }

    @JavascriptInterface
    fun readText(rel: String): String = guard("{\"ok\":false}") {
        val f = safe(rel)
        if (f == null || !f.isFile || f.length() > 1_000_000) {
            JSONObject().put("ok", false).toString()
        } else {
            JSONObject().put("ok", true).put("t", f.readText()).toString()
        }
    }

    @JavascriptInterface
    fun writeText(rel: String, text: String): Boolean = guard(false) {
        val f = safe(rel)
        if (f == null || (f.exists() && !isText(f.name))) {   // ikili dosyaları bozma
            false
        } else {
            f.parentFile?.mkdirs()
            f.writeText(text)
            true
        }
    }

    @JavascriptInterface
    fun makeDir(rel: String): Boolean = guard(false) { safe(rel)?.mkdirs() ?: false }

    @JavascriptInterface
    fun rename(from: String, to: String): Boolean = guard(false) {
        val a = safe(from)
        val b = safe(to)
        if (a == null || b == null || !a.exists() || b.exists() || a == root.canonicalFile) false else a.renameTo(b)
    }

    @JavascriptInterface
    fun copy(from: String, to: String): Boolean = guard(false) {
        val a = safe(from)
        val b = safe(to)
        if (a == null || b == null || !a.exists() || b.exists()) {
            false
        } else if (a.isDirectory && b.path.startsWith(a.path + File.separator)) {
            false
        } else {
            b.parentFile?.mkdirs()
            a.copyRecursively(b, false)
        }
    }

    @JavascriptInterface
    fun move(from: String, to: String): Boolean = guard(false) {
        val a = safe(from)
        val b = safe(to)
        if (a == null || b == null || !a.exists() || b.exists() || a == root.canonicalFile) {
            false
        } else if (a.isDirectory && b.path.startsWith(a.path + File.separator)) {
            false
        } else if (a.renameTo(b)) {
            true
        } else {
            a.copyRecursively(b, false) && a.deleteRecursively()
        }
    }

    // --------------------------------------------------- geri dönüşüm kutusu

    private fun trashDir(): File = File(root, ".NovaDesk/trash").apply { mkdirs() }

    @JavascriptInterface
    fun trash(rel: String): Boolean = guard(false) {
        val f = safe(rel)
        val r = root.canonicalFile
        if (f == null || !f.exists() || f == r) {
            false
        } else {
            val id = System.currentTimeMillis().toString() + (100..999).random()
            val dst = File(trashDir(), "$id.data")
            val meta = JSONObject().put("id", id).put("n", f.name)
                .put("from", f.parentFile?.relativeTo(r)?.path ?: "")
                .put("m", System.currentTimeMillis()).put("s", if (f.isFile) f.length() else 0L).put("d", f.isDirectory)
            val ok = f.renameTo(dst) || (f.copyRecursively(dst, true) && f.deleteRecursively())
            if (ok) File(trashDir(), "$id.json").writeText(meta.toString())
            ok
        }
    }

    @JavascriptInterface
    fun trashList(): String = guard("[]") {
        val items = ArrayList<JSONObject>()
        for (m in trashDir().listFiles { x -> x.name.endsWith(".json") } ?: emptyArray()) {
            try { items.add(JSONObject(m.readText())) } catch (e: Exception) { }
        }
        items.sortByDescending { it.optLong("m") }
        val arr = JSONArray()
        items.forEach { arr.put(it) }
        arr.toString()
    }

    @JavascriptInterface
    fun trashRestore(id: String): Boolean = guard(false) {
        if (!id.all { it.isDigit() }) {
            false
        } else {
            val metaF = File(trashDir(), "$id.json")
            val data = File(trashDir(), "$id.data")
            if (!metaF.exists() || !data.exists()) {
                false
            } else {
                val m = JSONObject(metaF.readText())
                val dir = safe(m.optString("from", ""))
                if (dir == null) {
                    false
                } else {
                    dir.mkdirs()
                    val name = m.getString("n")
                    if (name.isBlank() || name == "." || name == ".." || name.contains('/') || name.contains('\\')) {
                        return@guard false
                    }
                    val dirCanon = dir.canonicalFile
                    var t = File(dirCanon, name).canonicalFile
                    if (!t.path.startsWith(dirCanon.path + File.separator)) return@guard false
                    var i = 1
                    while (t.exists()) {
                        i++
                        t = File(dirCanon, "$name ($i)").canonicalFile
                    }
                    val ok = data.renameTo(t) || (data.copyRecursively(t, false) && data.deleteRecursively())
                    if (ok) metaF.delete()
                    ok
                }
            }
        }
    }

    @JavascriptInterface
    fun trashEmpty() {
        guard(Unit) { trashDir().deleteRecursively() }
    }

    // ------------------------------------------- dosya açma, paylaşma, küçük resim, arama

    private fun uriFor(rel: String): Uri = Uri.parse("content://" + act.packageName + ".files/f/" + Uri.encode(rel, "/"))

    @JavascriptInterface
    fun openFile(rel: String): Boolean {
        val f = safe(rel) ?: return false
        if (!f.isFile) return false
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
        val u = uriFor(rel)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(u, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        i.clipData = ClipData.newRawUri("", u)
        act.runOnUiThread {
            if (!start(i)) Toast.makeText(act, "Bu dosyayı açabilecek uygulama yok", Toast.LENGTH_SHORT).show()
        }
        return true
    }

    @JavascriptInterface
    fun share(rel: String) {
        val f = safe(rel) ?: return
        if (!f.isFile) return
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
        val u = uriFor(rel)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, u)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri("", u)
        act.runOnUiThread { start(Intent.createChooser(send, "Paylaş").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
    }

    @JavascriptInterface
    fun thumb(rel: String, size: Int): String {
        val f = safe(rel) ?: return ""
        if (!f.isFile || size < 16 || size > 512) return ""
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var s = 1
            while (o.outWidth / s / 2 >= size && o.outHeight / s / 2 >= size) s *= 2
            val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return ""
            var sq: Bitmap? = null
            var sc: Bitmap? = null
            try {
                val m = minOf(bmp.width, bmp.height)
                sq = Bitmap.createBitmap(bmp, (bmp.width - m) / 2, (bmp.height - m) / 2, m, m)
                sc = Bitmap.createScaledBitmap(sq, size, size, true)
                val out = ByteArrayOutputStream()
                sc.compress(Bitmap.CompressFormat.JPEG, 70, out)
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } finally {
                if (sc != null && sc !== sq && sc !== bmp) sc.recycle()
                if (sq != null && sq !== bmp) sq.recycle()
                bmp.recycle()
            }
        } catch (e: Throwable) {
            ""
        }
    }

    /** Fotoğraflar uygulaması için: en uzun kenarı en çok max piksel olan, EXIF yönü düzeltilmiş data: URL döndürür. */
    @JavascriptInterface
    fun image(rel: String, max: Int): String {
        val f = safe(rel) ?: return ""
        if (!f.isFile || f.length() > 80_000_000L || max < 64 || max > 2560) return ""
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) return ""
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2
            val raw = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return ""
            var bmp = raw
            try {
                val ori = try {
                    ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
                } catch (e: Exception) {
                    1
                }
                val deg = when (ori) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f }
                val sc = max.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
                if (deg != 0f || sc < 1f) {
                    val m = Matrix()
                    if (sc < 1f) m.postScale(sc, sc)
                    if (deg != 0f) m.postRotate(deg)
                    bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                }
                val png = f.extension.lowercase() == "png"
                val out = ByteArrayOutputStream()
                bmp.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 88, out)
                (if (png) "data:image/png;base64," else "data:image/jpeg;base64,") +
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } finally {
                if (bmp !== raw) bmp.recycle()
                raw.recycle()
            }
        } catch (e: Throwable) {
            ""
        }
    }

    @JavascriptInterface
    fun search(q: String): String = guard("[]") {
        val res = JSONArray()
        if (q.isNotBlank()) {
            val ql = q.lowercase()
            val r = root.canonicalFile
            val t0 = System.currentTimeMillis()
            val seq = r.walkTopDown().maxDepth(6).onEnter { !it.name.startsWith(".") }
            for (f in seq) {
                if (res.length() >= 40 || System.currentTimeMillis() - t0 > 500) break
                if (f != r && !f.name.startsWith(".") && f.name.lowercase().contains(ql)) {
                    res.put(JSONObject().put("n", f.name).put("rel", f.relativeTo(r).path).put("d", f.isDirectory))
                }
            }
        }
        res.toString()
    }

    // ----------------------------------------------------------- tarayıcı sekmeleri

    @JavascriptInterface fun bOpen(id: Int, url: String, desktop: Int) = act.browser.open(id, url, desktop != 0)
    @JavascriptInterface fun bGo(id: Int, url: String) = act.browser.go(id, url)
    @JavascriptInterface fun bBack(id: Int) = act.browser.back(id)
    @JavascriptInterface fun bFwd(id: Int) = act.browser.forward(id)
    @JavascriptInterface fun bReload(id: Int) = act.browser.reload(id)
    @JavascriptInterface fun bClose(id: Int) = act.browser.close(id)
    @JavascriptInterface fun bDesktop(id: Int, on: Int) = act.browser.setDesktop(id, on != 0)
    @JavascriptInterface fun bBounds(id: Int, l: Double, t: Double, w: Double, h: Double, vis: Int) =
        act.browser.bounds(id, l, t, w, h, vis != 0)

    // ----------------------------------------------------------- ekran alıntısı (root / APatch)

    private fun runRootWithOutput(cmd: String, timeoutSec: Long): Pair<Int, String> {
        val proc = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val buf = StringBuilder()
        // Pipe deadlock'u önlemek için çıktı waitFor'dan önce ayrı thread'de tüketilir.
        val reader = Thread {
            runCatching {
                proc.inputStream.bufferedReader().use { br ->
                    val chunk = CharArray(4096)
                    while (true) {
                        val n = br.read(chunk)
                        if (n < 0) break
                        if (buf.length < 8192) buf.append(chunk, 0, minOf(n, 8192 - buf.length))
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        val finished = proc.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            proc.destroyForcibly()
            reader.join(300)
            return -999 to "timeout"
        }
        reader.join(1000)
        return proc.exitValue() to buf.toString().trim()
    }

    @JavascriptInterface
    fun takeScreenshot(): String {
        return try {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots")
            if (!dir.exists()) dir.mkdirs()
            val name = "Ekran görüntüsü " + java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", java.util.Locale.US).format(java.util.Date()) + ".png"
            val out = File(dir, name)
            val (code, _) = runRootWithOutput("screencap -p '" + out.absolutePath.replace("'", "'\\''") + "'", 6)
            if (code == -999) {
                return JSONObject().put("ok", false).put("err", "timeout").toString()
            }
            if (code == 0 && out.exists() && out.length() > 0L) {
                DiagLog.log("Shot", "kaydedildi: ${out.name}")
                JSONObject().put("ok", true).put("name", name).put("path", out.absolutePath).toString()
            } else {
                JSONObject().put("ok", false).put("err", "exit_$code").toString()
            }
        } catch (e: Throwable) {
            DiagLog.log("Shot", "hata: ${e.message ?: e.javaClass.simpleName}")
            JSONObject().put("ok", false).put("err", e.message ?: "error").toString()
        }
    }

    @JavascriptInterface
    fun takeScreenshotAsync() {
        thread(name = "nd-shot") {
            val res = guard("{\"ok\":false,\"err\":\"error\"}") { takeScreenshot() }
            act.runJs("window.__shot&&window.__shot(" + JSONObject.quote(res) + ")")
        }
    }

    // ----------------------------------------------------------- v2.2.0: immersive bar, root APK install, ZIP

    @JavascriptInterface
    fun setImmersiveBar(mode: String): String {
        val cmd = when (mode) {
            "full" -> "settings put global policy_control immersive.full=*"
            "nav" -> "settings put global policy_control immersive.navigation=*"
            "status" -> "settings put global policy_control immersive.status=*"
            "off" -> "settings delete global policy_control"
            else -> return JSONObject().put("ok", false).put("err", "invalid_mode").toString()
        }
        return try {
            val ok = suRun(cmd).first
            DiagLog.log("Immersive", "$mode ok=$ok sdk=${Build.VERSION.SDK_INT}")
            val o = JSONObject().put("ok", ok).put("mode", mode)
            if (Build.VERSION.SDK_INT >= 30) {
                // Android 11+ (12-16 dahil) global policy_control desteğini kaldırmıştır.
                o.put("warn", "policy_control Android 11+ sürümlerinde sistem tarafından yok sayılabilir.")
            }
            o.toString()
        } catch (e: Throwable) {
            DiagLog.log("Immersive", "hata: ${e.message ?: e.javaClass.simpleName}")
            JSONObject().put("ok", false).put("err", e.message ?: "error").toString()
        }
    }

    @JavascriptInterface
    fun installApkRoot(rel: String): String {
        return try {
            val f = safe(rel)
            if (f == null || !f.isFile) {
                return JSONObject().put("ok", false).put("err", "invalid_path").toString()
            }
            val q = "'" + f.absolutePath.replace("'", "'\\''") + "'"
            val (code, out) = runRootWithOutput("pm install -r $q", 30)
            if (code == -999) {
                return JSONObject().put("ok", false).put("err", "timeout").toString()
            }
            val ok = code == 0 && out.contains("Success", ignoreCase = true)
            DiagLog.log("ApkRoot", "${f.name} ok=$ok")
            JSONObject().put("ok", ok).put("msg", out.take(240)).toString()
        } catch (e: Throwable) {
            DiagLog.log("ApkRoot", "hata: ${e.message ?: e.javaClass.simpleName}")
            JSONObject().put("ok", false).put("err", e.message ?: "error").toString()
        }
    }

    @JavascriptInterface
    fun installApkRootAsync(rel: String) {
        thread(name = "nd-apk-root") {
            val res = guard("{\"ok\":false,\"err\":\"error\"}") { installApkRoot(rel) }
            act.runJs("window.__apkRoot&&window.__apkRoot(" + JSONObject.quote(res) + ")")
        }
    }

    @JavascriptInterface
    fun zipList(rel: String): String {
        val arr = JSONArray()
        return try {
            val f = safe(rel)
            if (f == null || !f.isFile) return "[]"
            java.util.zip.ZipFile(f).use { zf ->
                val entries = zf.entries()
                var count = 0
                while (entries.hasMoreElements() && count < 150) {
                    val e = entries.nextElement()
                    arr.put(JSONObject().put("n", e.name).put("s", e.size).put("d", e.isDirectory))
                    count++
                }
            }
            arr.toString()
        } catch (e: Throwable) {
            DiagLog.log("Zip", "zipList hata: ${e.message ?: e.javaClass.simpleName}")
            "[]"
        }
    }

    @JavascriptInterface
    fun zipListAsync(rel: String) {
        thread(name = "nd-zip-list") {
            val res = guard("[]") { zipList(rel) }
            act.runJs("window.__zipList&&window.__zipList(" + JSONObject.quote(rel) + "," + JSONObject.quote(res) + ")")
        }
    }

    @JavascriptInterface
    fun zipExtract(rel: String): String {
        return try {
            val rootCanon = root.canonicalFile
            val f = safe(rel)
            if (f == null || !f.isFile) {
                return JSONObject().put("ok", false).put("err", "invalid_path").toString()
            }
            val base = f.nameWithoutExtension.ifBlank { "arsiv" } + "_ayiklandi"
            val dest = File(f.parentFile, base).canonicalFile
            if (!dest.path.startsWith(rootCanon.path + File.separator)) {
                return JSONObject().put("ok", false).put("err", "bad_dest").toString()
            }
            if (!dest.exists()) dest.mkdirs()
            val destPrefix = dest.canonicalPath + File.separator
            var extracted = 0
            var seenEntries = 0
            var totalBytes = 0L
            val buf = ByteArray(16 * 1024)
            java.util.zip.ZipFile(f).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    seenEntries++
                    if (seenEntries > ZipSafety.MAX_ENTRIES) {
                        DiagLog.log("Zip", "Girdi sınırı aşıldı: ${f.name}")
                        return JSONObject().put("ok", false).put("err", "too_many_entries").toString()
                    }
                    if (!ZipSafety.isSafeEntryName(e.name)) continue
                    val out = File(dest, e.name).canonicalFile
                    if (!out.path.startsWith(destPrefix)) continue
                    if (e.isDirectory) {
                        out.mkdirs()
                    } else {
                        out.parentFile?.mkdirs()
                        var entryBytes = 0L
                        zf.getInputStream(e).use { ins ->
                            out.outputStream().use { outs ->
                                while (true) {
                                    val n = ins.read(buf)
                                    if (n < 0) break
                                    entryBytes += n
                                    totalBytes += n
                                    if (entryBytes > ZipSafety.MAX_ENTRY_BYTES ||
                                        totalBytes > ZipSafety.MAX_TOTAL_BYTES ||
                                        !ZipSafety.isSafeRatio(e.compressedSize, entryBytes)
                                    ) {
                                        outs.flush()
                                        out.delete()
                                        DiagLog.log("Zip", "Zip Bomb engellendi: ${f.name}/${e.name}")
                                        return JSONObject().put("ok", false).put("err", "zip_limit").toString()
                                    }
                                    outs.write(buf, 0, n)
                                }
                            }
                        }
                        extracted++
                    }
                }
            }
            DiagLog.log("Zip", "çıkarıldı: ${f.name} -> $extracted dosya ($totalBytes bayt)")
            JSONObject().put("ok", true).put("dir", dest.name).put("count", extracted).toString()
        } catch (e: Throwable) {
            DiagLog.log("Zip", "zipExtract hata: ${e.message ?: e.javaClass.simpleName}")
            JSONObject().put("ok", false).put("err", e.message ?: "error").toString()
        }
    }

    @JavascriptInterface
    fun zipExtractAsync(rel: String) {
        thread(name = "nd-zip-ext") {
            val res = guard("{\"ok\":false,\"err\":\"error\"}") { zipExtract(rel) }
            act.runJs("window.__zipExtract&&window.__zipExtract(" + JSONObject.quote(rel) + "," + JSONObject.quote(res) + ")")
        }
    }
}
