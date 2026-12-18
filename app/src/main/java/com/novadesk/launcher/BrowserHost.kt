package com.novadesk.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import org.json.JSONObject

/**
 * Gerçek tarayıcı sekmeleri: her sekme ayrı bir Android WebView'dir ve ana arayüzün üstüne,
 * arayüzün bildirdiği dikdörtgene yerleştirilir. Bu WebView'lere JS köprüsü VERİLMEZ.
 */
class BrowserHost(private val act: MainActivity, private val container: FrameLayout) {

    private val tabs = HashMap<Int, WebView>()
    private val prog = HashMap<Int, Int>()
    private var defaultUa: String? = null
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null

    private fun desktopUa(): String =
        (defaultUa ?: "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
            .replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)").replace(" Mobile", "")

    /** Yalnızca http/https ve about:blank açılır; javascript:, file:, content: vb. reddedilir. */
    private fun safeUrl(u: String): String? {
        val s = u.trim()
        val l = s.lowercase()
        return if (l.startsWith("http://") || l.startsWith("https://") || l == "about:blank") s else null
    }

    private fun notifyJs(id: Int, w: WebView) {
        val o = JSONObject().put("u", w.url ?: "").put("t", w.title ?: "")
            .put("b", w.canGoBack()).put("f", w.canGoForward()).put("p", prog[id] ?: 0)
        act.runJs("window.__b&&window.__b($id,$o)")
    }

    private fun errorPage(url: String, desc: String): String {
        val u = TextUtils.htmlEncode(url)
        val d = TextUtils.htmlEncode(desc)
        return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>" +
            "<style>body{font-family:sans-serif;background:#f3f3f3;color:#202020;margin:0;padding:12vh 8vw}" +
            "h1{font-weight:400;font-size:1.6rem;margin:.4em 0}p{color:#555;line-height:1.5;word-break:break-word}" +
            "button{background:#0067c0;color:#fff;border:0;border-radius:6px;padding:.7em 1.6em;font-size:1rem}" +
            ".f{font-size:3rem}</style></head><body data-u=\"$u\"><div class=f>&#9785;</div>" +
            "<h1>Bu sayfaya ulaşılamıyor</h1><p>$u</p><p>$d</p>" +
            "<button onclick=\"location.href=document.body.dataset.u\">Yeniden dene</button></body></html>"
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun open(id: Int, url: String, desktop: Boolean) {
        val first = safeUrl(url) ?: return
        act.runOnUiThread {
            val w = try {
                WebView(act)
            } catch (e: Exception) {
                Toast.makeText(act, "WebView bileşeni kullanılamıyor", Toast.LENGTH_LONG).show()
                return@runOnUiThread
            }
            w.setBackgroundColor(Color.WHITE)
            val s = w.settings
            s.javaScriptEnabled = true
            s.domStorageEnabled = true
            s.useWideViewPort = true
            s.loadWithOverviewMode = true
            s.setSupportZoom(true)
            s.builtInZoomControls = true
            s.displayZoomControls = false
            s.mediaPlaybackRequiresUserGesture = false
            s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            s.allowFileAccess = false
            s.allowContentAccess = false
            if (defaultUa == null) defaultUa = s.userAgentString
            if (desktop) s.userAgentString = desktopUa()
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)

            w.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    when (u.scheme ?: "") {
                        "http", "https", "about", "data", "blob" -> return false
                        "file", "content", "javascript" -> return true
                        "intent" -> try {
                            val i = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME)
                            i.addCategory(Intent.CATEGORY_BROWSABLE)
                            i.component = null
                            i.selector = null
                            act.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) {
                        }
                        else -> try {
                            act.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) {
                        }
                    }
                    return true
                }

                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    prog[id] = 5; notifyJs(id, view)
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    prog[id] = 100; notifyJs(id, view)
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                    notifyJs(id, view)
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (!request.isForMainFrame) return
                    val d = error.description?.toString() ?: ""
                    if (d.contains("ERR_ABORTED")) return
                    val u = request.url.toString()
                    view.loadDataWithBaseURL(u, errorPage(u, d), "text/html", "utf-8", u)
                }
            }
            w.webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, newProgress: Int) {
                    prog[id] = newProgress; notifyJs(id, view)
                }

                override fun onReceivedTitle(view: WebView, title: String?) {
                    notifyJs(id, view)
                }

                override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                    if (customView != null) {
                        callback.onCustomViewHidden()
                        return
                    }
                    view.setBackgroundColor(Color.BLACK)
                    customView = view
                    customCb = callback
                    container.addView(
                        view,
                        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    )
                }

                override fun onHideCustomView() {
                    exitCustomView()
                }

                override fun onShowFileChooser(
                    wv: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams
                ): Boolean {
                    act.pendingBrowserChooser?.onReceiveValue(null)
                    act.pendingBrowserChooser = cb
                    return try {
                        act.startActivityForResult(p.createIntent(), MainActivity.REQ_BROWSER_CHOOSER)
                        true
                    } catch (e: Exception) {
                        act.pendingBrowserChooser = null
                        false
                    }
                }
            }
            w.setDownloadListener { dl, ua, cd, mime, _ ->
                try {
                    if (Build.VERSION.SDK_INT <= 28 &&
                        act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    ) {
                        act.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 4)
                        Toast.makeText(act, "Depolama izni ver, sonra indirmeyi tekrar dene", Toast.LENGTH_LONG).show()
                    } else {
                        val r = DownloadManager.Request(Uri.parse(dl))
                        r.setMimeType(mime)
                        r.addRequestHeader("User-Agent", ua)
                        r.addRequestHeader("Cookie", CookieManager.getInstance().getCookie(dl) ?: "")
                        r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        val name = URLUtil.guessFileName(dl, cd, mime)
                        r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
                        (act.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
                        Toast.makeText(act, "İndiriliyor: $name", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(act, "İndirme başlatılamadı", Toast.LENGTH_SHORT).show()
                }
            }
            w.layoutParams = FrameLayout.LayoutParams(1, 1)
            w.visibility = View.GONE
            container.addView(w)
            tabs[id] = w
            w.loadUrl(first)
        }
    }

    fun go(id: Int, url: String) {
        val u = safeUrl(url) ?: return
        act.runOnUiThread { tabs[id]?.loadUrl(u) }
    }

    fun back(id: Int) { act.runOnUiThread { tabs[id]?.let { if (it.canGoBack()) it.goBack() } } }
    fun forward(id: Int) { act.runOnUiThread { tabs[id]?.let { if (it.canGoForward()) it.goForward() } } }
    fun reload(id: Int) { act.runOnUiThread { tabs[id]?.reload() } }

    fun close(id: Int) {
        act.runOnUiThread {
            tabs.remove(id)?.let {
                container.removeView(it)
                it.stopLoading()
                it.destroy()
            }
            prog.remove(id)
        }
    }

    fun setDesktop(id: Int, on: Boolean) {
        act.runOnUiThread {
            tabs[id]?.let {
                it.settings.userAgentString = if (on) desktopUa() else defaultUa
                it.reload()
            }
        }
    }

    /** l,t,w,h: CSS pikseli (arayüzün görünüm penceresine göre). */
    fun bounds(id: Int, l: Double, t: Double, w: Double, h: Double, vis: Boolean) {
        act.runOnUiThread {
            val v = tabs[id] ?: return@runOnUiThread
            if (!vis || w < 2 || h < 2) {
                v.visibility = View.GONE
                return@runOnUiThread
            }
            val d = act.resources.displayMetrics.density
            val lp = v.layoutParams as FrameLayout.LayoutParams
            lp.width = (w * d).toInt()
            lp.height = (h * d).toInt()
            lp.leftMargin = (l * d).toInt()
            lp.topMargin = (t * d).toInt()
            lp.gravity = Gravity.TOP or Gravity.START
            v.layoutParams = lp
            v.visibility = View.VISIBLE
        }
    }

    // ----------------------------------------------------------- yaşam döngüsü

    fun hasCustomView(): Boolean = customView != null

    /** Tam ekran videodan çık. */
    fun exitCustomView() {
        val v = customView ?: return
        container.removeView(v)
        customView = null
        customCb?.onCustomViewHidden()
        customCb = null
    }

    fun pauseAll() {
        for (w in tabs.values) w.onPause()
        CookieManager.getInstance().flush()
    }

    fun resumeAll() {
        for (w in tabs.values) w.onResume()
    }

    fun destroyAll() {
        exitCustomView()
        for (w in tabs.values) {
            container.removeView(w)
            w.destroy()
        }
        tabs.clear()
        prog.clear()
    }
}
