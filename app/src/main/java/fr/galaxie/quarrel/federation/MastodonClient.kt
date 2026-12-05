package fr.galaxie.quarrel.federation

import android.net.Uri
import android.text.Html
import fr.galaxie.quarrel.data.local.FeedPostEntity
import fr.galaxie.quarrel.data.local.PostSourceType
import fr.galaxie.quarrel.data.local.ServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

data class MastodonInstanceInfo(
    val title: String,
    val description: String,
    val uri: String
)

data class MastodonOAuthApp(
    val clientId: String,
    val clientSecret: String,
    val authorizeUrl: String
)

data class MastodonAccountInfo(
    val handle: String,
    val displayName: String
)

class MastodonClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()
) {
    companion object {
        const val OAUTH_REDIRECT_URI = "nexo://oauth"
    }

    fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return when {
            trimmed.startsWith("https://", ignoreCase = true) -> "https://" + trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) -> "http://" + trimmed.substring(7)
            else -> "https://$trimmed"
        }
    }

    suspend fun probeInstance(rawUrl: String): Result<MastodonInstanceInfo> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(rawUrl)
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/api/v1/instance")
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("Serveur Mastodon HTTP ${resp.code}")
                }
                val json = JSONObject(resp.body?.string() ?: error("Réponse vide"))
                val title = json.optString("title", "").ifBlank {
                    Uri.parse(baseUrl).host ?: baseUrl
                }
                val desc = stripHtml(json.optString("short_description", json.optString("description", "")))
                MastodonInstanceInfo(
                    title = title,
                    description = desc.take(140),
                    uri = baseUrl
                )
            }
        }
    }

    suspend fun registerOAuthApp(rawUrl: String): Result<MastodonOAuthApp> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(rawUrl)
        runCatching {
            val form = FormBody.Builder()
                .add("client_name", "Quarrel Privé")
                .add("redirect_uris", OAUTH_REDIRECT_URI)
                .add("scopes", "read write")
                .build()
            val req = Request.Builder()
                .url("$baseUrl/api/v1/apps")
                .post(form)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Erreur création app OAuth (${resp.code})")
                val json = JSONObject(resp.body?.string() ?: error("Réponse vide"))
                val clientId = json.getString("client_id")
                val clientSecret = json.getString("client_secret")
                val authUrl = Uri.parse("$baseUrl/oauth/authorize").buildUpon()
                    .appendQueryParameter("client_id", clientId)
                    .appendQueryParameter("redirect_uri", OAUTH_REDIRECT_URI)
                    .appendQueryParameter("response_type", "code")
                    .appendQueryParameter("scope", "read write")
                    .build()
                    .toString()
                MastodonOAuthApp(clientId, clientSecret, authUrl)
            }
        }
    }

    suspend fun exchangeOAuthCode(
        rawUrl: String,
        clientId: String,
        clientSecret: String,
        code: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(rawUrl)
        runCatching {
            val form = FormBody.Builder()
                .add("client_id", clientId)
                .add("client_secret", clientSecret)
                .add("redirect_uri", OAUTH_REDIRECT_URI)
                .add("grant_type", "authorization_code")
                .add("code", code)
                .build()
            val req = Request.Builder()
                .url("$baseUrl/oauth/token")
                .post(form)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Échec token OAuth (${resp.code})")
                val json = JSONObject(resp.body?.string() ?: error("Réponse vide"))
                json.getString("access_token")
            }
        }
    }

    suspend fun verifyCredentials(rawUrl: String, token: String): Result<MastodonAccountInfo> =
        withContext(Dispatchers.IO) {
            val baseUrl = normalizeBaseUrl(rawUrl)
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/accounts/verify_credentials")
                    .header("Authorization", "Bearer ${token.trim()}")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("Jeton invalide (${resp.code})")
                    val json = JSONObject(resp.body?.string() ?: error("Réponse vide"))
                    val acct = json.optString("acct", "")
                    val host = Uri.parse(baseUrl).host ?: ""
                    val handle = if (acct.contains("@")) "@$acct" else "@$acct@$host"
                    val displayName = json.optString("display_name", acct)
                    MastodonAccountInfo(handle = handle, displayName = displayName)
                }
            }
        }

    /**
     * Fetches ONLY private direct conversations on the user's Mastodon server (never public timelines).
     */
    suspend fun fetchPrivateConversations(server: ServerEntity): Result<List<FeedPostEntity>> =
        withContext(Dispatchers.IO) {
            val token = server.accessToken?.takeIf { it.isNotBlank() }
                ?: return@withContext Result.success(emptyList())
            val baseUrl = normalizeBaseUrl(server.url)
            runCatching {
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/conversations?limit=30")
                    .header("Accept", "application/json")
                    .header("Authorization", "Bearer $token")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        error("Conversations privées HTTP ${resp.code}")
                    }
                    val arr = JSONArray(resp.body?.string() ?: "[]")
                    val host = Uri.parse(baseUrl).host ?: baseUrl
                    val list = mutableListOf<FeedPostEntity>()
                    for (i in 0 until arr.length()) {
                        val conv = arr.optJSONObject(i) ?: continue
                        val statusObj = conv.optJSONObject("last_status") ?: continue
                        parseStatusToFeedPost(statusObj, baseUrl, host)?.let { list.add(it) }
                    }
                    list
                }
            }
        }

    suspend fun uploadMedia(
        rawUrl: String,
        token: String,
        imageBytes: ByteArray,
        description: String = "Photo privée Quarrel"
    ): Result<Pair<String, String?>> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(rawUrl)
        runCatching {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "quarrel_private_${System.currentTimeMillis()}.jpg",
                    imageBytes.toRequestBody("image/jpeg".toMediaType())
                )
                .addFormDataPart("description", description.ifBlank { "Photo privée Quarrel" })
                .build()
            val req = Request.Builder()
                .url("$baseUrl/api/v2/media")
                .header("Authorization", "Bearer ${token.trim()}")
                .post(body)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Échec envoi média (${resp.code})")
                val json = JSONObject(resp.body?.string() ?: error("Réponse vide"))
                val id = json.getString("id")
                val url = json.optString("url", "").takeIf { it.startsWith("http") }
                id to url
            }
        }
    }

    /**
     * Publishes strictly with visibility="private" (followers-only) or "direct" (mentioned friends only).
     */
    suspend fun publishPrivateStatus(
        rawUrl: String,
        token: String,
        text: String,
        mediaIds: List<String> = emptyList(),
        directOnly: Boolean = true
    ): Result<FeedPostEntity> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(rawUrl)
        val host = Uri.parse(baseUrl).host ?: baseUrl
        runCatching {
            val formBuilder = FormBody.Builder()
                .add("status", text.ifBlank { "Photo privée" })
                .add("visibility", if (directOnly) "direct" else "private")
            for (mediaId in mediaIds) {
                formBuilder.add("media_ids[]", mediaId)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/v1/statuses")
                .header("Authorization", "Bearer ${token.trim()}")
                .post(formBuilder.build())
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Échec publication privée Mastodon (${resp.code})")
                val json = JSONObject(resp.body?.string() ?: error("Réponse vide"))
                parseStatusToFeedPost(json, baseUrl, host) ?: error("Réponse status invalide")
            }
        }
    }

    suspend fun toggleFavourite(
        rawUrl: String,
        token: String,
        statusId: String,
        favourite: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val baseUrl = normalizeBaseUrl(rawUrl)
        val action = if (favourite) "favourite" else "unfavourite"
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/api/v1/statuses/$statusId/$action")
                .header("Authorization", "Bearer ${token.trim()}")
                .post("".toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
            }
        }
    }

    private fun parseStatusToFeedPost(
        obj: JSONObject,
        baseUrl: String,
        host: String
    ): FeedPostEntity? {
        val statusId = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
        val account = obj.optJSONObject("account") ?: return null
        val acct = account.optString("acct", "user")
        val authorName = account.optString("display_name", "").ifBlank { acct }
        val avatarUrl = account.optString("avatar", "").takeIf { it.startsWith("http") }

        val contentText = stripHtml(obj.optString("content", ""))
        val attachments = obj.optJSONArray("media_attachments")
        var imageUrl: String? = null
        if (attachments != null) {
            for (i in 0 until attachments.length()) {
                val att = attachments.optJSONObject(i) ?: continue
                val type = att.optString("type")
                if (type == "image" || type == "gifv") {
                    imageUrl = att.optString("preview_url", "")
                        .ifBlank { att.optString("url", "") }
                        .takeIf { it.startsWith("http") }
                    if (imageUrl != null) break
                }
            }
        }

        if (contentText.isBlank() && imageUrl == null) return null

        val timestamp = parseIso8601(obj.optString("created_at", ""))
        val likes = obj.optInt("favourites_count", 0)
        val liked = obj.optBoolean("favourited", false)

        return FeedPostEntity(
            id = "masto_${host}_$statusId",
            authorId = "masto_${account.optString("id", acct)}_$host",
            authorName = "$authorName (@$acct)",
            caption = contentText,
            imagePath = null,
            filterName = null,
            timestamp = timestamp,
            likesCount = likes,
            isLikedByMe = liked,
            sourceType = PostSourceType.MASTODON,
            serverUrl = baseUrl,
            remoteId = statusId,
            authorAvatarUrl = avatarUrl,
            remoteImageUrl = imageUrl
        )
    }

    private fun stripHtml(html: String): String {
        if (html.isBlank()) return ""
        val withNewlines = html
            .replace("</p><p>", "\n\n")
            .replace("<br>", "\n")
            .replace("<br/>", "\n")
            .replace("<br />", "\n")
        return Html.fromHtml(withNewlines, Html.FROM_HTML_MODE_COMPACT)
            .toString()
            .trim()
    }

    private fun parseIso8601(iso: String): Long {
        if (iso.isBlank()) return System.currentTimeMillis()
        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSX",
            "yyyy-MM-dd'T'HH:mm:ssX"
        )
        for (pattern in formats) {
            runCatching {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                sdf.parse(iso)?.time?.let { return it }
            }
        }
        return System.currentTimeMillis()
    }
}
