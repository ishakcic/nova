package com.novadesk.launcher

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android'deki gerçek bildirimleri okuyup NovaDesk Windows 11 Bildirim Merkezi'ne aktarır.
 * Ayrıca tıklanan bildirimi açma ve tekil/toplu temizleme işlemlerini yürütür.
 */
class NovaNotificationListener : NotificationListenerService() {

    companion object {
        @Volatile
        var instance: NovaNotificationListener? = null
            private set

        @Volatile
        var onUpdate: (() -> Unit)? = null

        fun isEnabled(ctx: Context): Boolean = try {
            val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: ""
            val me = ComponentName(ctx, NovaNotificationListener::class.java)
            flat.split(':').any { ComponentName.unflattenFromString(it) == me }
        } catch (_: Throwable) {
            false
        }

        fun listJson(ctx: Context): String {
            val svc = instance ?: return "[]"
            val arr = JSONArray()
            val pm = ctx.packageManager
            val items = try {
                svc.activeNotifications ?: emptyArray()
            } catch (_: Throwable) {
                emptyArray()
            }
            for (sbn in items.sortedByDescending { it.postTime }.take(40)) {
                if (sbn.packageName == ctx.packageName) continue
                val n = sbn.notification ?: continue
                if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
                val ex = n.extras ?: continue
                val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
                val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
                    ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
                if (title.isEmpty() && text.isEmpty()) continue
                val appName = try {
                    val ai = pm.getApplicationInfo(sbn.packageName, 0)
                    pm.getApplicationLabel(ai).toString()
                } catch (_: PackageManager.NameNotFoundException) {
                    sbn.packageName
                }
                arr.put(
                    JSONObject()
                        .put("key", sbn.key)
                        .put("pkg", sbn.packageName)
                        .put("app", appName)
                        .put("title", title)
                        .put("text", text)
                        .put("time", sbn.postTime)
                        .put("clearable", sbn.isClearable)
                )
            }
            return arr.toString()
        }

        fun open(key: String): Boolean {
            val svc = instance ?: return false
            return try {
                val sbn = svc.activeNotifications?.firstOrNull { it.key == key } ?: return false
                val pi = sbn.notification?.contentIntent ?: return false
                pi.send()
                true
            } catch (e: Throwable) {
                DiagLog.log("Notif", "Açma hatası: ${e.message}")
                false
            }
        }

        fun clear(key: String): Boolean {
            val svc = instance ?: return false
            return try {
                if (Build.VERSION.SDK_INT >= 21) svc.cancelNotification(key)
                true
            } catch (_: Throwable) {
                false
            }
        }

        fun clearAll(): Boolean {
            val svc = instance ?: return false
            return try {
                svc.cancelAllNotifications()
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        DiagLog.log("Notif", "NotificationListener bağlandı")
        onUpdate?.invoke()
    }

    override fun onListenerDisconnected() {
        instance = null
        DiagLog.log("Notif", "NotificationListener ayrıldı")
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        onUpdate?.invoke()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        onUpdate?.invoke()
    }
}
