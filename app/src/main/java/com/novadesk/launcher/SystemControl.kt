package com.novadesk.launcher

import android.Manifest
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Wi-Fi, Bluetooth, mobil etkin nokta, uçak modu, mobil veri, konum, otomatik döndürme,
 * Rahatsız Etmeyin, fener ve pil tasarrufunu Android ayar sayfasını açmadan okur ve değiştirir.
 *
 * Bir anahtar şu sırayla denenir:
 *  1. Android'in doğrudan izin verdiği yol (fener, döndürme, DND, WRITE_SECURE_SETTINGS verilmişse pil tasarrufu/konum…)
 *  2. Root varsa `svc` / `settings` komutları
 *  3. NovaAccessibilityService: Hızlı Ayarlar kutucuğuna kullanıcı adına dokunur (Android 10+ için tek genel yol)
 *
 * Durum değerleri: 1 = açık, 0 = kapalı, -1 = bilinmiyor, -2 = bu cihazda yok.
 */
class SystemControl(private val act: MainActivity) {

    companion object {
        @Volatile
        var current: SystemControl? = null

        val KEYS = listOf("wifi", "bt", "hotspot", "air", "data", "loc", "rot", "dnd", "torch", "saver")
        const val SECURE = "android.permission.WRITE_SECURE_SETTINGS"
        private const val AP_STATE = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        private const val TETHER_STATE = "android.net.conn.TETHER_STATE_CHANGED"
    }

    private val ctx: Context = act.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "nd-sys").apply { isDaemon = true } }

    @Volatile private var torchOn = 0
    @Volatile private var torchId: String? = null
    @Volatile private var hotspot = -1
    @Volatile private var suDeniedUntil = 0L

    private var started = false
    private var receiver: BroadcastReceiver? = null
    private val observers = ArrayList<ContentObserver>()
    private var torchCb: CameraManager.TorchCallback? = null
    private val notify = Runnable { act.runJs("window.__sysChanged&&window.__sysChanged()") }

    private class Res(val ok: Boolean, val st: Int, val msg: String, val via: String)

    private inline fun <T> g(def: T, f: () -> T): T = try { f() } catch (e: Throwable) { def }
    private fun b(v: Boolean) = if (v) 1 else 0
    private fun has(feature: String) = g(true) { ctx.packageManager.hasSystemFeature(feature) }

    init {
        current = this
        torchId = g<String?>(null) {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            cm.cameraIdList.firstOrNull { id ->
                val c = cm.getCameraCharacteristics(id)
                c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                    c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            }
        }
        hotspot = g(-1) {
            val wm = ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val m = WifiManager::class.java.getMethod("isWifiApEnabled")
            b(m.invoke(wm) as Boolean)
        }
    }

    // ------------------------------------------------------------------ yaşam döngüsü

    fun start() {
        if (started) return
        started = true
        val f = IntentFilter().apply {
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction("android.location.PROVIDERS_CHANGED")
            addAction("android.location.MODE_CHANGED")
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(AP_STATE)
            addAction(TETHER_STATE)
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                if (i == null) return
                when (i.action) {
                    AP_STATE -> {
                        val st = i.getIntExtra("wifi_state", -1)
                        if (st % 10 == 3) hotspot = 1 else if (st % 10 == 1) hotspot = 0
                    }
                    TETHER_STATE -> {
                        val act2 = i.getStringArrayListExtra("tetherArray")
                        if (act2 != null) {
                            hotspot = b(act2.any { n -> n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("softap") || n.startsWith("swlan") })
                        }
                    }
                }
                changed()
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED) else ctx.registerReceiver(r, f)
            receiver = r
        } catch (_: Throwable) {
        }
        g(Unit) {
            val cr = ctx.contentResolver
            val o = object : ContentObserver(main) {
                override fun onChange(selfChange: Boolean) = changed()
            }
            cr.registerContentObserver(Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, o)
            cr.registerContentObserver(Settings.Global.getUriFor("mobile_data"), false, o)
            observers.add(o)
        }
        g(Unit) {
            if (torchId != null) {
                val cb = object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                        if (cameraId == torchId) {
                            torchOn = b(enabled)
                            changed()
                        }
                    }
                }
                (ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager).registerTorchCallback(cb, main)
                torchCb = cb
            }
        }
    }

    fun stop() {
        if (!started) return
        started = false
        g(Unit) { receiver?.let { ctx.unregisterReceiver(it) } }
        receiver = null
        g(Unit) { for (o in observers) ctx.contentResolver.unregisterContentObserver(o) }
        observers.clear()
        g(Unit) { torchCb?.let { (ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager).unregisterTorchCallback(it) } }
        torchCb = null
        main.removeCallbacks(notify)
    }

    fun destroy() {
        stop()
        if (current === this) current = null
        pool.shutdown()
    }

    private fun changed() {
        main.removeCallbacks(notify)
        main.postDelayed(notify, 120)
    }

    fun onA11yChanged() = changed()

    // ------------------------------------------------------------------ durum

    fun stateOf(key: String): Int = g(-1) {
        when (key) {
            "wifi" -> if (!has(PackageManager.FEATURE_WIFI)) -2
            else b((ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled)
            "bt" -> {
                val ad = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                if (ad == null) -2 else b(ad.isEnabled)
            }
            "hotspot" -> if (!has(PackageManager.FEATURE_WIFI)) -2 else hotspot
            "air" -> b(Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0)
            "data" -> if (!has(PackageManager.FEATURE_TELEPHONY)) -2 else {
                val cr = ctx.contentResolver
                var v = Settings.Global.getInt(cr, "mobile_data", -1)
                if (v == -1) v = Settings.Global.getInt(cr, "mobile_data1", -1)
                if (v == -1) -1 else b(v != 0)
            }
            "loc" -> if (Build.VERSION.SDK_INT >= 28) {
                b((ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager).isLocationEnabled)
            } else {
                @Suppress("DEPRECATION")
                b(Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.LOCATION_MODE, 0) != 0)
            }
            "rot" -> b(Settings.System.getInt(ctx.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) != 0)
            "dnd" -> {
                val f = (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).currentInterruptionFilter
                if (f == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) -1 else b(f != NotificationManager.INTERRUPTION_FILTER_ALL)
            }
            "torch" -> if (torchId == null) -2 else torchOn
            "saver" -> b((ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode)
            else -> -1
        }
    }

    fun hasSecure(): Boolean = ctx.checkSelfPermission(SECURE) == PackageManager.PERMISSION_GRANTED

    private val suPaths = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/sbin/su", "/vendor/bin/su", "/su/bin/su", "/odm/bin/su"
    )
    private val rootPossible: Boolean by lazy { suPaths.any { File(it).exists() } }

    private fun component() = ComponentName(ctx, NovaAccessibilityService::class.java)

    fun a11yEnabled(): Boolean = g(false) {
        val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        val me = component()
        s.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun state(): JSONObject {
        val o = JSONObject()
        for (k in KEYS) o.put(k, stateOf(k))
        o.put("a11y", NovaAccessibilityService.isConnected())
        o.put("a11yOn", a11yEnabled())
        o.put("secure", hasSecure())
        o.put("root", rootPossible)
        o.put("shz", shzState())
        o.put("write", g(false) { Settings.System.canWrite(ctx) })
        o.put("dndAccess", g(false) { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted })
        o.put("sdk", Build.VERSION.SDK_INT)
        val backends = listOf(
            object : SystemBackend {
                override val type = BackendType.ROOT
                override fun isAvailable() = rootPossible && System.currentTimeMillis() >= suDeniedUntil
                override fun describe() = if (rootPossible) "su mevcut" else "root yok"
            },
            object : SystemBackend {
                override val type = BackendType.SHIZUKU
                override fun isAvailable() = shzState() == 2
                override fun describe() = when (shzState()) { 2 -> "hazır"; 1 -> "izin bekleniyor"; else -> "çalışmıyor" }
            },
            object : SystemBackend {
                override val type = BackendType.ACCESSIBILITY
                override fun isAvailable() = NovaAccessibilityService.isConnected()
                override fun describe() = if (a11yEnabled()) "açık" else "kapalı"
            }
        )
        o.put("activeBackend", BackendRegistry.resolve(backends)?.type?.label ?: BackendType.NONE.label)
        val bArr = org.json.JSONArray()
        for (bs in BackendRegistry.snapshot(backends)) {
            bArr.put(JSONObject().put("t", bs.type.label).put("ok", bs.available).put("d", bs.detail))
        }
        o.put("backends", bArr)
        return o
    }

    fun wifiInfo(): JSONObject {
        val perm = act.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        var ssid = ""
        if (perm) {
            g(Unit) {
                val wm = ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                val s = wm.connectionInfo?.ssid ?: ""
                if (s != "<unknown ssid>" && s != "0x") ssid = s.trim('"')
            }
        }
        return JSONObject().put("perm", perm).put("ssid", ssid)
    }

    // ------------------------------------------------------------------ değiştirme

    /** want: 1 aç, 0 kapat, -1 tersine çevir. Sonuç window.__sys(json) ile gelir. */
    fun set(key: String, want: Int): String {
        if (key !in KEYS) return "unsupported"
        pool.execute {
            val r = try {
                perform(key, want)
            } catch (e: Throwable) {
                Res(false, stateOf(key), "failed", "none")
            }
            deliver(key, r)
        }
        return "started"
    }

    private fun perform(key: String, want0: Int): Res {
        val cur = stateOf(key)
        if (cur == -2) return Res(false, cur, "unsupported", "none")
        val want = if (want0 < 0) (if (cur == 1) 0 else 1) else want0
        if (cur == want) return Res(true, cur, "ok", "none")

        if (direct(key, want)) return Res(true, settle(key, want), "ok", "direct")
        if (viaShell(key, want)) return Res(true, settle(key, want), "ok", "shell")

        val svc = NovaAccessibilityService.instance
            ?: return Res(false, cur, if (a11yEnabled()) "a11y_starting" else "a11y_required", "none")

        val r = svc.applyTile(key, want, "Ayar uygulanıyor…")
        var st = settle(key, want)
        if (st == -1) st = if (r.ok) (if (r.state != -1) r.state else want) else r.state
        if (key == "hotspot" && st != -1) hotspot = st
        return Res(r.ok && (st == want || st == -1), st, if (r.ok) "ok" else r.msg, "a11y")
    }

    /** Değişikliğin gerçekten yansımasını kısa süre bekler. */
    private fun settle(key: String, want: Int): Int {
        var st = stateOf(key)
        var t = 0
        while (st != want && st != -1 && t < 2600) {
            Thread.sleep(120)
            t += 120
            st = stateOf(key)
        }
        return st
    }

    @Suppress("DEPRECATION")
    private fun direct(key: String, want: Int): Boolean = g(false) {
        val on = want == 1
        val cr = ctx.contentResolver
        when (key) {
            // targetSdk 29+ için Android bunları her zaman false döndürür; eski hedefte/sistem uygulamasında çalışır.
            "wifi" -> (ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager).setWifiEnabled(on)
            "bt" -> {
                val ad = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                if (ad == null) false else if (on) ad.enable() else ad.disable()
            }
            "torch" -> setTorch(on)
            "rot" -> if (Settings.System.canWrite(ctx)) Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, b(on)) else false
            "dnd" -> {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.isNotificationPolicyAccessGranted) {
                    nm.setInterruptionFilter(
                        if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL
                    )
                    true
                } else false
            }
            "saver" -> if (hasSecure()) Settings.Global.putInt(cr, "low_power", b(on)) else false
            "loc" -> if (hasSecure()) {
                Settings.Secure.putInt(
                    cr, Settings.Secure.LOCATION_MODE,
                    if (on) Settings.Secure.LOCATION_MODE_HIGH_ACCURACY else Settings.Secure.LOCATION_MODE_OFF
                )
            } else false
            else -> false
        }
    }

    private fun setTorch(on: Boolean): Boolean {
        val id = torchId ?: return false
        (ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager).setTorchMode(id, on)
        torchOn = b(on)
        return true
    }

    /** Kabuk (root ya da Shizuku/shell yetkisi) ile çalışacak komut. */
    private fun cmdFor(key: String, want: Int): String? {
        val on = want == 1
        val en = if (on) "enable" else "disable"
        return when (key) {
            "wifi" -> "svc wifi $en"
            "bt" -> "svc bluetooth $en"
            "data" -> "svc data $en"
            "air" -> if (Build.VERSION.SDK_INT >= 30) "cmd connectivity airplane-mode $en"
            else "settings put global airplane_mode_on ${b(on)}; am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $on"
            "hotspot" -> if (Build.VERSION.SDK_INT >= 30) {
                if (on) {
                    val prefs = ctx.getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE)
                    val ssid = (prefs.getString("ap_ssid", defaultApSsid()) ?: defaultApSsid()).replace(Regex("[^A-Za-z0-9_-]"), "").ifEmpty { defaultApSsid() }
                    val pass = SecureStore.getString(ctx, "ap_pass", "")
                    if (pass.length >= 8) {
                        val safePass = pass.replace("'", "'\\''")
                        "cmd wifi start-softap $ssid wpa2 '$safePass'"
                    } else {
                        // Parola ayarlanmamışsa şifresiz (open) ağ açılmaz; kullanıcı uyarılıp güvenli akışa düşülür.
                        DiagLog.log("Sys", "hotspot parolası ayarlanmadı (min 8 karakter)")
                        return null
                    }
                } else "cmd wifi stop-softap"
            } else null
            "rot" -> "settings put system accelerometer_rotation ${b(on)}"
            "dnd" -> "cmd notification set_dnd ${if (on) "priority" else "off"}"
            "loc" -> "settings put secure location_mode ${if (on) 3 else 0}"
            "saver" -> "settings put global low_power ${b(on)}"
            else -> null
        }
    }

    private fun viaShell(key: String, want: Int): Boolean {
        val cmd = cmdFor(key, want) ?: return false
        val now = System.currentTimeMillis()
        if (rootPossible && now >= suDeniedUntil) {
            if (su(cmd)) return true
            suDeniedUntil = now + 60_000L
        }
        return shzState() == 2 && sh(cmd)
    }

    /** 0 = Shizuku yok/çalışmıyor, 1 = çalışıyor ama izin verilmedi, 2 = hazır. */
    fun shzState(): Int = g(0) {
        if (!rikka.shizuku.Shizuku.pingBinder()) 0
        else if (rikka.shizuku.Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) 2
        else 1
    }

    private fun waitProc(p: Process): Boolean {
        // Çıktı tamponunun dolup süreci kilitlememesi için stream'i arka planda boşalt.
        val drain = Thread {
            runCatching { p.inputStream.bufferedReader().use { it.readText() } }
            runCatching { p.errorStream.bufferedReader().use { it.readText() } }
        }.apply { isDaemon = true; start() }
        var t = 0
        var done = false
        while (!done && t < 6000) {
            try {
                p.exitValue()
                done = true
            } catch (e: IllegalThreadStateException) {
                Thread.sleep(50)
                t += 50
            }
        }
        if (!done) {
            p.destroy()
            drain.join(200)
            return false
        }
        drain.join(500)
        return p.exitValue() == 0
    }

    /** Shizuku üzerinden shell (adb) yetkisiyle komut çalıştırır. */
    private fun sh(cmd: String): Boolean = g(false) {
        val m = rikka.shizuku.Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        )
        m.isAccessible = true
        waitProc(m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process)
    }

    private fun su(cmd: String): Boolean = try {
        waitProc(Runtime.getRuntime().exec(arrayOf("su", "-c", cmd)))
    } catch (e: Throwable) {
        false
    }

    private fun deliver(key: String, r: Res) {
        DiagLog.log("Sys", "$key via=${r.via} ok=${r.ok} st=${r.st} msg=${r.msg}")
        val o = JSONObject().put("k", key).put("ok", r.ok).put("st", r.st).put("msg", r.msg).put("via", r.via)
        act.runJs("window.__sys&&window.__sys(" + JSONObject.quote(o.toString()) + ")")
        changed()
    }

    // ------------------------------------------------------------------ bir kerelik kurulum adımları

    private fun open(i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        act.startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    /** Dönüş: enabled (hizmet kendiliğinden açıldı) | opened (ayar sayfası açıldı) | failed */
    fun setup(kind: String): String = when (kind) {
        "a11y" -> if (enableA11yViaSecure()) {
            "enabled"
        } else {
            val cn = component().flattenToString()
            val i = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            // Desteklenen cihazlarda listede hizmeti öne çıkarır.
            i.putExtra(":settings:fragment_args_key", cn)
            i.putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", cn) })
            if (open(i)) "opened" else "failed"
        }
        "shizuku" -> when (shzState()) {
            2 -> "ready"
            1 -> {
                g(Unit) { rikka.shizuku.Shizuku.requestPermission(9) }
                "asked"
            }
            else -> {
                val li = ctx.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                if (li == null) {
                    open(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
                    "missing"
                } else {
                    open(li)
                    "opened"
                }
            }
        }
        "appinfo" -> if (open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))) "opened" else "failed"
        "write" -> if (open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))) "opened" else "failed"
        "dnd" -> if (open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))) "opened" else "failed"
        "location" -> {
            act.runOnUiThread { act.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 4) }
            "asked"
        }
        else -> "failed"
    }

    /** WRITE_SECURE_SETTINGS (adb ile bir kez verilir) varsa hizmeti ayar sayfasına girmeden açar. */
    private fun enableA11yViaSecure(): Boolean = g(false) {
        if (!hasSecure()) {
            false
        } else {
            val cr = ctx.contentResolver
            val me = component()
            val cur = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            if (!cur.split(':').any { ComponentName.unflattenFromString(it) == me }) {
                val n = if (cur.isEmpty()) me.flattenToString() else cur + ":" + me.flattenToString()
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, n)
            }
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        }
    }
}
