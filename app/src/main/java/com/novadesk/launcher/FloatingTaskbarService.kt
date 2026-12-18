package com.novadesk.launcher

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diğer Android uygulamalarının üstünde ince bir Windows 11 görev çubuğu overlay'i gösterir.
 * SYSTEM_ALERT_WINDOW izni gerekir; Başlat/Ana ekran, Geri, Son uygulamalar, saat/pil ve
 * tek dokunuşla daraltma (küçük tutamaç) düğmeleri içerir.
 */
class FloatingTaskbarService : Service() {

    companion object {
        const val ACTION_START = "com.novadesk.launcher.TASKBAR_START"
        const val ACTION_STOP = "com.novadesk.launcher.TASKBAR_STOP"
        private const val CH_ID = "novadesk_taskbar"
        private const val NOTIF_ID = 1042

        @Volatile
        var running = false
            private set

        fun canDraw(ctx: Context): Boolean =
            Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

        fun start(ctx: Context) {
            if (!canDraw(ctx)) return
            val i = Intent(ctx, FloatingTaskbarService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, FloatingTaskbarService::class.java).setAction(ACTION_STOP))
        }
    }

    private var wm: WindowManager? = null
    private var bar: LinearLayout? = null
    private var clockView: TextView? = null
    private var collapsed = false
    private val main = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)

    private val ticker = object : Runnable {
        override fun run() {
            updateStatus()
            main.postDelayed(this, 15_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        running = true
        showOverlay()
        main.post(ticker)
        DiagLog.log("Taskbar", "Yüzen görev çubuğu başlatıldı")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (bar == null) showOverlay()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacks(ticker)
        removeOverlay()
        DiagLog.log("Taskbar", "Yüzen görev çubuğu durduruldu")
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH_ID, "Windows Görev Çubuğu", NotificationManager.IMPORTANCE_MIN)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val b = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CH_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        b.setContentTitle("NovaDesk SystemUI")
            .setContentText("Yüzen görev çubuğu etkin")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
        startForeground(NOTIF_ID, b.build())
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun mkBtn(label: String, weight: Float = 0f, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.MATCH_PARENT,
                weight
            )
            setOnClickListener { onClick() }
        }

    private fun showOverlay() {
        if (!canDraw(this)) {
            stopSelf()
            return
        }
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(0xDD1A1F2B.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0x33FFFFFF)
            }
            setPadding(dp(8), 0, dp(8), 0)
        }
        val btnStart = mkBtn("⊞") { openHome() }
        val btnBack = mkBtn("◁") { performGlobal(AccessibilityService.GLOBAL_ACTION_BACK) }
        val btnRecents = mkBtn("▢") { performGlobal(AccessibilityService.GLOBAL_ACTION_RECENTS) }
        val btnShade = mkBtn("◔") {
            val i = Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("open_panel", "notif")
            try { startActivity(i) } catch (_: Throwable) {}
        }
        val clock = TextView(this).apply {
            setTextColor(0xFFE6ECF5.toInt())
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
        }
        clockView = clock

        lateinit var btnToggle: TextView
        btnToggle = mkBtn("▾") {
            collapsed = !collapsed
            val vis = if (collapsed) View.GONE else View.VISIBLE
            btnBack.visibility = vis
            btnRecents.visibility = vis
            btnShade.visibility = vis
            clock.visibility = vis
            btnToggle.text = if (collapsed) "⊞" else "▾"
            btnStart.visibility = vis
        }

        root.addView(btnStart)
        root.addView(btnBack)
        root.addView(btnRecents)
        root.addView(btnShade)
        root.addView(clock)
        root.addView(btnToggle)

        val type = if (Build.VERSION.SDK_INT >= 26)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            dp(40),
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(6)
        }
        try {
            wm?.addView(root, lp)
            bar = root
            updateStatus()
        } catch (e: Throwable) {
            DiagLog.log("Taskbar", "Overlay hatası: ${e.message}")
            stopSelf()
        }
    }

    private fun removeOverlay() {
        bar?.let {
            try { wm?.removeView(it) } catch (_: Throwable) {}
        }
        bar = null
        clockView = null
    }

    private fun updateStatus() {
        val bi = try {
            registerReceiver(null, batteryFilter)
        } catch (_: Throwable) {
            null
        }
        val level = bi?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bi?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val t = timeFmt.format(Date())
        clockView?.text = if (pct >= 0) "$t · %$pct" else t
    }

    private fun openHome() {
        val i = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(i) } catch (_: Throwable) {}
    }

    private fun performGlobal(action: Int) {
        NovaAccessibilityService.instance?.performGlobalAction(action) ?: run {
            if (action == AccessibilityService.GLOBAL_ACTION_BACK) {
                DiagLog.log("Taskbar", "Geri için erişilebilirlik servisi gerekli")
            }
        }
    }
}
