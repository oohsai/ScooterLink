package dev.hnesslink

import android.app.Notification
import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.drawable.toBitmap

/**
 * Reads Google Maps' ongoing navigation notification (instruction, distance, ETA) and the active
 * media session (track, play state). Needs "Notification access" granted in Android settings.
 */
class NavListener : NotificationListenerService() {
    private var lastMapsKey: String? = null
    private var lastRaw: List<String> = emptyList()
    private var sessions: MediaSessionManager? = null
    private var controller: MediaController? = null
    private val mediaCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publishMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publishMedia()
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }

    override fun onListenerConnected() {
        AppState.note("Notification access granted")
        activeNotifications?.forEach { if (it.packageName == MAPS) updateNav(it) }
        val component = ComponentName(this, NavListener::class.java)
        sessions = getSystemService(MediaSessionManager::class.java)
        try {
            sessions?.addOnActiveSessionsChangedListener(sessionsListener, component)
            pick(sessions?.getActiveSessions(component).orEmpty())
        } catch (e: SecurityException) {
            AppState.note("Media sessions unavailable: ${e.message}", true)
        }
    }

    override fun onListenerDisconnected() {
        sessions?.removeOnActiveSessionsChangedListener(sessionsListener)
        controller?.unregisterCallback(mediaCallback)
        controller = null
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == MAPS) updateNav(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == MAPS && sbn.key == lastMapsKey) {
            lastMapsKey = null
            AppState.nav.value = NavInfo.NONE
        }
    }

    private fun updateNav(sbn: StatusBarNotification) {
        val n = sbn.notification
        if (!sbn.isOngoing) return
        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val raw = listOf("title" to title, "text" to text, "subText" to sub, "bigText" to big,
            "category" to n.category, "channel" to n.channelId)
            .mapNotNull { (k, v) -> v?.let { "$k=$it" } }
        if (raw != lastRaw) {
            lastRaw = raw
            AppState.note("Maps notification: ${raw.joinToString(" | ")}")
        }
        val icon = runCatching { n.getLargeIcon()?.loadDrawable(this)?.toBitmap() }.getOrNull()
        lastMapsKey = sbn.key
        AppState.nav.value = NavInfo(true, NavParser.parse(listOf(title, text, sub, big)), raw, icon)
    }

    private fun pick(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) { publishMedia(); return }
        controller?.unregisterCallback(mediaCallback)
        controller = best
        best?.registerCallback(mediaCallback)
        publishMedia()
    }

    private fun publishMedia() {
        val c = controller
        if (c == null) { AppState.media.value = MediaInfo.NONE; return }
        val meta = c.metadata
        AppState.media.value = MediaInfo(
            title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE),
            artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST),
            playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
            app = c.packageName,
        )
    }

    companion object {
        const val MAPS = "com.google.android.apps.maps"
    }
}
