package com.novadesk.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

class MainActivity : Activity() {

    companion object {
        const val REQ_CHOOSER = 77
        const val REQ_BROWSER_CHOOSER = 78
        private var lastRenderCrashAt = 0L
        private var renderCrashCount = 0
    }

    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    lateinit var browser: BrowserHost
    lateinit var sys: SystemControl
    lateinit var rd: RootDisplays
    var pendingChooser: ValueCallback<Array<Uri>>? = null
    var pendingBrowserChooser: ValueCallback<Array<Uri>>? = null
    private var pkgReceiver: BroadcastReceiver? = null
    private var imeHeight = 0
    @Volatile
    private var destroyed = false

    /** Ana arayüze JavaScript çalıştırır (tarayıcı olayları, Ana ekran tuşu vb.). */
    fun runJs(code: String) {
        if (destroyed || isFinishing || isDestroyed || !::web.isInitialized) return
        web.post {
            if (!destroyed && !isFinishing && !isDestroyed && ::web.isInitialized) {
                try {
                    web.evaluateJavascript(code, null)
                } catch (_: Throwable) {
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        web = WebView(this)
        web.setBackgroundColor(Color.BLACK)
        web.isFocusable = true
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true          // ayarlar ve sanal dosyalar localStorage'da saklanır
            // Yalnızca file:///android_asset sayfası yüklenir; dosya sistemi erişimi gerekmez.
            allowFileAccess = false
            allowContentAccess = true     // dosya seçiciden gelen content:// dosyaları
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            setSupportZoom(false)
            builtInZoomControls = false
            textZoom = 100                    // Android yazı tipi ölçeği düzeni bozmasın
            mediaPlaybackRequiresUserGesture = false
        }
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        browser = BrowserHost(this, root)
        sys = SystemControl(this)
        web.addJavascriptInterface(Bridge(this), "Android")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                // Ana WebView yalnızca yerel assets sayfasını gösterir; dış bağlantılar sistem tarayıcısına gider.
                if (u.scheme == "http" || u.scheme == "https") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, u))
                    } catch (_: Exception) {
                    }
                    return true
                }
                return false
            }

            /** WebView işlemi bellek yetersizliğinden öldürülürse uygulama çökmesin; döngüyü önlemek için limitli yeniden kurulum. */
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                val now = System.currentTimeMillis()
                renderCrashCount = if (now - lastRenderCrashAt < 10_000L) renderCrashCount + 1 else 1
                lastRenderCrashAt = now
                DiagLog.log("WebView", "onRenderProcessGone didCrash=${detail.didCrash()} count=$renderCrashCount")
                if (renderCrashCount <= 2) {
                    runOnUiThread { if (!destroyed && !isFinishing) recreate() }
                } else {
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        "WebView sürekli kapandı. Lütfen uygulamayı yeniden başlatın.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                return true
            }
        }
        // Winamp'ta müzik ve Ayarlar'da duvar kâğıdı seçebilmek için dosya seçici.
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                wv: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams
            ): Boolean {
                pendingChooser?.onReceiveValue(null)
                pendingChooser = cb
                val types = p.acceptTypes.filter { it.contains('/') }
                val i = Intent(Intent.ACTION_GET_CONTENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(types.singleOrNull() ?: if (types.isEmpty() && p.mode == FileChooserParams.MODE_OPEN_MULTIPLE) "audio/*" else "*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                return try {
                    startActivityForResult(i, REQ_CHOOSER)
                    true
                } catch (_: Exception) {
                    pendingChooser = null
                    false
                }
            }
        }
        root.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        rd = RootDisplays(this, root)
        setContentView(root)
        installKeyboardInsets()
        registerPackageReceiver()
        NovaNotificationListener.onUpdate = { runJs("window.__notifs&&window.__notifs()") }
        NovaAccessibilityService.onVolumeChanged = { pct -> runJs("window.__volOsd&&window.__volOsd($pct)") }
        NovaAccessibilityService.onShadeBlocked = { runJs("window.openNotifCenter&&window.openNotifCenter()") }
        web.loadUrl("file:///android_asset/index.html")
        web.requestFocus()
    }

    /**
     * Tam ekran (sistem çubukları gizli) modda adjustResize çalışmaz; klavye açılınca
     * metin kutuları örtülmesin diye klavye yüksekliği kadar alt boşluk bırakılır.
     */
    @Suppress("DEPRECATION")
    private fun imeBottom(insets: WindowInsets): Int =
        if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.ime()).bottom
        else insets.systemWindowInsetBottom

    private fun installKeyboardInsets() {
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bottom = imeBottom(insets)
            // Gezinme çubuğu geçici olarak görününce (kaydırma) düzen sıçramasın: yalnızca klavye sayılır.
            val kb = if (bottom > v.height / 6) bottom else 0
            if (kb != imeHeight) {
                imeHeight = kb
                v.setPadding(0, 0, 0, kb)
            }
            insets
        }
        root.requestApplyInsets()
    }

    private fun registerPackageReceiver() {
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                runJs("window.__apps&&window.__refreshApps&&window.__refreshApps()")
            }
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_EXPORTED) else registerReceiver(r, f)
            pkgReceiver = r
        } catch (_: Exception) {
        }
    }

    private fun immersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    override fun onStart() {
        super.onStart()
        if (::sys.isInitialized) sys.start()
        if (::web.isInitialized) {
            web.onResume()
            browser.resumeAll()
        }
    }

    override fun onResume() {
        super.onResume()
        // İzin ekranından, kaldırma penceresinden vb. dönüşte arayüz verileri tazelensin.
        runJs("window.__resume&&window.__resume()")
    }

    /** Ekran tamamen kapalıyken/arka plandayken sayfa zamanlayıcıları durur (pil tasarrufu). */
    override fun onStop() {
        if (::web.isInitialized) {
            browser.pauseAll()
            web.onPause()
        }
        if (::sys.isInitialized) sys.stop()
        super.onStop()
    }

    override fun onDestroy() {
        NovaNotificationListener.onUpdate = null
        NovaAccessibilityService.onVolumeChanged = null
        NovaAccessibilityService.onShadeBlocked = null
        destroyed = true
        pendingChooser?.onReceiveValue(null)
        pendingChooser = null
        pendingBrowserChooser?.onReceiveValue(null)
        pendingBrowserChooser = null
        pkgReceiver?.let {
            try {
                unregisterReceiver(it)
            } catch (_: Exception) {
            }
        }
        pkgReceiver = null
        if (::rd.isInitialized) rd.closeAll()
        if (::browser.isInitialized) browser.destroyAll()
        if (::sys.isInitialized) sys.destroy()
        if (::web.isInitialized) {
            root.removeAllViews()
            web.destroy()
        }
        super.onDestroy()
    }

    /** Ana ekran tuşuna tekrar basılınca masaüstüne dön. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == "com.novadesk.launcher.ACTION_POWER_MENU" || intent.getStringExtra("open_panel") == "power") {
            runJs("window.__openPowerMenu && window.__openPowerMenu()")
            return
        }
        if (intent.action == "com.novadesk.launcher.ACTION_QUICK_PANEL" || intent.getStringExtra("open_panel") == "quick") {
            runJs("window.openQuickPanel && window.openQuickPanel()")
            return
        }
        if (intent.action == "com.novadesk.launcher.ACTION_NOTIF_CENTER" || intent.getStringExtra("open_panel") == "notif") {
            runJs("window.openNotifCenter && window.openNotifCenter()")
            return
        }
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            if (::browser.isInitialized) browser.exitCustomView()
            runJs("window.goHome && window.goHome()")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_CHOOSER || requestCode == REQ_BROWSER_CHOOSER) {
            // Çoklu seçim clipData ile gelir; parseResult yalnızca tek dosyayı okur.
            val clip = if (resultCode == RESULT_OK) data?.clipData else null
            val uris = if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
                else WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            if (requestCode == REQ_CHOOSER) {
                pendingChooser?.onReceiveValue(uris)
                pendingChooser = null
            } else {
                pendingBrowserChooser?.onReceiveValue(uris)
                pendingBrowserChooser = null
            }
        } else {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        runJs("window.__resume&&window.__resume()")
    }

    private fun isFullWindowsMode(): Boolean =
        getSharedPreferences("novadesk_sys", Context.MODE_PRIVATE).getBoolean("full_win", true)

    private fun handleVolumeKey(keyCode: Int): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val dir = if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP) {
            android.media.AudioManager.ADJUST_RAISE
        } else {
            android.media.AudioManager.ADJUST_LOWER
        }
        // flags = 0 -> Android/MIUI yerel ses panelini GİZLER; sadece NovaDesk Windows OSD görünür.
        try {
            am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, dir, 0)
        } catch (_: SecurityException) {
            // Rahatsız Etmeyin açıkken bazı cihazlarda SecurityException atabilir.
        }
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        val pct = if (max == 0) 0 else am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100 / max
        runJs("window.__volOsd&&window.__volOsd($pct)")
        return true
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (isFullWindowsMode()) return handleVolumeKey(keyCode)
            val ret = super.onKeyDown(keyCode, event)
            val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            val pct = if (max == 0) 0 else am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100 / max
            runJs("window.__volOsd&&window.__volOsd($pct)")
            return ret
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if ((keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) &&
            isFullWindowsMode()
        ) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    /** Geri tuşu launcher'ı kapatmaz; arayüze Esc olarak iletilir (menü kapat / üst klasör / pencere kapat). */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (::browser.isInitialized && browser.hasCustomView()) {
            browser.exitCustomView()
            return
        }
        if (::rd.isInitialized && rd.back()) return
        runJs("document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',bubbles:true}))")
    }
}
