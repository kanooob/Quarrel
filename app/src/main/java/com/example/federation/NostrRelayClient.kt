package com.example.federation

import com.example.crypto.HandleCodec
import com.example.crypto.NostrCrypto
import com.example.crypto.NostrSignedEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

data class RelayInfo(
    val name: String,
    val description: String
)

data class NostrEncryptedEnvelope(
    val eventId: String,
    val senderPubHex: String,
    val recipientPubHex: String,
    val encryptedContent: String,
    val createdAtMillis: Long,
    val isGiftWrapped: Boolean = false,
    val rawEventJson: JSONObject? = null
)

data class NostrDirectoryProfile(
    val pubHex: String,
    val npub: String,
    val handle: String,
    val displayName: String,
    val createdAtSeconds: Long,
    val avatarBase64: String? = null
)

class NostrRelayClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(7, TimeUnit.SECONDS)
        .build()
) {
    fun normalizeRelayUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return when {
            trimmed.startsWith("wss://", ignoreCase = true) -> "wss://" + trimmed.substring(6)
            trimmed.startsWith("ws://", ignoreCase = true) -> "ws://" + trimmed.substring(5)
            trimmed.startsWith("https://", ignoreCase = true) -> "wss://" + trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) -> "ws://" + trimmed.substring(7)
            else -> "wss://$trimmed"
        }
    }

    suspend fun probeRelay(relayUrl: String): Result<RelayInfo> = withContext(Dispatchers.IO) {
        val normalized = normalizeRelayUrl(relayUrl)
        val httpUrl = when {
            normalized.startsWith("wss://") -> "https://" + normalized.removePrefix("wss://")
            normalized.startsWith("ws://") -> "http://" + normalized.removePrefix("ws://")
            else -> normalized
        }

        val nip11Info = runCatching {
            val req = Request.Builder()
                .url(httpUrl)
                .header("Accept", "application/nostr+json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                val json = JSONObject(body)
                RelayInfo(
                    name = json.optString("name", "").ifBlank { normalized.removePrefix("wss://").removePrefix("ws://") },
                    description = json.optString("description", "")
                )
            }
        }.getOrNull()

        val wsOk = CompletableDeferred<Result<Unit>>()
        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                wsOk.complete(Result.success(Unit))
                webSocket.close(1000, "probe")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!wsOk.isCompleted) {
                    wsOk.complete(Result.failure(t))
                }
            }
        })

        val handshake = withTimeoutOrNull(6500L) { wsOk.await() }
        if (handshake == null) {
            ws.cancel()
            return@withContext Result.failure(Exception("Délai dépassé pour $normalized"))
        }
        return@withContext handshake.map {
            nip11Info ?: RelayInfo(
                name = normalized.removePrefix("wss://").removePrefix("ws://"),
                description = "Relais privé chiffré (NIP-04 / Quarrel)"
            )
        }
    }

    suspend fun fetchPrivateEnvelopes(
        relayUrl: String,
        myPubHex: String
    ): Result<List<NostrEncryptedEnvelope>> = withContext(Dispatchers.IO) {
        if (myPubHex.isBlank()) return@withContext Result.success(emptyList())
        val normalized = normalizeRelayUrl(relayUrl)
        val done = CompletableDeferred<Result<List<NostrEncryptedEnvelope>>>()
        val subGift = "nx_gw_${UUID.randomUUID().toString().take(8)}"
        val subInbox = "nx_in_${UUID.randomUUID().toString().take(8)}"
        val subSent = "nx_out_${UUID.randomUUID().toString().take(8)}"
        val pendingSubs = mutableSetOf(subGift, subInbox, subSent)
        val envelopes = linkedMapOf<String, NostrEncryptedEnvelope>()

        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val reqGift = JSONArray().apply {
                    put("REQ")
                    put(subGift)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(1059)))
                        put("#p", JSONArray(listOf(myPubHex)))
                        put("limit", 180)
                    })
                }
                val reqIn = JSONArray().apply {
                    put("REQ")
                    put(subInbox)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(4)))
                        put("#p", JSONArray(listOf(myPubHex)))
                        put("limit", 120)
                    })
                }
                val reqOut = JSONArray().apply {
                    put("REQ")
                    put(subSent)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(4)))
                        put("authors", JSONArray(listOf(myPubHex)))
                        put("limit", 120)
                    })
                }
                webSocket.send(reqGift.toString())
                webSocket.send(reqIn.toString())
                webSocket.send(reqOut.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val arr = JSONArray(text)
                    when (arr.optString(0)) {
                        "EVENT" -> {
                            val ev = arr.optJSONObject(2) ?: return
                            val kind = ev.optInt("kind", -1)
                            if (kind == 1059) {
                                parseGiftWrapEnvelope(ev)?.let { envelopes[it.eventId] = it }
                            } else if (kind == 4) {
                                parseEnvelope(ev)?.let { envelopes[it.eventId] = it }
                            }
                        }
                        "EOSE", "CLOSED" -> {
                            val subId = arr.optString(1)
                            synchronized(pendingSubs) {
                                pendingSubs.remove(subId)
                                if (pendingSubs.isEmpty() && !done.isCompleted) {
                                    done.complete(Result.success(envelopes.values.toList()))
                                    webSocket.close(1000, "done")
                                }
                            }
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    if (envelopes.isNotEmpty()) {
                        done.complete(Result.success(envelopes.values.toList()))
                    } else {
                        done.complete(Result.failure(t))
                    }
                }
            }
        })

        val res = withTimeoutOrNull(7500L) { done.await() }
        if (res == null) {
            ws.cancel()
            return@withContext if (envelopes.isNotEmpty()) {
                Result.success(envelopes.values.toList())
            } else {
                Result.failure(Exception("Timeout relais $normalized"))
            }
        }
        return@withContext res
    }

    /**
     * Fetches recent public Nexo directory profiles (#t = nexo-dir) so users can browse/filter
     * friends immediately without having to press Search.
     */
    suspend fun fetchDirectoryProfiles(
        relayUrl: String,
        limit: Int = 35
    ): Result<List<NostrDirectoryProfile>> = withContext(Dispatchers.IO) {
        val normalized = normalizeRelayUrl(relayUrl)
        val done = CompletableDeferred<Result<List<NostrDirectoryProfile>>>()
        val subId = "nx_dir_${UUID.randomUUID().toString().take(8)}"
        val profilesByPub = linkedMapOf<String, NostrDirectoryProfile>()

        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val req = JSONArray().apply {
                    put("REQ")
                    put(subId)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(30078)))
                        put("#t", JSONArray(listOf("nexo-dir")))
                        put("limit", limit)
                    })
                }
                webSocket.send(req.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val arr = JSONArray(text)
                    when (arr.optString(0)) {
                        "EVENT" -> {
                            val ev = arr.optJSONObject(2) ?: return
                            val profile = parseDirectoryProfile(ev) ?: return
                            synchronized(profilesByPub) {
                                val prev = profilesByPub[profile.pubHex]
                                if (prev == null || profile.createdAtSeconds >= prev.createdAtSeconds) {
                                    profilesByPub[profile.pubHex] = profile
                                }
                            }
                        }
                        "EOSE", "CLOSED" -> {
                            if (!done.isCompleted) {
                                done.complete(Result.success(profilesByPub.values.toList()))
                                webSocket.close(1000, "done")
                            }
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    if (profilesByPub.isNotEmpty()) {
                        done.complete(Result.success(profilesByPub.values.toList()))
                    } else {
                        done.complete(Result.failure(t))
                    }
                }
            }
        })

        val res = withTimeoutOrNull(5500L) { done.await() }
        if (res == null) {
            ws.cancel()
            return@withContext if (profilesByPub.isNotEmpty()) {
                Result.success(profilesByPub.values.toList())
            } else {
                Result.failure(Exception("Timeout annuaire sur $normalized"))
            }
        }
        return@withContext res
    }

    /**
     * Checks exact ownership of a normalized @handle on the relay.
     * Returns the canonical profile claiming [normHandle] (earliest registration if multiple).
     */
    suspend fun findExactHandleProfiles(
        relayUrl: String,
        normHandle: String
    ): Result<List<NostrDirectoryProfile>> = withContext(Dispatchers.IO) {
        val query = HandleCodec.normalizeHandle(normHandle)
        if (query.isBlank()) return@withContext Result.success(emptyList())

        val normalized = normalizeRelayUrl(relayUrl)
        val done = CompletableDeferred<Result<List<NostrDirectoryProfile>>>()
        val subExact = "nx_chk_${UUID.randomUUID().toString().take(8)}"
        val subDir = "nx_chd_${UUID.randomUUID().toString().take(8)}"
        val pendingSubs = mutableSetOf(subExact, subDir)
        val profilesByPub = linkedMapOf<String, NostrDirectoryProfile>()

        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val exactReq = JSONArray().apply {
                    put("REQ")
                    put(subExact)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(30078, 0)))
                        put("#t", JSONArray(listOf("nexo-h:$query")))
                        put("limit", 25)
                    })
                }
                val dirReq = JSONArray().apply {
                    put("REQ")
                    put(subDir)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(30078)))
                        put("#t", JSONArray(listOf("nexo-dir")))
                        put("limit", 60)
                    })
                }
                webSocket.send(exactReq.toString())
                webSocket.send(dirReq.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val arr = JSONArray(text)
                    when (arr.optString(0)) {
                        "EVENT" -> {
                            val ev = arr.optJSONObject(2) ?: return
                            val profile = parseDirectoryProfile(ev) ?: return
                            if (profile.handle.equals(query, ignoreCase = true)) {
                                synchronized(profilesByPub) {
                                    val prev = profilesByPub[profile.pubHex]
                                    if (prev == null || profile.createdAtSeconds < prev.createdAtSeconds) {
                                        profilesByPub[profile.pubHex] = profile
                                    }
                                }
                            }
                        }
                        "EOSE", "CLOSED" -> {
                            val subId = arr.optString(1)
                            synchronized(pendingSubs) {
                                pendingSubs.remove(subId)
                                if (pendingSubs.isEmpty() && !done.isCompleted) {
                                    done.complete(Result.success(profilesByPub.values.toList()))
                                    webSocket.close(1000, "done")
                                }
                            }
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    if (profilesByPub.isNotEmpty()) {
                        done.complete(Result.success(profilesByPub.values.toList()))
                    } else {
                        done.complete(Result.failure(t))
                    }
                }
            }
        })

        val res = withTimeoutOrNull(4500L) { done.await() }
        if (res == null) {
            ws.cancel()
            return@withContext if (profilesByPub.isNotEmpty()) {
                Result.success(profilesByPub.values.toList())
            } else {
                Result.failure(Exception("Timeout vérification sur $normalized"))
            }
        }
        return@withContext res
    }

    /**
     * Searches Nexo @handles on a relay using indexed #t tags (nexo-h:<handle>, nexo-p:<prefix>, nexo-dir).
     */
    suspend fun searchProfilesByHandle(
        relayUrl: String,
        rawQuery: String
    ): Result<List<NostrDirectoryProfile>> = withContext(Dispatchers.IO) {
        val query = HandleCodec.normalizeHandle(rawQuery)
        if (query.isBlank()) return@withContext fetchDirectoryProfiles(relayUrl)

        val normalized = normalizeRelayUrl(relayUrl)
        val done = CompletableDeferred<Result<List<NostrDirectoryProfile>>>()
        val subExact = "nx_hx_${UUID.randomUUID().toString().take(8)}"
        val subPrefix = "nx_hp_${UUID.randomUUID().toString().take(8)}"
        val subDir = "nx_hd_${UUID.randomUUID().toString().take(8)}"
        val pendingSubs = mutableSetOf(subExact, subDir).apply {
            if (query.length >= 2) add(subPrefix)
        }
        val profilesByPub = linkedMapOf<String, NostrDirectoryProfile>()

        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val exactReq = JSONArray().apply {
                    put("REQ")
                    put(subExact)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(30078, 0)))
                        put("#t", JSONArray(listOf("nexo-h:$query")))
                        put("limit", 25)
                    })
                }
                webSocket.send(exactReq.toString())

                val dirReq = JSONArray().apply {
                    put("REQ")
                    put(subDir)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(30078)))
                        put("#t", JSONArray(listOf("nexo-dir")))
                        put("limit", 40)
                    })
                }
                webSocket.send(dirReq.toString())

                if (query.length >= 2) {
                    val pfx2 = query.take(2)
                    val pfxTags = if (query.length >= 3) {
                        listOf("nexo-p2:$pfx2", "nexo-p:${query.take(3)}")
                    } else {
                        listOf("nexo-p2:$pfx2")
                    }
                    val prefixReq = JSONArray().apply {
                        put("REQ")
                        put(subPrefix)
                        put(JSONObject().apply {
                            put("kinds", JSONArray(listOf(30078)))
                            put("#t", JSONArray(pfxTags))
                            put("limit", 40)
                        })
                    }
                    webSocket.send(prefixReq.toString())
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val arr = JSONArray(text)
                    when (arr.optString(0)) {
                        "EVENT" -> {
                            val ev = arr.optJSONObject(2) ?: return
                            val profile = parseDirectoryProfile(ev) ?: return
                            if (profile.handle.contains(query, ignoreCase = true) ||
                                profile.displayName.contains(rawQuery.trim().removePrefix("@"), ignoreCase = true)
                            ) {
                                synchronized(profilesByPub) {
                                    val prev = profilesByPub[profile.pubHex]
                                    if (prev == null || profile.createdAtSeconds >= prev.createdAtSeconds) {
                                        profilesByPub[profile.pubHex] = profile
                                    }
                                }
                            }
                        }
                        "EOSE", "CLOSED" -> {
                            val subId = arr.optString(1)
                            synchronized(pendingSubs) {
                                pendingSubs.remove(subId)
                                if (pendingSubs.isEmpty() && !done.isCompleted) {
                                    done.complete(Result.success(profilesByPub.values.toList()))
                                    webSocket.close(1000, "done")
                                }
                            }
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    if (profilesByPub.isNotEmpty()) {
                        done.complete(Result.success(profilesByPub.values.toList()))
                    } else {
                        done.complete(Result.failure(t))
                    }
                }
            }
        })

        val res = withTimeoutOrNull(6000L) { done.await() }
        if (res == null) {
            ws.cancel()
            return@withContext if (profilesByPub.isNotEmpty()) {
                Result.success(profilesByPub.values.toList())
            } else {
                Result.failure(Exception("Timeout recherche sur $normalized"))
            }
        }
        return@withContext res
    }

    suspend fun publishEvent(
        relayUrl: String,
        signedEvent: NostrSignedEvent
    ): Result<String> = withContext(Dispatchers.IO) {
        val normalized = normalizeRelayUrl(relayUrl)
        val eventId = signedEvent.id
        val done = CompletableDeferred<Result<String>>()

        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("[\"EVENT\",${signedEvent.toJsonString()}]")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val arr = JSONArray(text)
                    if (arr.optString(0) == "OK" && arr.optString(1) == eventId) {
                        val accepted = arr.optBoolean(2, false)
                        val reason = arr.optString(3, "")
                        if (!done.isCompleted) {
                            if (accepted) {
                                done.complete(Result.success(eventId))
                            } else {
                                done.complete(Result.failure(Exception(reason.ifBlank { "Refusé par le relais" })))
                            }
                        }
                        webSocket.close(1000, "ok")
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    done.complete(Result.failure(t))
                }
            }
        })

        val res = withTimeoutOrNull(6500L) { done.await() }
        if (res == null) {
            ws.cancel()
            return@withContext Result.failure(Exception("Relais $normalized n'a pas confirmé à temps"))
        }
        return@withContext res
    }

    private fun parseEnvelope(ev: JSONObject): NostrEncryptedEnvelope? {
        val id = ev.optString("id").takeIf { it.isNotBlank() } ?: return null
        val sender = ev.optString("pubkey").takeIf { it.length == 64 } ?: return null
        val content = ev.optString("content", "").takeIf { it.isNotBlank() } ?: return null
        val tags = ev.optJSONArray("tags") ?: JSONArray()
        var recipient = ""
        for (i in 0 until tags.length()) {
            val tag = tags.optJSONArray(i) ?: continue
            if (tag.optString(0) == "p") {
                recipient = tag.optString(1)
                break
            }
        }
        if (recipient.isBlank()) return null
        val createdAtMillis = ev.optLong("created_at", 0L) * 1000L
        return NostrEncryptedEnvelope(
            eventId = id,
            senderPubHex = sender,
            recipientPubHex = recipient,
            encryptedContent = content,
            createdAtMillis = createdAtMillis,
            isGiftWrapped = false
        )
    }

    private fun parseGiftWrapEnvelope(ev: JSONObject): NostrEncryptedEnvelope? {
        val id = ev.optString("id").takeIf { it.isNotBlank() } ?: return null
        val sender = ev.optString("pubkey").takeIf { it.length == 64 } ?: return null
        val content = ev.optString("content", "").takeIf { it.isNotBlank() } ?: return null
        val tags = ev.optJSONArray("tags") ?: JSONArray()
        var recipient = ""
        for (i in 0 until tags.length()) {
            val tag = tags.optJSONArray(i) ?: continue
            if (tag.optString(0) == "p") {
                recipient = tag.optString(1)
                break
            }
        }
        if (recipient.isBlank()) return null
        return NostrEncryptedEnvelope(
            eventId = id,
            senderPubHex = sender,
            recipientPubHex = recipient,
            encryptedContent = content,
            createdAtMillis = ev.optLong("created_at", 0L) * 1000L,
            isGiftWrapped = true,
            rawEventJson = ev
        )
    }

    internal fun parseDirectoryProfile(ev: JSONObject): NostrDirectoryProfile? {
        val pubHex = ev.optString("pubkey").takeIf { it.length == 64 }?.lowercase() ?: return null
        val content = ev.optString("content", "").trim()
        val json = runCatching { JSONObject(content) }.getOrNull() ?: return null
        val rawHandle = json.optString("handle", "")
            .ifBlank { json.optString("nexo_handle", "") }
            .ifBlank { json.optString("name", "") }
        val normHandle = HandleCodec.normalizeHandle(rawHandle)
        if (normHandle.isBlank()) return null

        val displayName = json.optString("display_name", "")
            .ifBlank { json.optString("name", "") }
            .ifBlank { "@$normHandle" }

        val avatarB64 = json.optString("avatar_b64", "").takeIf { it.isNotBlank() }

        return NostrDirectoryProfile(
            pubHex = pubHex,
            npub = NostrCrypto.hexToNpub(pubHex),
            handle = normHandle,
            displayName = displayName,
            createdAtSeconds = ev.optLong("created_at", 0L),
            avatarBase64 = avatarB64
        )
    }
}
