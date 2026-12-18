package com.novadesk.launcher

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import org.json.JSONObject

/**
 * Windows 11 Hızlı Ayarlar paneli için aktif medya oturumunu okur ve denetler.
 * NovaNotificationListener izni açıksa çalışır; ayrı bir izin gerektirmez.
 */
object MediaControl {

    private fun activeController(ctx: Context): MediaController? {
        if (!NovaNotificationListener.isEnabled(ctx)) return null
        return try {
            val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val cn = ComponentName(ctx, NovaNotificationListener::class.java)
            val list = msm.getActiveSessions(cn)
            list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
                ?: list.firstOrNull()
        } catch (_: Throwable) {
            null
        }
    }

    fun stateJson(ctx: Context): String {
        val c = activeController(ctx) ?: return "{\"active\":false}"
        return try {
            val md = c.metadata
            val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: ""
            val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: ""
            val st = c.playbackState?.state ?: PlaybackState.STATE_NONE
            val playing = st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
            val appName = try {
                val pm = ctx.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(c.packageName, 0)).toString()
            } catch (_: Throwable) {
                c.packageName
            }
            JSONObject()
                .put("active", true)
                .put("pkg", c.packageName)
                .put("app", appName)
                .put("title", title.ifEmpty { appName })
                .put("artist", artist)
                .put("playing", playing)
                .toString()
        } catch (_: Throwable) {
            "{\"active\":false}"
        }
    }

    fun action(ctx: Context, act: String): Boolean {
        val c = activeController(ctx) ?: return false
        return try {
            val tc = c.transportControls
            when (act) {
                "toggle" -> {
                    val st = c.playbackState?.state
                    if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) tc.pause()
                    else tc.play()
                }
                "play" -> tc.play()
                "pause" -> tc.pause()
                "next" -> tc.skipToNext()
                "prev" -> tc.skipToPrevious()
                else -> return false
            }
            true
        } catch (e: Throwable) {
            DiagLog.log("Media", "Kontrol hatası: ${e.message}")
            false
        }
    }
}
