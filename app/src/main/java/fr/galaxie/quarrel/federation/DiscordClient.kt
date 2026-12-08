package fr.galaxie.quarrel.federation

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import fr.galaxie.quarrel.BuildConfig
import fr.galaxie.quarrel.data.local.ActivityType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.StringReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
    const val LOOPBACK_PORT = 49152
    const val LOOPBACK_REDIRECT_URI = "http://127.0.0.1:$LOOPBACK_PORT/oauth"

    @Volatile
    private var activeLoopbackSocket: ServerSocket? = null

    fun hasConfiguredClientId(): Boolean {
        val v = BuildConfig.DISCORD_CLIENT_ID.trim()
        return v.isNotBlank() && v != PLACEHOLDER_CLIENT_ID
    }

    fun generateCodeVerifier(): String {
        val bytes = ByteArray(48)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun generateState(): String {
        val bytes = ByteArray(18)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun computeCodeChallenge(codeVerifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.toByteArray(StandardCharsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun buildAuthorizeUrl(
        customClientId: String = "",
        codeChallenge: String = "",
        state: String = "discord"
    ): String? {
        val envId = BuildConfig.DISCORD_CLIENT_ID.trim().takeIf { it != PLACEHOLDER_CLIENT_ID }.orEmpty()
        val clientId = customClientId.trim().ifBlank { envId }
        if (clientId.isBlank()) return null
        val builder = Uri.parse("https://discord.com/oauth2/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", if (codeChallenge.isNotBlank()) "code" else "token")
            .appendQueryParameter("redirect_uri", LOOPBACK_REDIRECT_URI)
            .appendQueryParameter("scope", "identify")
            .appendQueryParameter("state", state)
        if (codeChallenge.isNotBlank()) {
            builder
                .appendQueryParameter("code_challenge", codeChallenge)
                .appendQueryParameter("code_challenge_method", "S256")
        }
        return builder.build().toString()
    }

    fun openLoopbackServer(): ServerSocket {
        runCatching { activeLoopbackSocket?.close() }
        val server = ServerSocket()
        server.reuseAddress = true
        server.soTimeout = 180_000
        server.bind(InetSocketAddress(LOOPBACK_PORT), 16)
        activeLoopbackSocket = server
        return server
    }

    fun closeLoopbackServer() {
        runCatching { activeLoopbackSocket?.close() }
        activeLoopbackSocket = null
    }

    suspend fun awaitLoopbackCode(server: ServerSocket, expectedState: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resultDeferred = CompletableDeferred<Result<String>>()
                coroutineScope {
                    val acceptJob = launch {
                        try {
                            while (!resultDeferred.isCompleted && !server.isClosed) {
                                val client = try {
                                    server.accept()
                                } catch (_: SocketException) {
                                    break
                                }
                                launch {
                                    handleLoopbackSocket(client, expectedState, resultDeferred)
                                }
                            }
                        } catch (e: Exception) {
                            if (!resultDeferred.isCompleted) {
                                resultDeferred.complete(Result.failure(e))
                            }
                        }
                    }
                    try {
                        resultDeferred.await().getOrThrow()
                    } finally {
                        acceptJob.cancel()
                        runCatching { server.close() }
                        if (activeLoopbackSocket === server) {
                            activeLoopbackSocket = null
                        }
                    }
                }
            }
        }

    private fun handleLoopbackSocket(
        socket: Socket,
        expectedState: String,
        resultDeferred: CompletableDeferred<Result<String>>
    ) {
        runCatching {
            socket.use { sock ->
                sock.soTimeout = 10_000
                val reader = BufferedReader(
                    InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8)
                )
                val requestLine = reader.readLine()
                if (requestLine.isNullOrBlank()) return

                var headerCount = 0
                while (headerCount < 64) {
                    val headerLine = reader.readLine()
                    if (headerLine.isNullOrEmpty()) break
                    headerCount++
                }

                val target = requestLine.split(" ").getOrNull(1).orEmpty()
                val parsed = Uri.parse("http://127.0.0.1$target")
                if (parsed.path != "/oauth") {
                    val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    val out = sock.getOutputStream()
                    out.write(notFound.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    runCatching { sock.shutdownOutput() }
                    return
                }

                val err = parsed.getQueryParameter("error")
                val errDesc = parsed.getQueryParameter("error_description")
                val code = parsed.getQueryParameter("code").orEmpty()
                val state = parsed.getQueryParameter("state").orEmpty()
                val isSuccess = err.isNullOrBlank() && code.isNotBlank() && state == expectedState

                val title = if (isSuccess) "Discord connecté !" else "Connexion annulée"
                val subtitle = if (isSuccess) {
                    "Tu peux fermer cet onglet et revenir dans Nexo."
                } else {
                    errDesc?.ifBlank { err } ?: err ?: "Autorisation Discord refusée ou invalide."
                }
                val deepLink = if (isSuccess) {
                    "nexo://oauth?discord_done=1"
                } else {
                    "nexo://oauth?discord_error=1"
                }

                val html = """
                    <!doctype html>
                    <html lang="fr">
                    <head>
                      <meta charset="utf-8" />
                      <meta name="viewport" content="width=device-width,initial-scale=1" />
                      <title>$title</title>
                      <style>
                        body{font-family:system-ui,-apple-system,sans-serif;background:#0f1218;color:#f5f7fa;display:flex;min-height:100vh;margin:0;align-items:center;justify-content:center;padding:24px;text-align:center}
                        .card{background:#181d26;border:1px solid #2b3344;border-radius:18px;padding:24px;max-width:360px;width:100%}
                        a.btn{display:inline-block;margin-top:16px;background:#5865F2;color:#fff;text-decoration:none;font-weight:700;padding:12px 20px;border-radius:999px}
                      </style>
                    </head>
                    <body>
                      <div class="card">
                        <h2>$title</h2>
                        <p>$subtitle</p>
                        <a class="btn" href="$deepLink">Revenir dans Nexo</a>
                      </div>
                      <script>setTimeout(function(){ window.location.href="$deepLink"; }, 100);</script>
                    </body>
                    </html>
                """.trimIndent()
                val htmlBytes = html.toByteArray(StandardCharsets.UTF_8)
                val headers = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${htmlBytes.size}\r\n" +
                    "Connection: close\r\n\r\n"
                val out = sock.getOutputStream()
                out.write(headers.toByteArray(StandardCharsets.UTF_8))
                out.write(htmlBytes)
                out.flush()
                runCatching { sock.shutdownOutput() }

                when {
                    !err.isNullOrBlank() ->
                        resultDeferred.complete(Result.failure(IllegalStateException(errDesc?.ifBlank { err } ?: err)))
                    state != expectedState ->
                        resultDeferred.complete(Result.failure(IllegalStateException("État OAuth Discord invalide")))
                    code.isBlank() ->
                        resultDeferred.complete(Result.failure(IllegalStateException("Code d'autorisation Discord manquant")))
                    else ->
                        resultDeferred.complete(Result.success(code))
                }
            }
        }
    }

    suspend fun exchangeCodeForToken(
        code: String,
        codeVerifier: String,
        customClientId: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val envId = BuildConfig.DISCORD_CLIENT_ID.trim().takeIf { it != PLACEHOLDER_CLIENT_ID }.orEmpty()
            val clientId = customClientId.trim().ifBlank { envId }
            require(clientId.isNotBlank()) { "DISCORD_CLIENT_ID manquant" }
            val body = FormBody.Builder()
                .add("client_id", clientId)
                .add("grant_type", "authorization_code")
                .add("code", code)
                .add("redirect_uri", LOOPBACK_REDIRECT_URI)
                .add("code_verifier", codeVerifier)
                .build()
            val req = Request.Builder()
                .url("https://discord.com/api/oauth2/token")
                .post(body)
                .build()
            http.newCall(req).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    error("Discord token HTTP ${resp.code}: $respBody")
                }
                val token = JSONObject(respBody).optString("access_token", "")
                if (token.isBlank()) error("Jeton Discord absent dans la réponse")
                token
            }
        }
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

    fun formatStatusLabel(status: String): String = when (status.lowercase()) {
        "online" -> "En ligne"
        "dnd" -> "Ne pas déranger"
        "offline" -> "Hors ligne"
        else -> "En ligne"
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
                        error("Présence Discord indisponible (rejoins discord.gg/lanyard)")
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

                    val rawStatus = data.optString("discord_status", "offline").lowercase()
                    val status = if (rawStatus == "idle") "online" else rawStatus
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
                            var customStatusText = ""
                            for (i in 0 until activities.length()) {
                                val act = activities.getJSONObject(i)
                                val kind = act.optInt("type", -1)
                                if (kind == 4) {
                                    if (customStatusText.isBlank()) {
                                        val emojiName = act.optJSONObject("emoji")
                                            ?.takeIf { !it.has("id") || it.isNull("id") }
                                            ?.optString("name", "")
                                            .orEmpty()
                                        val customState = act.optString("state", "").trim()
                                        customStatusText = listOf(emojiName, customState)
                                            .filter { it.isNotBlank() }
                                            .joinToString(" ")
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
                            if (actType == ActivityType.NONE && customStatusText.isNotBlank()) {
                                actType = ActivityType.CHILL
                                details = customStatusText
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

    suspend fun findLanyardPresenceByUsername(rawUsername: String): Result<Pair<DiscordProfileResult, DiscordPresenceResult>> {
        val cleanQuery = rawUsername.trim().removePrefix("@").trim()
        if (cleanQuery.length < 2 || cleanQuery.length > 32) {
            return Result.failure(IllegalArgumentException("Nom d'utilisateur Discord invalide"))
        }

        val resolvedIdResult = withContext(Dispatchers.IO) {
            val deferred = CompletableDeferred<Result<String>>()
            val subscribed = AtomicBoolean(false)
            val wsClient = http.newBuilder()
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder()
                .url("wss://api.lanyard.rest/socket")
                .header("User-Agent", "QuarrelAndroid/2.0.0")
                .build()

            val socket = wsClient.newWebSocket(req, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching {
                        val trimmed = text.trimStart()
                        if (trimmed.contains("\"op\":1") || trimmed.contains("\"op\": 1")) {
                            if (subscribed.compareAndSet(false, true)) {
                                webSocket.send("""{"op":2,"d":{"subscribe_to_all":true}}""")
                            }
                            return
                        }
                        if (trimmed.contains("\"INIT_STATE\"")) {
                            val matchedId = findUserIdInLanyardInitStateJson(trimmed, cleanQuery)
                            if (matchedId != null) {
                                deferred.complete(Result.success(matchedId))
                            } else {
                                deferred.complete(
                                    Result.failure(
                                        IllegalStateException(
                                            "Compte @$cleanQuery introuvable sur Lanyard (rejoins discord.gg/lanyard)"
                                        )
                                    )
                                )
                            }
                            webSocket.close(1000, "done")
                        }
                    }.onFailure { err ->
                        deferred.complete(Result.failure(err))
                        webSocket.close(1000, "error")
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!deferred.isCompleted) {
                        deferred.complete(
                            Result.failure(
                                IllegalStateException(
                                    t.localizedMessage ?: "Connexion Lanyard impossible"
                                )
                            )
                        )
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!deferred.isCompleted) {
                        deferred.complete(
                            Result.failure(
                                IllegalStateException(
                                    "Compte @$cleanQuery introuvable sur Lanyard"
                                )
                            )
                        )
                    }
                }
            })

            val awaited = withTimeoutOrNull(12_000L) {
                deferred.await()
            }
            if (awaited == null) {
                socket.cancel()
                Result.failure(IllegalStateException("Délai dépassé lors de la recherche sur Lanyard"))
            } else {
                awaited
            }
        }

        val matchedId = resolvedIdResult.getOrElse { return Result.failure(it) }
        return fetchLanyardPresence(matchedId)
    }

    internal fun findUserIdInLanyardInitStateJson(initStateJson: String, rawQuery: String): String? {
        val target = normalizeDiscordHandle(rawQuery)
        if (target.isBlank()) return null

        var fallbackGlobalMatch: String? = null
        JsonReader(StringReader(initStateJson)).use { reader ->
            if (reader.peek() != JsonToken.BEGIN_OBJECT) return null
            reader.beginObject()
            while (reader.hasNext()) {
                val key = reader.nextName()
                when (key) {
                    "d" -> {
                        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                            val match = scanLanyardUserMap(reader, target)
                            if (match.first != null) return match.first
                            if (fallbackGlobalMatch == null) fallbackGlobalMatch = match.second
                        } else {
                            reader.skipValue()
                        }
                    }
                    "op", "t", "seq" -> reader.skipValue()
                    else -> {
                        // Support direct user-id -> payload map if envelope omitted
                        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                            val res = inspectSingleLanyardUserEntry(reader, key, target)
                            if (res.first != null) return res.first
                            if (fallbackGlobalMatch == null) fallbackGlobalMatch = res.second
                        } else {
                            reader.skipValue()
                        }
                    }
                }
            }
            reader.endObject()
        }
        return fallbackGlobalMatch
    }

    private fun scanLanyardUserMap(reader: JsonReader, target: String): Pair<String?, String?> {
        var exactUsernameId: String? = null
        var fallbackDisplayId: String? = null
        reader.beginObject()
        while (reader.hasNext()) {
            val entryUserId = reader.nextName()
            if (exactUsernameId == null && reader.peek() == JsonToken.BEGIN_OBJECT) {
                val (exact, fallback) = inspectSingleLanyardUserEntry(reader, entryUserId, target)
                if (exact != null) exactUsernameId = exact
                if (fallbackDisplayId == null && fallback != null) fallbackDisplayId = fallback
            } else {
                reader.skipValue()
            }
        }
        reader.endObject()
        return exactUsernameId to fallbackDisplayId
    }

    private fun inspectSingleLanyardUserEntry(
        reader: JsonReader,
        entryKeyId: String,
        target: String
    ): Pair<String?, String?> {
        var resolvedId = entryKeyId
        var username = ""
        var globalName = ""
        var displayName = ""

        reader.beginObject()
        while (reader.hasNext()) {
            val field = reader.nextName()
            if (field == "discord_user" && reader.peek() == JsonToken.BEGIN_OBJECT) {
                reader.beginObject()
                while (reader.hasNext()) {
                    val userField = reader.nextName()
                    when (userField) {
                        "id" -> resolvedId = readNullableString(reader).ifBlank { resolvedId }
                        "username" -> username = readNullableString(reader)
                        "global_name" -> globalName = readNullableString(reader)
                        "display_name" -> displayName = readNullableString(reader)
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
            } else {
                reader.skipValue()
            }
        }
        reader.endObject()

        if (!resolvedId.matches(Regex("^\\d{15,22}$"))) return null to null
        val normUsername = normalizeDiscordHandle(username)
        if (normUsername.isNotBlank() && normUsername == target) {
            return resolvedId to null
        }
        val normGlobal = normalizeDiscordHandle(globalName)
        val normDisplay = normalizeDiscordHandle(displayName)
        if ((normGlobal.isNotBlank() && normGlobal == target) ||
            (normDisplay.isNotBlank() && normDisplay == target)
        ) {
            return null to resolvedId
        }
        return null to null
    }

    private fun readNullableString(reader: JsonReader): String {
        return if (reader.peek() == JsonToken.NULL) {
            reader.nextNull()
            ""
        } else {
            reader.nextString().orEmpty()
        }
    }

    private fun normalizeDiscordHandle(raw: String): String {
        val noAt = raw.trim().removePrefix("@").trim()
        val clean = if (noAt.endsWith("#0")) noAt.removeSuffix("#0") else noAt
        return clean.lowercase()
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
