package com.novadesk.launcher

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.TextView
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * NovaDesk > Ayarlar içindeki Wi-Fi, Bluetooth, mobil etkin nokta, uçak modu gibi anahtarların,
 * Android'in ayar sayfasına yönlendirmeden doğrudan çalışması için.
 *
 * Android 10+ uygulamaların bu anahtarları kendi başına değiştirmesine izin vermez. Bu hizmet,
 * Hızlı Ayarlar panelini kullanıcı adına açıp ilgili kutucuğa dokunur (kullanıcının elle yapacağı işlemin aynısı).
 * Ekrandaki içerik saklanmaz, kaydedilmez ve hiçbir yere gönderilmez.
 */
class NovaAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NovaAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null
    }

    private val main = Handler(Looper.getMainLooper())
    private var curtain: FrameLayout? = null
    private val curtainToken = java.util.concurrent.atomic.AtomicInteger(0)

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        SystemControl.current?.onA11yChanged()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        hideCurtain()
        SystemControl.current?.onA11yChanged()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        hideCurtain()
        super.onDestroy()
    }

    /** Bölünmüş ekranı açar (NovaDesk üst/yan yarıya geçer). */
    fun toggleSplit(): Boolean = try {
        performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
    } catch (_: Throwable) {
        false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    /** Bir kutucuğu istenen duruma getirir. Arka plan iş parçacığında, bloklayarak çalışır. */
    internal fun applyTile(key: String, want: Int, note: String): QsResult {
        val spec = TileSpec.of(this, key) ?: return QsResult(false, -1, "unsupported")
        showCurtain(note)
        try {
            return QuickPanelDriver(this).run(spec, want)
        } finally {
            hideCurtain()
        }
    }

    // Hızlı Ayarlar paneli birkaç saniye görünür; yanıp sönmesin diye üstüne yarı saydam bir perde çekilir.
    // Perde dokunmayı geçirir ve bu uygulamaya aittir; sürücü kendi pencerelerini zaten yok sayar.
    @Suppress("DEPRECATION")
    private fun showCurtain(note: String) {
        val token = curtainToken.incrementAndGet()
        val latch = CountDownLatch(1)
        main.post {
            if (token != curtainToken.get()) {
                latch.countDown()
                return@post
            }
            try {
                if (curtain == null) {
                    val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                    val tv = TextView(this).apply {
                        text = note
                        setTextColor(Color.WHITE)
                        textSize = 16f
                        gravity = Gravity.CENTER
                    }
                    val f = FrameLayout(this).apply {
                        setBackgroundColor(Color.rgb(20, 27, 40))
                        addView(tv, FrameLayout.LayoutParams(-1, -1))
                    }
                    val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        if (android.os.Build.VERSION.SDK_INT < 30) WindowManager.LayoutParams.FLAG_FULLSCREEN else 0
                    val lp = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        flags,
                        PixelFormat.TRANSLUCENT
                    )
                    if (android.os.Build.VERSION.SDK_INT >= 28)
                        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    wm.addView(f, lp)
                    curtain = f
                }
            } catch (_: Throwable) {
                curtain = null
            }
            latch.countDown()
        }
        latch.await(800, TimeUnit.MILLISECONDS)
    }

    private fun hideCurtain() {
        curtainToken.incrementAndGet()
        main.post {
            try {
                curtain?.let { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(it) }
            } catch (_: Throwable) {
            }
            curtain = null
        }
    }
}
