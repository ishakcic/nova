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

/** su ile komut çalıştırır; (başarılı mı, çıktı) döner. Arka plan iş parçacığında çağrılmalı. */
internal fun suRun(cmd: String): Pair<Boolean, String> = try {
    val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
    val out = StringBuilder()
    val reader = thread { runCatching { out.append(p.inputStream.bufferedReader().readText()) } }
    reader.join(30_000) // root izin penceresine cevap vermek için süre tanınır
    if (reader.isAlive) {
        p.destroy()
        false to ""
    } else {
        (p.waitFor() == 0) to out.toString()
    }
} catch (e: Exception) {
    false to ""
}

/**
 * Root ile uygulamaları NovaDesk penceresinin İÇİNDE çalıştırır.
 * Her pencere için gizli bir sanal ekran açılır, uygulama o ekranda başlatılır, görüntüsü pencerenin
 * üstüne oturan bir TextureView'a çizilir. Dokunmalar root yetkili küçük bir yardımcı süreçle (InputServer)
 * sanal ekrana enjekte edilir.
 */
class RootDisplays(private val act: MainActivity, private val root: FrameLayout) {

    private class Session(val pkg: String, val tv: TextureView) {
        var vd: VirtualDisplay? = null
        var w = 0
        var h = 0
    }

    private val sessions = HashMap<String, Session>()
    private var topPkg: String? = null
    private var inputProc: Process? = null
    private val sender = Executors.newSingleThreadExecutor()

    private val dpi get() = act.resources.displayMetrics.densityDpi

    private fun result(pkg: String, mode: String) =
        act.runJs("window.__rwres&&window.__rwres(" + org.json.JSONObject.quote(pkg) + ",'" + mode + "')")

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
                    val vd = dm.createVirtualDisplay("nova-$pkg", s.w, s.h, dpi, Surface(st), flags)
                    s.vd = vd
                    val id = vd.display.displayId
                    startInput()
                    thread {
                        val r = suRun("am start --display $id -a android.intent.action.MAIN -f 0x10000000 -n '$comp'")
                        result(pkg, if (!r.first) "noroot" else if (r.second.contains("Error")) "fail" else "win")
                    }
                } catch (e: Exception) {
                    result(pkg, "fail")
                }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, sw: Int, sh: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }
        root.addView(s.tv, FrameLayout.LayoutParams(s.w, s.h).also {
            it.leftMargin = x
            it.topMargin = y
        })
        topPkg = pkg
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
            s.vd?.resize(nw, nh, dpi)
        }
    }

    fun show(pkg: String, visible: Boolean) {
        val s = sessions[pkg] ?: return
        s.tv.visibility = if (visible) android.view.View.VISIBLE else android.view.View.INVISIBLE
        if (visible) topPkg = pkg else if (topPkg == pkg) topPkg = null
    }

    fun close(pkg: String) {
        val s = sessions.remove(pkg) ?: return
        if (topPkg == pkg) topPkg = null
        destroy(s)
        thread { suRun("am force-stop '$pkg'") }
    }

    fun closeAll() {
        sessions.values.toList().forEach { destroy(it) }
        sessions.clear()
        inputProc?.destroy()
        inputProc = null
    }

    private fun destroy(s: Session) {
        s.vd?.release()
        s.vd = null
        root.removeView(s.tv)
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
        if (inputProc?.isAlive == true) return
        try {
            val p = ProcessBuilder("su").redirectErrorStream(true).start()
            inputProc = p
            thread { runCatching { p.inputStream.readBytes() } } // çıktıyı boşalt
            val apk = act.applicationInfo.sourceDir
            p.outputStream.write(
                "CLASSPATH='$apk' exec app_process /system/bin com.novadesk.launcher.InputServer\n".toByteArray()
            )
            p.outputStream.flush()
        } catch (_: Exception) {
            inputProc = null
        }
    }

    private fun send(line: String) {
        val p = inputProc ?: return
        sender.execute {
            try {
                p.outputStream.write((line + "\n").toByteArray())
                p.outputStream.flush()
            } catch (_: Exception) {
            }
        }
    }
}

/**
 * Root yetkisiyle `app_process` ile çalışan yardımcı. Standart girdiden satır okur ve sanal ekrana
 * dokunma / tuş olayı enjekte eder (scrcpy ile aynı yöntem). Satırlar:
 *   M <action> <n> (<id> <x> <y>)*n <displayId>
 *   K <0=bas|1=bırak> <keycode> <displayId>
 */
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
