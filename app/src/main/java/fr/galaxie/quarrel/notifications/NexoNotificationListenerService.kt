package fr.galaxie.quarrel.notifications

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import fr.galaxie.quarrel.data.local.ActivityType
import kotlinx.coroutines.flow.MutableStateFlow

data class MediaSessionActivity(
    val activityType: String,
    val appName: String,
    val title: String,
    val artist: String,
    val startedAt: Long
)

class NexoNotificationListenerService : NotificationListenerService() {

    private var activeSessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    override fun onListenerConnected() {
        super.onListenerConnected()
        emitUpdate()
        registerMediaSessionsWatcher()
    }

    override fun onListenerDisconnected() {
        unregisterMediaSessionsWatcher()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn?.packageName != packageName) {
            emitUpdate()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn?.packageName != packageName) {
            emitUpdate()
        }
    }

    private fun registerMediaSessionsWatcher() {
        val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val component = ComponentName(this, NexoNotificationListenerService::class.java)
        val listener = MediaSessionManager.OnActiveSessionsChangedListener {
            emitUpdate()
        }
        runCatching {
            msm.addOnActiveSessionsChangedListener(listener, component)
            activeSessionsListener = listener
        }
    }

    private fun unregisterMediaSessionsWatcher() {
        val listener = activeSessionsListener ?: return
        val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        runCatching { msm?.removeOnActiveSessionsChangedListener(listener) }
        activeSessionsListener = null
    }

    companion object {
        val mediaUpdateEvents = MutableStateFlow(0L)

        @Volatile
        private var lastTrackKey: String = ""

        @Volatile
        private var lastTrackStartedAt: Long = 0L

        private val VIDEO_PACKAGES = setOf(
            "com.google.android.youtube",
            "com.google.android.apps.youtube.kids",
            "app.revanced.android.youtube",
            "com.netflix.mediaclient",
            "com.crunchyroll.crunchyroid",
            "com.amazon.avod.thirdpartyclient",
            "com.disney.disneyplus",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "org.videolan.vlc",
            "com.plexapp.android",
            "com.mxtech.videoplayer.ad",
            "com.mxtech.videoplayer.pro"
        )

        private val STREAMING_PACKAGES = setOf(
            "tv.twitch.android.app",
            "com.kick.mobile"
        )

        private val KNOWN_APP_LABELS = mapOf(
            "com.spotify.music" to "Spotify",
            "com.spotify.lite" to "Spotify Lite",
            "com.google.android.youtube" to "YouTube",
            "app.revanced.android.youtube" to "YouTube",
            "com.google.android.apps.youtube.music" to "YouTube Music",
            "deezer.android.app" to "Deezer",
            "com.apple.android.music" to "Apple Music",
            "com.soundcloud.android" to "SoundCloud",
            "tv.twitch.android.app" to "Twitch",
            "com.kick.mobile" to "Kick",
            "com.netflix.mediaclient" to "Netflix",
            "com.crunchyroll.crunchyroid" to "Crunchyroll",
            "com.amazon.avod.thirdpartyclient" to "Prime Video",
            "com.disney.disneyplus" to "Disney+",
            "com.zhiliaoapp.musically" to "TikTok",
            "com.ss.android.ugc.trill" to "TikTok",
            "org.videolan.vlc" to "VLC",
            "com.plexapp.android" to "Plex",
            "com.aspiro.tidal" to "TIDAL",
            "com.amazon.mp3" to "Amazon Music"
        )

        private fun emitUpdate() {
            mediaUpdateEvents.value = System.currentTimeMillis()
        }

        fun isEnabled(context: Context): Boolean {
            val flat = ComponentName(context, NexoNotificationListenerService::class.java).flattenToString()
            val enabledListeners = runCatching {
                Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            }.getOrNull().orEmpty()
            return enabledListeners.split(":").any { entry ->
                entry.equals(flat, ignoreCase = true) ||
                    ComponentName.unflattenFromString(entry)?.className == NexoNotificationListenerService::class.java.name
            }
        }

        fun detectActiveMediaSession(context: Context): MediaSessionActivity? {
            if (!isEnabled(context)) return null
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                ?: return null
            val component = ComponentName(context, NexoNotificationListenerService::class.java)
            val controllers = runCatching { msm.getActiveSessions(component) }.getOrNull().orEmpty()
            val activeController = controllers.firstOrNull { ctrl ->
                ctrl.packageName != context.packageName && isControllerPlaying(ctrl)
            } ?: return null

            val pkg = activeController.packageName.orEmpty()
            val meta = activeController.metadata
            val title = sequenceOf(
                meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ).mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }.firstOrNull().orEmpty()

            val artist = sequenceOf(
                meta?.getString(MediaMetadata.METADATA_KEY_ARTIST),
                meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                meta?.getString(MediaMetadata.METADATA_KEY_AUTHOR)
            ).mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }.firstOrNull().orEmpty()

            val appName = resolveAppLabel(context, pkg)
            val activityType = when {
                pkg in STREAMING_PACKAGES -> ActivityType.STREAMING
                pkg in VIDEO_PACKAGES -> ActivityType.VIDEO
                else -> ActivityType.MUSIC
            }

            val trackKey = "$pkg|$title|$artist"
            val now = System.currentTimeMillis()
            if (trackKey != lastTrackKey || lastTrackStartedAt == 0L) {
                lastTrackKey = trackKey
                val positionMs = activeController.playbackState?.position?.takeIf { it in 0L..7_200_000L } ?: 0L
                lastTrackStartedAt = (now - positionMs).coerceAtLeast(0L)
            }

            return MediaSessionActivity(
                activityType = activityType,
                appName = appName,
                title = title,
                artist = artist,
                startedAt = lastTrackStartedAt
            )
        }

        private fun isControllerPlaying(controller: MediaController): Boolean {
            val state = controller.playbackState?.state ?: return false
            return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
        }

        private fun resolveAppLabel(context: Context, packageName: String): String {
            KNOWN_APP_LABELS[packageName]?.let { return it }
            val pm = context.packageManager
            val fromPm = runCatching {
                val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(packageName, 0)
                }
                pm.getApplicationLabel(info)?.toString()?.trim()
            }.getOrNull()
            if (!fromPm.isNullOrBlank()) return fromPm
            val rawSuffix = packageName.substringAfterLast('.')
                .takeIf { it.isNotBlank() && it !in setOf("app", "android", "mobile", "music") }
                ?: packageName.substringBeforeLast('.').substringAfterLast('.')
            return rawSuffix.replaceFirstChar { it.uppercase() }.ifBlank { "Lecteur média" }
        }
    }
}
