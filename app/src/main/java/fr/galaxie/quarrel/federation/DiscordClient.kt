package fr.galaxie.quarrel.federation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import fr.galaxie.quarrel.BuildConfig
import fr.galaxie.quarrel.data.local.ActivityType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DiscordProfileResult(
    val userId: String,
    val username: String,
    val displayName: String
)

data class DiscordPresenceResult(
    val discordStatus: String,
    val activityType: String,
    val activityDetail: String,
    val appName: String = "",
    val details: String = "",
    val state: String = "",
    val startedAt: Long = 0L
)

object DiscordClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private const val PLACEHOLDER_CLIENT_ID = "DISCORD_CLIENT_ID_PLACEHOLDER"

    fun hasConfiguredClientId(): Boolean {
        val v = BuildConfig.DISCORD_CLIENT_ID.trim()
        return v.isNotBlank() && v != PLACEHOLDER_CLIENT_ID
    }

    fun buildAuthorizeUrl(customClientId: String = ""): String? {
        val envId = BuildConfig.DISCORD_CLIENT_ID.trim().takeIf { it != PLACEHOLDER_CLIENT_ID }.orEmpty()
        val clientId = customClientId.trim().ifBlank { envId }
        if (clientId.isBlank()) return null
        return Uri.parse("https://discord.com/oauth2/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "token")
            .appendQueryParameter("redirect_uri", "nexo://oauth")
            .appendQueryParameter("scope", "identify")
            .appendQueryParameter("state", "discord")
            .build()
            .toString()
    }

    suspend fun fetchAuthenticatedUser(accessToken: String): Result<DiscordProfileResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url("https://discord.com/api/v10/users/@me")
                    .header("Authorization", "Bearer ${accessToken.trim()}")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("Discord HTTP ${resp.code}")
                    }
                    val json = JSONObject(body)
                    val id = json.getString("id")
                    val username = json.optString("username", "")
                    val globalName = json.optString("global_name", "")
                        .takeIf { it.isNotBlank() && it != "null" }
                        ?: username
                    DiscordProfileResult(
                        userId = id,
                        username = username.ifBlank { globalName },
                        displayName = globalName.ifBlank { id }
                    )
                }
            }
        }

    suspend fun fetchLanyardPresence(discordUserId: String): Result<Pair<DiscordProfileResult, DiscordPresenceResult>> =
        withContext(Dispatchers.IO) {
            val cleanId = discordUserId.trim()
            if (!cleanId.matches(Regex("^\\d{15,22}$"))) {
                return@withContext Result.failure(
                    IllegalArgumentException("ID Discord invalide (17-20 chiffres)")
                )
            }
            runCatching {
                val req = Request.Builder()
                    .url("https://api.lanyard.rest/v1/users/$cleanId")
                    .header("User-Agent", "QuarrelAndroid/2.0.0")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        error("Présence Discord indisponible (rejoins discord.gg/lanyard ou utilise OAuth)")
                    }
                    val root = JSONObject(body)
                    if (!root.optBoolean("success", false)) {
                        error("Profil Discord non suivi par Lanyard")
                    }
                    val data = root.getJSONObject("data")
                    val user = data.optJSONObject("discord_user")
                    val username = user?.optString("username", cleanId) ?: cleanId
                    val globalName = user?.optString("global_name", "")
                        ?.takeIf { it.isNotBlank() && it != "null" }
                        ?: username

                    val status = data.optString("discord_status", "offline")
                    var actType = ActivityType.NONE
                    var appName = ""
                    var details = ""
                    var state = ""
                    var startedAt = 0L

                    val spotify = data.optJSONObject("spotify")
                    if (data.optBoolean("listening_to_spotify", false) && spotify != null) {
                        val song = spotify.optString("song", "")
                        val artist = spotify.optString("artist", "")
                        actType = ActivityType.MUSIC
                        appName = "Spotify"
                        details = song
                        state = artist
                        startedAt = spotify.optJSONObject("timestamps")?.optLong("start", 0L) ?: 0L
                    } else {
                        val activities = data.optJSONArray("activities")
                        if (activities != null && activities.length() > 0) {
                            for (i in 0 until activities.length()) {
                                val act = activities.getJSONObject(i)
                                val kind = act.optInt("type", -1)
                                if (kind == 4) {
                                    val customState = act.optString("state", "")
                                    if (customState.isNotBlank()) {
                                        actType = ActivityType.CHILL
                                        details = customState
                                        break
                                    }
                                } else {
                                    appName = act.optString("name", "")
                                    details = act.optString("details", "")
                                    state = act.optString("state", "")
                                    startedAt = act.optJSONObject("timestamps")?.optLong("start", 0L) ?: 0L
                                    actType = when (kind) {
                                        0 -> ActivityType.GAMING
                                        1 -> ActivityType.STREAMING
                                        2 -> ActivityType.MUSIC
                                        3 -> ActivityType.VIDEO
                                        5 -> ActivityType.COMPETING
                                        else -> ActivityType.CHILL
                                    }
                                    break
                                }
                            }
                        }
                    }

                    val encodedDetail = if (actType.isNotBlank()) {
                        ActivityType.encodeRichDetail(
                            appName = appName,
                            details = details,
                            state = state,
                            startedAt = startedAt
                        )
                    } else ""

                    DiscordProfileResult(
                        userId = cleanId,
                        username = username,
                        displayName = globalName
                    ) to DiscordPresenceResult(
                        discordStatus = status,
                        activityType = actType,
                        activityDetail = encodedDetail,
                        appName = appName,
                        details = details,
                        state = state,
                        startedAt = startedAt
                    )
                }
            }
        }
}

data class AudioPlaybackState(
    val isPlaying: Boolean,
    val suggestedActivityType: String,
    val suggestedAppLabel: String = "",
    val sessionStartedAt: Long = 0L
)

object AudioPlaybackDetector {
    @Volatile
    private var activeSinceMs: Long = 0L

    @Volatile
    private var lastDetectedType: String = ActivityType.NONE

    fun isDevicePlayingAudio(context: Context): Boolean {
        return detectPlayback(context).isPlaying
    }

    fun detectPlayback(context: Context): AudioPlaybackState {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return resetAndReturnNone()

        var detectedType = ActivityType.NONE
        var appLabel = ""

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val configs = runCatching { am.activePlaybackConfigurations }.getOrNull().orEmpty()
            val gameConfig = configs.firstOrNull {
                it.audioAttributes.usage == AudioAttributes.USAGE_GAME
            }
            if (gameConfig != null) {
                detectedType = ActivityType.GAMING
                appLabel = "Jeu mobile"
            } else {
                val movieConfig = configs.firstOrNull {
                    it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA &&
                        it.audioAttributes.contentType == AudioAttributes.CONTENT_TYPE_MOVIE
                }
                if (movieConfig != null) {
                    detectedType = ActivityType.VIDEO
                    appLabel = "Lecteur vidéo"
                } else {
                    val mediaConfig = configs.firstOrNull {
                        it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA
                    }
                    if (mediaConfig != null) {
                        detectedType = ActivityType.MUSIC
                        appLabel = "Lecteur audio"
                    }
                }
            }
        }

        if (detectedType == ActivityType.NONE) {
            val fallbackPlaying = runCatching { am.isMusicActive }.getOrDefault(false)
            if (fallbackPlaying) {
                detectedType = ActivityType.MUSIC
                appLabel = "Lecteur audio"
            }
        }

        if (detectedType == ActivityType.NONE) {
            return resetAndReturnNone()
        }

        val now = System.currentTimeMillis()
        if (activeSinceMs == 0L || lastDetectedType != detectedType) {
            activeSinceMs = now
            lastDetectedType = detectedType
        }
        return AudioPlaybackState(
            isPlaying = true,
            suggestedActivityType = detectedType,
            suggestedAppLabel = appLabel,
            sessionStartedAt = activeSinceMs
        )
    }

    private fun resetAndReturnNone(): AudioPlaybackState {
        activeSinceMs = 0L
        lastDetectedType = ActivityType.NONE
        return AudioPlaybackState(false, ActivityType.NONE, "", 0L)
    }
}
