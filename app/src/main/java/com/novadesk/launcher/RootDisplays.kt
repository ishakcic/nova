package com.novadesk.launcher

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Kalıcı root kabuğu: `su` bir kez açılır, komutlar aynı kabuğa yazılır. Her komut için yeni su başlatmaya
 * göre çok daha hızlıdır. Komutlar sırayla çalışır; çıktı ve çıkış kodu bir işaret satırıyla ayrılır.
 */
internal class RootShell {
    private var proc: Process? = null
    private var out: java.io.OutputStream? = null
    private var lines = java.util.concurrent.LinkedBlockingQueue<String>()

    private fun ensure(): Boolean {
        if (proc?.isAlive == true) return true
        return try {
            val q = java.util.concurrent.LinkedBlockingQueue<String>()
            val p = ProcessBuilder("su").redirectErrorStream(true).start()
            proc = p
            out = p.outputStream
            lines = q
            thread {
                try {
                    p.inputStream.bufferedReader().forEachLine { q.put(it) }
                } catch (_: Exception) {
                }
                q.put(EOF)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun reset() {
        runCatching { out?.close() }
        out = null
        runCatching { proc?.inputStream?.close() }
        runCatching { proc?.errorStream?.close() }
        runCatching { proc?.destroy() }
        proc = null
    }

    @Synchronized
    fun run(cmd: String): Pair<Boolean, String> {
        if (!ensure()) return false to ""
        val mark = "NOVA_DONE_" + System.nanoTime() + "_"
        try {
            out!!.write("( $cmd ) 2>&1; echo \"$mark\$?\"\n".toByteArray())
            out!!.flush()
        } catch (e: Exception) {
            reset()
            return false to ""
        }
        val sb = StringBuilder()
        while (true) {
            // İlk çalıştırmada root izin penceresine cevap vermek için süre tanınır.
            val line = lines.poll(30, java.util.concurrent.TimeUnit.SECONDS)
            if (line == null || line == EOF) {
                reset()
                return false to sb.toString()
            }
            if (line.startsWith(mark)) return (line.substring(mark.length) == "0") to sb.toString()
            sb.append(line).append('\n')
        }
    }

    private companion object {
        const val EOF = "\u0000EOF"
    }
}

private val rootMain = RootShell()
private val rootSlow = RootShell()

/** Hızlı komutlar (başlatma, kapatma). Arka plan iş parçacığında çağrılmalı. */
internal fun suRun(cmd: String): Pair<Boolean, String> = rootMain.run(cmd)

/** Yavaş komutlar (dumpsys): ana kabuğu bekletmesin diye ayrı kabukta çalışır. */
internal fun suRunSlow(cmd: String): Pair<Boolean, String> = rootSlow.run(cmd)

/**
 * Root ile uygulamaları NovaDesk penceresinin İÇİNDE çalıştırır.
 * Her pencere için gizli bir sanal ekran açılır, uygulama o ekranda başlatılır, görüntüsü pencerenin
 * üstüne oturan bir TextureView'a çizilir. Dokunmalar root yetkili küçük bir yardımcı süreçle (InputServer)
 * sanal ekrana enjekte edilir.
 */
class RootDisplays(private val act: MainActivity, private val root: FrameLayout) {

    private class Session(val pkg: String, val tv: TextureView) {
        var kb: android.widget.TextView? = null
        var vd: VirtualDisplay? = null
        var surface: Surface? = null
        var w = 0
        var h = 0
    }

    private val sessions = HashMap<String, Session>()
    private var topPkg: String? = null
    @Volatile
    private var inputProc: Process? = null
    private val inputLock = Any()
    private val sender = Executors.newSingleThreadExecutor()
    private val safePkgRe = Regex("^[A-Za-z0-9._]+$")
    private val safeCompRe = Regex("^[A-Za-z0-9._$/]+$")

    private fun shQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private val baseDpi get() = act.resources.displayMetrics.densityDpi

    /** Pencere boyutuna göre ölçeklenmiş sanal ekran DPI'si (küçük pencerede uygulamalar sıkışmasın). */
    private fun dpiFor(w: Int, h: Int): Int {
        val dm = act.resources.displayMetrics
        val minWin = minOf(w, h).coerceAtLeast(1)
        val minScreen = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
        val ratio = (minWin.toFloat() / minScreen.toFloat()).coerceIn(0.45f, 1.0f)
        return (baseDpi * ratio).toInt().coerceIn(140, baseDpi)
    }

    private fun result(pkg: String, mode: String) {
        DiagLog.log("RootDisplay", "$pkg -> $mode")
        act.runJs("window.__rwres&&window.__rwres(" + org.json.JSONObject.quote(pkg) + "," + org.json.JSONObject.quote(mode) + ")")
    }

    fun open(pkg: String, comp: String, x: Int, y: Int, w: Int, h: Int) {
        sessions.remove(pkg)?.let { destroy(it) }
        val s = Session(pkg, TextureView(act))
        s.w = w.coerceAtLeast(64)
        s.h = h.coerceAtLeast(64)
        sessions[pkg] = s
        s.tv.isOpaque = true
        s.tv.setOnTouchListener { v, e ->
            sendTouch(s, v, e)
            true
        }
        s.tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, sw: Int, sh: Int) {
                if (s.vd != null) return
                try {
                    st.setDefaultBufferSize(s.w, s.h)
                    val dm = act.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
                    val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                    val sf = Surface(st)
                    val vd = dm.createVirtualDisplay("nova-$pkg", s.w, s.h, dpiFor(s.w, s.h), sf, flags)
                    s.surface = sf
                    s.vd = vd
                    val id = vd.display.displayId
                    startInput()
                    thread { launchOn(pkg, comp, id) }
                } catch (e: Exception) {
                    result(pkg, "fail")
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, sw: Int, sh: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                // Aktivite yeniden oluşturulurken VirtualDisplay ve Surface sızıntısını önle.
                s.vd?.release()
                s.vd = null
                s.surface?.release()
                s.surface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        root.addView(s.tv, FrameLayout.LayoutParams(s.w, s.h).also {
            it.leftMargin = x
            it.topMargin = y
        })
        addKeyboardButton(s, x, y)
        topPkg = pkg
    }

    /** Root kabuğunu ve dokunma yardımcısını önceden hazırlar: ilk uygulama bekletmeden açılır. */
    fun warm() {
        startInput()
        thread { suRun("true") }
    }

    /**
     * Önce uygulamayı kapatmadan, "yeni görev" bayraklarıyla doğrudan sanal ekranda başlatır (uygulama sıcak
     * kalır, çok daha hızlı). Pencere hemen gösterilir; uygulamanın gerçekten sanal ekranda olup olmadığı
     * arka planda doğrulanır. Tam ekrana kaçmışsa yalnızca o zaman kapatıp yeniden başlatılır.
     */
    private fun launchOn(pkg: String, comp: String, id: Int) {
        if (!safePkgRe.matches(pkg) || !safeCompRe.matches(comp)) {
            result(pkg, "fail")
            return
        }
        val base = "am start --display $id -a android.intent.action.MAIN -n ${shQuote(comp)} -f "
        val r = suRun(base + "0x18000000") // NEW_TASK | MULTIPLE_TASK
        if (!r.first) {
            result(pkg, "noroot")
            return
        }
        if (r.second.contains("Error")) {
            result(pkg, "fail")
            return
        }
        // Uygulama görevinin gerçekten sanal ekranda olduğunu doğrula. Belirsiz dumpsys
        // çıktısını başarı sayma; ancak uygulamanın açıkça başka ekrana kaçtığı görülürse
        // ikinci, temiz görev denemesini yap. Kullanıcının mevcut uygulama durumunu korumak
        // için force-stop kullanma.
        Thread.sleep(1100)
        when (onDisplay(pkg, id)) {
            true -> result(pkg, "win")
            false -> {
                val retry = suRun(base + "0x10008000") // NEW_TASK | CLEAR_TASK
                if (!retry.first || retry.second.contains("Error")) {
                    result(pkg, "rfull")
                    return
                }
                Thread.sleep(1400)
                if (onDisplay(pkg, id) == true) {
                    result(pkg, "win")
                } else {
                    suRun("am start -n ${shQuote("${act.packageName}/${act.javaClass.name}")} -f 0x10000000")
                    result(pkg, "rfull")
                }
            }
            null -> {
                // dumpsys bazı OEM'lerde görev bilgisini gizler. İlk kare gelmiş olabileceği
                // için pencereyi açık bırak, fakat doğrulanmamış başarı bildirme.
                result(pkg, "try")
            }
        }
    }

    /** Uygulama sanal ekranda mı? Bulunamazsa ya da çıktı anlaşılmazsa null (sorun yok say). */
    private fun onDisplay(pkg: String, id: Int): Boolean? {
        if (!safePkgRe.matches(pkg)) return null
        val out = suRunSlow("dumpsys activity activities | grep -E 'Display #|${pkg.replace(".", "\\.")}/'").second
        var cur = -1
        var seen = false
        val re = Regex("Display #(\\d+)")
        for (line in out.lineSequence()) {
            val m = re.find(line)
            if (m != null) cur = m.groupValues[1].toInt()
            if (cur >= 0 && line.contains("$pkg/")) {
                seen = true
                if (cur == id) return true
            }
        }
        return if (seen) false else null
    }

    // ------------------------------------------------------------ klavye

    /** Pencerenin köşesindeki ⌨ düğmesi: Android klavyesini açar, yazılanları uygulamaya iletir. */
    private fun addKeyboardButton(s: Session, x: Int, y: Int) {
        val d = act.resources.displayMetrics.density
        val sz = (40 * d).toInt()
        val b = android.widget.TextView(act)
        b.text = "⌨"
        b.textSize = 18f
        b.gravity = android.view.Gravity.CENTER
        b.setTextColor(android.graphics.Color.WHITE)
        b.background = android.graphics.drawable.GradientDrawable().also {
            it.shape = android.graphics.drawable.GradientDrawable.OVAL
            it.setColor(0xAA202030.toInt())
        }
        val kv = KeyView(act) { send(it) }
        s.kb = b
        b.setOnClickListener {
            val id = s.vd?.display?.displayId ?: return@setOnClickListener
            kv.display = id
            kv.requestFocus()
            (act.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                .showSoftInput(kv, 0)
        }
        root.addView(kv, FrameLayout.LayoutParams(1, 1))
        root.addView(b, FrameLayout.LayoutParams(sz, sz).also {
            it.leftMargin = x + s.w - sz - (8 * d).toInt()
            it.topMargin = y + s.h - sz - (8 * d).toInt()
        })
        b.tag = kv
    }

    private fun placeKeyboardButton(s: Session, x: Int, y: Int) {
        val b = s.kb ?: return
        val d = act.resources.displayMetrics.density
        val sz = (40 * d).toInt()
        b.layoutParams = FrameLayout.LayoutParams(sz, sz).also {
            it.leftMargin = x + s.w - sz - (8 * d).toInt()
            it.topMargin = y + s.h - sz - (8 * d).toInt()
        }
    }

    fun move(pkg: String, x: Int, y: Int, w: Int, h: Int) {
        val s = sessions[pkg] ?: return
        val nw = w.coerceAtLeast(64)
        val nh = h.coerceAtLeast(64)
        s.tv.layoutParams = FrameLayout.LayoutParams(nw, nh).also {
            it.leftMargin = x
            it.topMargin = y
        }
        if (nw != s.w || nh != s.h) {
            s.w = nw
            s.h = nh
            s.tv.surfaceTexture?.setDefaultBufferSize(nw, nh)
            s.vd?.resize(nw, nh, dpiFor(nw, nh))
        }
        placeKeyboardButton(s, x, y)
    }

    fun show(pkg: String, visible: Boolean) {
        val s = sessions[pkg] ?: return
        s.tv.visibility = if (visible) android.view.View.VISIBLE else android.view.View.INVISIBLE
        s.kb?.visibility = s.tv.visibility
        if (visible) topPkg = pkg else if (topPkg == pkg) topPkg = null
    }

    fun close(pkg: String) {
        val s = sessions.remove(pkg) ?: return
        if (topPkg == pkg) topPkg = null
        destroy(s)
        if (safePkgRe.matches(pkg)) thread { suRun("am force-stop ${shQuote(pkg)}") }
    }

    fun closeAll() {
        sessions.values.toList().forEach { destroy(it) }
        sessions.clear()
        synchronized(inputLock) {
            inputProc?.destroy()
            inputProc = null
        }
        sender.shutdownNow()
    }

    private fun destroy(s: Session) {
        s.vd?.release()
        s.vd = null
        s.surface?.release()
        s.surface = null
        root.removeView(s.tv)
        (s.kb?.tag as? android.view.View)?.let { root.removeView(it) }
        s.kb?.let { root.removeView(it) }
    }

    /** Android Geri tuşunu öndeki uygulamaya iletir; iletildiyse true. */
    fun back(): Boolean {
        val s = sessions[topPkg ?: return false] ?: return false
        if (s.tv.visibility != android.view.View.VISIBLE) return false
        val id = s.vd?.display?.displayId ?: return false
        send("K 0 4 $id") // KEYCODE_BACK (4): önce basma
        send("K 1 4 $id") // sonra bırakma
        return true
    }

    // ------------------------------------------------------------ dokunma

    private fun sendTouch(s: Session, v: android.view.View, e: MotionEvent) {
        val id = s.vd?.display?.displayId ?: return
        val sx = s.w.toFloat() / v.width.coerceAtLeast(1)
        val sy = s.h.toFloat() / v.height.coerceAtLeast(1)
        val sb = StringBuilder("M ").append(e.action).append(' ').append(e.pointerCount)
        for (i in 0 until e.pointerCount) {
            sb.append(' ').append(e.getPointerId(i))
                .append(' ').append(e.getX(i) * sx)
                .append(' ').append(e.getY(i) * sy)
        }
        sb.append(' ').append(id)
        send(sb.toString())
    }

    private fun startInput() {
        synchronized(inputLock) {
            if (inputProc?.isAlive == true) return
            try {
                val p = ProcessBuilder("su").redirectErrorStream(true).start()
                inputProc = p
                thread { runCatching { p.inputStream.readBytes() } } // çıktıyı boşalt
                val apk = act.applicationInfo.sourceDir
                p.outputStream.write(
                    "CLASSPATH=${shQuote(apk)} exec app_process /system/bin com.novadesk.launcher.InputServer\n".toByteArray()
                )
                p.outputStream.flush()
            } catch (_: Exception) {
                inputProc = null
            }
        }
    }

    private fun send(line: String) {
        if (sender.isShutdown) return
        try {
            sender.execute {
                val p = synchronized(inputLock) {
                    if (inputProc?.isAlive != true) startInput()
                    inputProc
                } ?: return@execute
                try {
                    p.outputStream.write((line + "\n").toByteArray())
                    p.outputStream.flush()
                } catch (_: Exception) {
                    synchronized(inputLock) { if (inputProc === p) inputProc = null }
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
        }
    }
}

/**
 * Root yetkisiyle `app_process` ile çalışan yardımcı. Standart girdiden satır okur ve sanal ekrana
 * dokunma / tuş olayı enjekte eder (scrcpy ile aynı yöntem). Satırlar:
 *   M <action> <n> (<id> <x> <y>)*n <displayId>
 *   K <0=bas|1=bırak> <keycode> <displayId>
 *   T <displayId> <base64 metin>
 */
/** Görünmez giriş görünümü: Android klavyesinin yazdıklarını InputServer satırlarına çevirir. */
internal class KeyView(ctx: Context, private val out: (String) -> Unit) : android.view.View(ctx) {
    var display = 0

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor() = true

    private fun key(code: Int) {
        out("K 0 $code $display")
        out("K 1 $code $display")
    }

    override fun onCreateInputConnection(attrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection {
        attrs.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        attrs.imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN or
            android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        return object : android.view.inputmethod.BaseInputConnection(this, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (!text.isNullOrEmpty()) out("T $display " + android.util.Base64.encodeToString(text.toString().toByteArray(), android.util.Base64.NO_WRAP))
                return true
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                // Öneri aşamasında commitText'e yönlendirmek Gboard/Samsung klavyelerde
                // kelimenin her harfte tekrar yazılmasına yol açar; son metin commitText ile gelir.
                return true
            }

            override fun deleteSurroundingText(before: Int, after: Int): Boolean {
                if (before > 0) repeat(before.coerceAtMost(64)) { key(67) } // KEYCODE_DEL
                if (after > 0) repeat(after.coerceAtMost(64)) { key(112) } // KEYCODE_FORWARD_DEL
                return true
            }

            override fun performEditorAction(actionCode: Int): Boolean {
                key(66) // KEYCODE_ENTER
                return true
            }

            override fun sendKeyEvent(event: android.view.KeyEvent): Boolean {
                if (event.action == android.view.KeyEvent.ACTION_DOWN) key(event.keyCode)
                return true
            }
        }
    }
}

object InputServer {
    @JvmStatic
    fun main(args: Array<String>) {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java).invoke(null, "input") as android.os.IBinder
        val im = Class.forName("android.hardware.input.IInputManager\$Stub")
            .getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
        val inject = Class.forName("android.hardware.input.IInputManager")
            .getMethod("injectInputEvent", android.view.InputEvent::class.java, Int::class.javaPrimitiveType)
        val setDisplay = android.view.InputEvent::class.java
            .getMethod("setDisplayId", Int::class.javaPrimitiveType)

        var downTime = 0L
        System.`in`.bufferedReader().forEachLine { line ->
            try {
                val t = line.trim().split(' ')
                val now = android.os.SystemClock.uptimeMillis()
                if (t[0] == "M") {
                    val action = t[1].toInt()
                    val n = t[2].toInt()
                    val props = Array(n) { i ->
                        android.view.MotionEvent.PointerProperties().also {
                            it.id = t[3 + i * 3].toInt()
                            it.toolType = android.view.MotionEvent.TOOL_TYPE_FINGER
                        }
                    }
                    val coords = Array(n) { i ->
                        android.view.MotionEvent.PointerCoords().also {
                            it.x = t[4 + i * 3].toFloat()
                            it.y = t[5 + i * 3].toFloat()
                            it.pressure = 1f
                            it.size = 1f
                        }
                    }
                    if (action and 0xff == android.view.MotionEvent.ACTION_DOWN) downTime = now
                    val ev = android.view.MotionEvent.obtain(
                        downTime, now, action, n, props, coords, 0, 0, 1f, 1f, 0, 0,
                        android.view.InputDevice.SOURCE_TOUCHSCREEN, 0
                    )
                    setDisplay.invoke(ev, t[3 + n * 3].toInt())
                    inject.invoke(im, ev, 0)
                    ev.recycle()
                } else if (t[0] == "T") {
                    val text = String(android.util.Base64.decode(t[2], android.util.Base64.NO_WRAP))
                    val kcm = android.view.KeyCharacterMap.load(android.view.KeyCharacterMap.VIRTUAL_KEYBOARD)
                    val evs = kcm.getEvents(text.toCharArray())
                    if (evs != null) {
                        for (e in evs) {
                            setDisplay.invoke(e, t[1].toInt())
                            inject.invoke(im, e, 0)
                        }
                    } else {
                        // Türkçe harfler gibi klavye haritasında olmayan karakterler: toplu karakter olayı
                        val e = android.view.KeyEvent(now, text, t[1].toInt(), 0)
                        setDisplay.invoke(e, t[1].toInt())
                        inject.invoke(im, e, 0)
                    }
                } else if (t[0] == "K") {
                    val ev = android.view.KeyEvent(
                        now, now,
                        if (t[1] == "0") android.view.KeyEvent.ACTION_DOWN else android.view.KeyEvent.ACTION_UP,
                        t[2].toInt(), 0, 0, -1, 0, 0, android.view.InputDevice.SOURCE_KEYBOARD
                    )
                    setDisplay.invoke(ev, t[3].toInt())
                    inject.invoke(im, ev, 0)
                }
            } catch (e: Throwable) {
                // bozuk satır ya da enjeksiyon hatası: sonraki olaya geç
            }
        }
    }
}
