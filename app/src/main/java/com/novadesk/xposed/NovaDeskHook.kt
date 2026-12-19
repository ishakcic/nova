package com.novadesk.xposed

import android.app.AndroidAppHelper
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

/**
 * NovaDesk Tam Windows Modu — Bootloop-güvenli LSPosed modülü (v1.1.0).
 *
 * - Yalnızca com.android.systemui içinde çalışır.
 * - NovaDesk v2.5.0 ile Settings.Global bayrakları üzerinden CANLI haberleşir (yeniden başlatma gerekmez):
 *     novadesk_full_win        (Ana şalter: ses paneli + heads-up)
 *     novadesk_hide_statusbar  (Üst durum çubuğu — ContentObserver ile anlık aç/kapa)
 *     novadesk_block_shade     (Bildirim çekmecesi / HyperOS Kontrol Merkezi yönlendirme)
 *     novadesk_redirect_power  (Güç menüsü yönlendirme)
 */
class NovaDeskHook : IXposedHookLoadPackage {

    companion object {
        private const val TARGET_PKG = "com.android.systemui"
        private const val NOVA_PKG = "com.novadesk.launcher"
        private const val ACTION_POWER_MENU = "com.novadesk.launcher.ACTION_POWER_MENU"
        private const val ACTION_NOTIF_CENTER = "com.novadesk.launcher.ACTION_NOTIF_CENTER"
        private const val ACTION_QUICK_PANEL = "com.novadesk.launcher.ACTION_QUICK_PANEL"

        private const val KEY_FULL_WIN = "novadesk_full_win"
        private const val KEY_HIDE_SB = "novadesk_hide_statusbar"
        private const val KEY_BLOCK_SHADE = "novadesk_block_shade"
        private const val KEY_REDIRECT_POWER = "novadesk_redirect_power"
        private const val TAG = "[NovaDesk-Xposed] "
    }

    private val statusBarViews = CopyOnWriteArrayList<WeakReference<View>>()
    @Volatile private var observerRegistered = false
    @Volatile private var lastRedirectAt = 0L
    private var hookedCount = 0

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PKG) return
        val cl = lpparam.classLoader
        hookedCount = 0
        log("v1.1.0 yükleniyor (com.android.systemui)…")

        hookVolumeDialog(cl)
        hookHeadsUp(cl)
        hookShadeAndControlCenter(cl)
        hookPowerMenu(cl)
        hookStatusBarVisibility(cl)

        log("Kurulum tamamlandı: $hookedCount hook etkin.")
    }

    private fun appContext(fallback: Context? = null): Context? {
        if (fallback != null) return fallback
        return try {
            AndroidAppHelper.currentApplication()
        } catch (_: Throwable) {
            null
        }
    }

    private fun flagEnabled(key: String, fallbackCtx: Context? = null): Boolean {
        val ctx = appContext(fallbackCtx) ?: return false
        return try {
            Settings.Global.getInt(ctx.contentResolver, key, 0) == 1
        } catch (_: Throwable) {
            false
        }
    }

    private fun launchNovaAction(action: String, fallbackCtx: Context? = null): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastRedirectAt < 450L) return true
        lastRedirectAt = now
        val ctx = appContext(fallbackCtx) ?: return false
        return try {
            val i = Intent(action).apply {
                setClassName(NOVA_PKG, "$NOVA_PKG.MainActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            ctx.startActivity(i)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun hookAllByName(cl: ClassLoader, className: String, methodName: String, hook: XC_MethodHook) {
        try {
            val cls = XposedHelpers.findClassIfExists(className, cl) ?: return
            val count = XposedBridge.hookAllMethods(cls, methodName, hook).size
            if (count > 0) {
                hookedCount += count
                log("Hooked $className#$methodName ($count)")
            }
        } catch (t: Throwable) {
            log("Atlandı $className#$methodName: ${t.javaClass.simpleName}")
        }
    }

    /** 1) Android / HyperOS / MIUI yerel ses panelini bastır. */
    private fun hookVolumeDialog(cl: ClassLoader) {
        val suppress = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (flagEnabled(KEY_FULL_WIN)) param.result = null
            }
        }
        val targets = listOf(
            "com.android.systemui.volume.VolumeDialogImpl" to listOf("showH", "onShowRequested"),
            "com.android.systemui.miui.volume.MiuiVolumeDialogImpl" to listOf("showH", "onShowRequested"),
            "miui.systemui.volume.MiuiVolumeDialogImpl" to listOf("showH", "onShowRequested")
        )
        for ((cls, methods) in targets) {
            for (m in methods) hookAllByName(cl, cls, m, suppress)
        }
    }

    /** 2) Heads-up bildirim baloncuklarını bastır. */
    private fun hookHeadsUp(cl: ClassLoader) {
        val suppress = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (flagEnabled(KEY_FULL_WIN)) param.result = null
            }
        }
        for (cls in listOf(
            "com.android.systemui.statusbar.policy.BaseHeadsUpManager",
            "com.android.systemui.statusbar.policy.HeadsUpManager",
            "com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl"
        )) {
            hookAllByName(cl, cls, "showNotification", suppress)
        }
    }

    /** 3) Üstten çekilen bildirim çekmecesi / HyperOS Kontrol Merkezi'ni NovaDesk'e yönlendir. */
    private fun hookShadeAndControlCenter(cl: ClassLoader) {
        val toNotif = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (flagEnabled(KEY_FULL_WIN) && flagEnabled(KEY_BLOCK_SHADE)) {
                    if (launchNovaAction(ACTION_NOTIF_CENTER)) param.result = null
                }
            }
        }
        val toQuick = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (flagEnabled(KEY_FULL_WIN) && flagEnabled(KEY_BLOCK_SHADE)) {
                    if (launchNovaAction(ACTION_QUICK_PANEL)) param.result = null
                }
            }
        }

        // AOSP / Android 12–16
        hookAllByName(cl, "com.android.systemui.shade.ShadeControllerImpl", "animateExpandNotificationsPanel", toNotif)
        hookAllByName(cl, "com.android.systemui.shade.ShadeControllerImpl", "animateExpandQsPanel", toQuick)
        hookAllByName(cl, "com.android.systemui.statusbar.phone.CentralSurfacesImpl", "animateExpandNotificationsPanel", toNotif)
        hookAllByName(cl, "com.android.systemui.statusbar.phone.CentralSurfacesImpl", "animateExpandSettingsPanel", toQuick)

        // HyperOS / MIUI Kontrol Merkezi
        hookAllByName(cl, "com.android.systemui.controlcenter.phone.ControlPanelController", "openPanel", toQuick)
        hookAllByName(cl, "miui.systemui.controlcenter.ControlCenterControllerImpl", "openPanel", toQuick)
        hookAllByName(cl, "com.android.systemui.statusbar.phone.MiuiNotificationPanelViewController", "expandToNotifications", toNotif)
    }

    /** 4) Sistem güç menüsü yerine NovaDesk Windows 11 güç menüsünü aç. */
    private fun hookPowerMenu(cl: ClassLoader) {
        val redirect = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (flagEnabled(KEY_FULL_WIN) && flagEnabled(KEY_REDIRECT_POWER)) {
                    if (launchNovaAction(ACTION_POWER_MENU)) param.result = null
                }
            }
        }
        hookAllByName(cl, "com.android.systemui.globalactions.GlobalActionsDialogLite", "showOrHideDialog", redirect)
        hookAllByName(cl, "com.android.systemui.globalactions.GlobalActionsDialog", "showOrHideDialog", redirect)
    }

    /** 5) Üst durum çubuğunu ContentObserver ile CANLI gizle / göster (yeniden başlatma gerekmez). */
    private fun hookStatusBarVisibility(cl: ClassLoader) {
        val hook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                trackStatusBarView(view)
                registerStatusBarObserver(view.context)
                applyStatusBarVisibility(view)
            }
        }
        hookAllByName(cl, "com.android.systemui.statusbar.phone.PhoneStatusBarView", "onFinishInflate", hook)
        hookAllByName(cl, "com.android.systemui.statusbar.phone.PhoneStatusBarView", "onAttachedToWindow", hook)
    }

    private fun trackStatusBarView(view: View) {
        statusBarViews.removeAll { it.get() == null }
        if (statusBarViews.none { it.get() === view }) {
            statusBarViews.add(WeakReference(view))
        }
    }

    private fun applyStatusBarVisibility(view: View) {
        val hide = flagEnabled(KEY_HIDE_SB, view.context)
        val targetVis = if (hide) View.GONE else View.VISIBLE
        if (view.visibility != targetVis) {
            view.visibility = targetVis
        }
    }

    private fun registerStatusBarObserver(ctx: Context) {
        if (observerRegistered) return
        synchronized(this) {
            if (observerRegistered) return
            try {
                val handler = Handler(Looper.getMainLooper())
                val observer = object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        statusBarViews.removeAll { it.get() == null }
                        for (ref in statusBarViews) {
                            ref.get()?.let { applyStatusBarVisibility(it) }
                        }
                    }
                }
                ctx.applicationContext.contentResolver.registerContentObserver(
                    Settings.Global.getUriFor(KEY_HIDE_SB),
                    false,
                    observer
                )
                observerRegistered = true
                log("Durum çubuğu canlı ContentObserver etkin.")
            } catch (t: Throwable) {
                log("ContentObserver hatası: ${t.javaClass.simpleName}")
            }
        }
    }

    private fun log(msg: String) {
        XposedBridge.log(TAG + msg)
    }
}
