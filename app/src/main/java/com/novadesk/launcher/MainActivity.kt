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
    }

    private lateinit var web: WebView
    private lateinit var root: FrameLayout
    lateinit var browser: BrowserHost
    lateinit var sys: SystemControl
    lateinit var rd: RootDisplays
    var pendingChooser: ValueCallback<Array<Uri>>? = null
    private var pkgReceiver: BroadcastReceiver? = null
    private var imeHeight = 0

    /** Ana arayüze JavaScript çalıştırır (tarayıcı olayları, Ana ekran tuşu vb.). */
    fun runJs(code: String) {
        if (::web.isInitialized) web.post { web.evaluateJavascript(code, null) }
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

            /** WebView işlemi bellek yetersizliğinden öldürülürse uygulama çökmesin, arayüz yeniden kurulsun. */
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                runOnUiThread { recreate() }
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
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            if (::browser.isInitialized) browser.exitCustomView()
            runJs("window.goHome && window.goHome()")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == REQ_CHOOSER) {
            // Çoklu seçim clipData ile gelir; parseResult yalnızca tek dosyayı okur.
            val clip = if (resultCode == RESULT_OK) data?.clipData else null
            pendingChooser?.onReceiveValue(
                if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
                else WebChromeClient.FileChooserParams.parseResult(resultCode, data)
            )
            pendingChooser = null
        } else {
            @Suppress("DEPRECATION")
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        runJs("window.__resume&&window.__resume()")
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
