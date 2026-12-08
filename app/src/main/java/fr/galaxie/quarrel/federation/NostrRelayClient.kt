package fr.galaxie.quarrel.federation

import fr.galaxie.quarrel.crypto.HandleCodec
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.crypto.NostrSignedEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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

data class NostrEphemeralEvent(
    val eventId: String,
    val senderPubHex: String,
    val recipientPubHex: String,
    val encryptedContent: String,
    val createdAtMillis: Long
)

data class NostrDirectoryProfile(
    val pubHex: String,
    val npub: String,
    val handle: String,
    val displayName: String,
    val createdAtSeconds: Long,
    val avatarBase64: String? = null
)

data class RelayHealth(
    val consecutiveFailures: Int = 0,
    val cooldownUntilMs: Long = 0L,
    val lastSuccessAtMs: Long = 0L,
    val lastLatencyMs: Long = 300L
)

class NostrRelayClient(
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    companion object {
        private const val MIN_COOLDOWN_MS = 15_000L
        private const val MAX_COOLDOWN_MS = 120_000L

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .dispatcher(
                Dispatcher().apply {
                    maxRequests = 8
                    maxRequestsPerHost = 2
                }
            )
            .connectionPool(ConnectionPool(3, 45, TimeUnit.SECONDS))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build()
    }

    private val liveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private class LiveConnection(
        val relayUrl: String,
        val epoch: Long
    ) {
        @Volatile var webSocket: WebSocket? = null
        @Volatile var isOpen: Boolean = false
        @Volatile var stopped: Boolean = false
        var reconnectJob: Job? = null
        val pendingOk = ConcurrentHashMap<String, CompletableDeferred<Result<String>>>()
    }

    private val liveConnections = ConcurrentHashMap<String, LiveConnection>()
    private val relayHealthMap = ConcurrentHashMap<String, RelayHealth>()
    private val liveRotationCursor = AtomicInteger(0)
    private val liveEpoch = AtomicLong(0L)

    @Volatile private var activeLiveKey: String = ""
    @Volatile private var activeLiveRelayUrl: String? = null
    @Volatile private var configuredLiveUrls: List<String> = emptyList()
    @Volatile private var liveMyPubHex: String = ""
    @Volatile private var liveOnEnvelope: ((String, NostrEncryptedEnvelope) -> Unit)? = null
    @Volatile private var liveOnEphemeral: ((String, NostrEphemeralEvent) -> Unit)? = null

    fun recordRelaySuccess(
        relayUrl: String,
        latencyMs: Long = 300L,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val key = normalizeRelayUrl(relayUrl)
        val clampedLatency = latencyMs.coerceIn(10L, 15_000L)
        relayHealthMap[key] = RelayHealth(
            consecutiveFailures = 0,
            cooldownUntilMs = 0L,
            lastSuccessAtMs = nowMs,
            lastLatencyMs = clampedLatency
        )
    }

    fun recordRelayFailure(
        relayUrl: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val key = normalizeRelayUrl(relayUrl)
        val prev = relayHealthMap[key]
        val nextFailures = (prev?.consecutiveFailures ?: 0) + 1
        val cooldownMs = (MIN_COOLDOWN_MS shl (nextFailures - 1).coerceAtMost(3))
            .coerceAtMost(MAX_COOLDOWN_MS)
        relayHealthMap[key] = RelayHealth(
            consecutiveFailures = nextFailures,
            cooldownUntilMs = nowMs + cooldownMs,
            lastSuccessAtMs = prev?.lastSuccessAtMs ?: 0L,
            lastLatencyMs = prev?.lastLatencyMs ?: 5_000L
        )
    }

    fun isRelayHealthy(relayUrl: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val key = normalizeRelayUrl(relayUrl)
        val health = relayHealthMap[key] ?: return true
        return nowMs >= health.cooldownUntilMs
    }

    fun rankRelaysByHealth(
        urls: List<String>,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val normalized = urls.map { normalizeRelayUrl(it) }.distinct()
        if (normalized.size <= 1) return normalized
        val indexed = normalized.withIndex()
        val healthy = indexed
            .filter { nowMs >= (relayHealthMap[it.value]?.cooldownUntilMs ?: 0L) }
            .sortedWith(
                compareBy<IndexedValue<String>>(
                    { relayHealthMap[it.value]?.consecutiveFailures ?: 0 },
                    { relayHealthMap[it.value]?.lastLatencyMs ?: 300L },
                    { it.index }
                )
            )
            .map { it.value }
        val cooledDown = indexed
            .filter { nowMs < (relayHealthMap[it.value]?.cooldownUntilMs ?: 0L) }
            .sortedWith(
                compareBy<IndexedValue<String>>(
                    { relayHealthMap[it.value]?.cooldownUntilMs ?: Long.MAX_VALUE },
                    { relayHealthMap[it.value]?.consecutiveFailures ?: 0 },
                    { it.index }
                )
            )
            .map { it.value }
        return healthy + cooledDown
    }

    fun pickNextRoundRobinOrder(
        urls: List<String>,
        cursor: Int,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val normalized = urls.map { normalizeRelayUrl(it) }.distinct()
        if (normalized.size <= 1) return normalized
        val offset = ((cursor % normalized.size) + normalized.size) % normalized.size
        val rotated = List(normalized.size) { i -> normalized[(offset + i) % normalized.size] }
        val healthy = rotated.filter { isRelayHealthy(it, nowMs) }
        val cooledDown = rotated
            .filterNot { isRelayHealthy(it, nowMs) }
            .sortedBy { relayHealthMap[it]?.cooldownUntilMs ?: Long.MAX_VALUE }
        return healthy + cooledDown
    }

    fun getActiveLiveRelayUrl(): String? = activeLiveRelayUrl

    fun rotateLiveRelayIfUnhealthy(): String? {
        val urls = configuredLiveUrls
        val pubHex = liveMyPubHex
        val onEnv = liveOnEnvelope
        if (urls.isEmpty() || pubHex.length != 64 || onEnv == null) return null

        val currentUrl = activeLiveRelayUrl
        val currentConn = currentUrl?.let { liveConnections[it] }
        if (currentUrl != null &&
            currentConn != null &&
            !currentConn.stopped &&
            currentConn.isOpen &&
            isRelayHealthy(currentUrl)
        ) {
            return currentUrl
        }

        val candidates = pickNextRoundRobinOrder(urls, liveRotationCursor.incrementAndGet())
        val nextUrl = candidates.firstOrNull { it != currentUrl } ?: candidates.firstOrNull() ?: return null
        val epoch = liveEpoch.incrementAndGet()
        clearLiveConnections()
        val conn = LiveConnection(nextUrl, epoch)
        liveConnections[nextUrl] = conn
        activeLiveRelayUrl = nextUrl
        connectLiveRelay(conn, pubHex, onEnv, liveOnEphemeral, attempt = 0)
        return nextUrl
    }

    fun startLiveSubscriptions(
        relayUrls: List<String>,
        myPubHex: String,
        onEnvelope: (String, NostrEncryptedEnvelope) -> Unit,
        onEphemeral: ((String, NostrEphemeralEvent) -> Unit)? = null
    ) {
        val cleanPub = myPubHex.trim().lowercase()
        val normalizedUrls = relayUrls.map { normalizeRelayUrl(it) }.distinct()
        if (cleanPub.length != 64 || normalizedUrls.isEmpty()) {
            stopLiveSubscriptions()
            return
        }
        val newKey = "$cleanPub|${normalizedUrls.sorted().joinToString(",")}"
        val currentUrl = activeLiveRelayUrl
        val currentConn = currentUrl?.let { liveConnections[it] }
        val alreadyHealthy = activeLiveKey == newKey &&
            currentUrl != null &&
            currentUrl in normalizedUrls &&
            currentConn != null &&
            !currentConn.stopped &&
            isRelayHealthy(currentUrl)
        if (alreadyHealthy) return

        clearLiveConnections()
        val epoch = liveEpoch.incrementAndGet()
        activeLiveKey = newKey
        configuredLiveUrls = normalizedUrls
        liveMyPubHex = cleanPub
        liveOnEnvelope = onEnvelope
        liveOnEphemeral = onEphemeral

        // Keep only 1 persistent live WebSocket at a time to save RAM; automatically fails over to backups.
        val primaryUrl = rankRelaysByHealth(normalizedUrls).first()
        val conn = LiveConnection(primaryUrl, epoch)
        liveConnections[primaryUrl] = conn
        activeLiveRelayUrl = primaryUrl
        connectLiveRelay(conn, cleanPub, onEnvelope, onEphemeral)
    }

    fun stopLiveSubscriptions() {
        liveEpoch.incrementAndGet()
        activeLiveKey = ""
        activeLiveRelayUrl = null
        configuredLiveUrls = emptyList()
        liveMyPubHex = ""
        liveOnEnvelope = null
        liveOnEphemeral = null
        clearLiveConnections()
    }

    private fun clearLiveConnections() {
        val entries = liveConnections.values.toList()
        liveConnections.clear()
        for (conn in entries) {
            conn.stopped = true
            conn.isOpen = false
            conn.reconnectJob?.cancel()
            conn.pendingOk.values.forEach { d ->
                if (!d.isCompleted) d.complete(Result.failure(Exception("Connexion fermée")))
            }
            conn.pendingOk.clear()
            runCatching { conn.webSocket?.close(1000, "stop") }
            conn.webSocket = null
        }
    }

    private fun connectLiveRelay(
        conn: LiveConnection,
        myPubHex: String,
        onEnvelope: (String, NostrEncryptedEnvelope) -> Unit,
        onEphemeral: ((String, NostrEphemeralEvent) -> Unit)?,
        attempt: Int = 0
    ) {
        if (conn.stopped || conn.epoch != liveEpoch.get()) return
        val connectStartMs = System.currentTimeMillis()
        val request = Request.Builder().url(conn.relayUrl).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (conn.stopped || conn.epoch != liveEpoch.get()) {
                    webSocket.close(1000, "stopped")
                    return
                }
                recordRelaySuccess(conn.relayUrl, System.currentTimeMillis() - connectStartMs)
                conn.webSocket = webSocket
                conn.isOpen = true
                val nowSec = System.currentTimeMillis() / 1000L
                val subGw = "nx_live_gw_${UUID.randomUUID().toString().take(6)}"
                val subDm = "nx_live_dm_${UUID.randomUUID().toString().take(6)}"
                val subEph = "nx_live_eph_${UUID.randomUUID().toString().take(6)}"

                // Cover NIP-59 randomized created_at (-48h jitter) + real-time push
                val reqGw = JSONArray().apply {
                    put("REQ")
                    put(subGw)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(1059)))
                        put("#p", JSONArray(listOf(myPubHex)))
                        put("since", (nowSec - 180_000L).coerceAtLeast(0L))
                        put("limit", 200)
                    })
                }
                val reqDm = JSONArray().apply {
                    put("REQ")
                    put(subDm)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(4)))
                        put("#p", JSONArray(listOf(myPubHex)))
                        put("since", (nowSec - 3_600L).coerceAtLeast(0L))
                        put("limit", 80)
                    })
                }
                val reqEph = JSONArray().apply {
                    put("REQ")
                    put(subEph)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(24242)))
                        put("#p", JSONArray(listOf(myPubHex)))
                    })
                }
                webSocket.send(reqGw.toString())
                webSocket.send(reqDm.toString())
                webSocket.send(reqEph.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val arr = JSONArray(text)
                    when (arr.optString(0)) {
                        "EVENT" -> {
                            val ev = arr.optJSONObject(2) ?: return
                            when (ev.optInt("kind", -1)) {
                                1059 -> parseGiftWrapEnvelope(ev)?.let { onEnvelope(conn.relayUrl, it) }
                                4 -> parseEnvelope(ev)?.let { onEnvelope(conn.relayUrl, it) }
                                24242 -> parseEphemeralEvent(ev)?.let { onEphemeral?.invoke(conn.relayUrl, it) }
                            }
                        }
                        "OK" -> {
                            val eventId = arr.optString(1)
                            val accepted = arr.optBoolean(2, false)
                            val reason = arr.optString(3, "")
                            val deferred = conn.pendingOk.remove(eventId)
                            if (deferred != null && !deferred.isCompleted) {
                                if (accepted) {
                                    deferred.complete(Result.success(eventId))
                                } else {
                                    deferred.complete(Result.failure(Exception(reason.ifBlank { "Refusé par le relais" })))
                                }
                            }
                        }
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                conn.isOpen = false
                conn.webSocket = null
                failPendingOks(conn, "Relais déconnecté")
                if (code != 1000) {
                    recordRelayFailure(conn.relayUrl)
                }
                scheduleLiveFailoverOrReconnect(conn, myPubHex, onEnvelope, onEphemeral, attempt + 1)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                conn.isOpen = false
                conn.webSocket = null
                failPendingOks(conn, t.localizedMessage ?: "Erreur WebSocket")
                recordRelayFailure(conn.relayUrl)
                scheduleLiveFailoverOrReconnect(conn, myPubHex, onEnvelope, onEphemeral, attempt + 1)
            }
        })
        conn.webSocket = ws
    }

    private fun failPendingOks(conn: LiveConnection, reason: String) {
        val keys = conn.pendingOk.keys().toList()
        for (k in keys) {
            conn.pendingOk.remove(k)?.let { d ->
                if (!d.isCompleted) d.complete(Result.failure(Exception(reason)))
            }
        }
    }

    private fun scheduleLiveFailoverOrReconnect(
        conn: LiveConnection,
        myPubHex: String,
        onEnvelope: (String, NostrEncryptedEnvelope) -> Unit,
        onEphemeral: ((String, NostrEphemeralEvent) -> Unit)?,
        nextAttempt: Int
    ) {
        if (conn.stopped || conn.epoch != liveEpoch.get()) return
        conn.reconnectJob?.cancel()
        conn.reconnectJob = liveScope.launch {
            val urls = configuredLiveUrls
            val rotated = if (urls.size > 1) {
                pickNextRoundRobinOrder(urls, liveRotationCursor.incrementAndGet())
            } else {
                urls
            }
            val nextUrl = rotated.firstOrNull { it != conn.relayUrl && isRelayHealthy(it) }
                ?: rotated.firstOrNull { it != conn.relayUrl }
                ?: conn.relayUrl
            val switchingToHealthyBackup = nextUrl != conn.relayUrl && isRelayHealthy(nextUrl)
            val delayMs = if (switchingToHealthyBackup) {
                800L
            } else {
                (2_000L shl nextAttempt.coerceAtMost(3)).coerceAtMost(20_000L)
            }
            delay(delayMs)
            if (conn.stopped || conn.epoch != liveEpoch.get() || !isActive) return@launch

            if (nextUrl != conn.relayUrl) {
                conn.stopped = true
                liveConnections.remove(conn.relayUrl)
                val nextConn = LiveConnection(nextUrl, conn.epoch)
                liveConnections[nextUrl] = nextConn
                activeLiveRelayUrl = nextUrl
                connectLiveRelay(nextConn, myPubHex, onEnvelope, onEphemeral, attempt = 0)
            } else {
                connectLiveRelay(conn, myPubHex, onEnvelope, onEphemeral, nextAttempt)
            }
        }
    }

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
        myPubHex: String,
        sinceSeconds: Long? = null,
        giftWrapLimit: Int = 400,
        dmLimit: Int = 150
    ): Result<List<NostrEncryptedEnvelope>> = withContext(Dispatchers.IO) {
        if (myPubHex.isBlank()) return@withContext Result.success(emptyList())
        val startMs = System.currentTimeMillis()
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
                        if (sinceSeconds != null && sinceSeconds > 0L) put("since", sinceSeconds)
                        put("limit", giftWrapLimit)
                    })
                }
                val reqIn = JSONArray().apply {
                    put("REQ")
                    put(subInbox)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(4)))
                        put("#p", JSONArray(listOf(myPubHex)))
                        if (sinceSeconds != null && sinceSeconds > 0L) put("since", sinceSeconds)
                        put("limit", dmLimit)
                    })
                }
                val reqOut = JSONArray().apply {
                    put("REQ")
                    put(subSent)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(4)))
                        put("authors", JSONArray(listOf(myPubHex)))
                        if (sinceSeconds != null && sinceSeconds > 0L) put("since", sinceSeconds)
                        put("limit", dmLimit)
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
                recordRelaySuccess(normalized, System.currentTimeMillis() - startMs)
                Result.success(envelopes.values.toList())
            } else {
                recordRelayFailure(normalized)
                Result.failure(Exception("Timeout relais $normalized"))
            }
        }
        res.onSuccess {
            recordRelaySuccess(normalized, System.currentTimeMillis() - startMs)
        }.onFailure {
            recordRelayFailure(normalized)
        }
        return@withContext res
    }

    suspend fun fetchPrivateVault(
        relayUrl: String,
        myPubHex: String
    ): Result<Pair<Long, String>?> = withContext(Dispatchers.IO) {
        if (myPubHex.isBlank()) return@withContext Result.success(null)
        val normalized = normalizeRelayUrl(relayUrl)
        val done = CompletableDeferred<Result<Pair<Long, String>?>>()
        val subId = "nx_vlt_${UUID.randomUUID().toString().take(8)}"
        var best: Pair<Long, String>? = null

        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val req = JSONArray().apply {
                    put("REQ")
                    put(subId)
                    put(JSONObject().apply {
                        put("kinds", JSONArray(listOf(30078)))
                        put("authors", JSONArray(listOf(myPubHex.lowercase())))
                        put("#d", JSONArray(listOf("quarrel-vault")))
                        put("limit", 5)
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
                            val pub = ev.optString("pubkey").lowercase()
                            if (pub != myPubHex.lowercase()) return
                            if (ev.optInt("kind", -1) != 30078) return
                            val content = ev.optString("content", "")
                            if (content.isBlank()) return
                            val createdAt = ev.optLong("created_at", 0L)
                            synchronized(done) {
                                if (best == null || createdAt >= best!!.first) {
                                    best = createdAt to content
                                }
                            }
                        }
                        "EOSE", "CLOSED" -> {
                            if (!done.isCompleted) {
                                done.complete(Result.success(best))
                                webSocket.close(1000, "done")
                            }
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    if (best != null) {
                        done.complete(Result.success(best))
                    } else {
                        done.complete(Result.failure(t))
                    }
                }
            }
        })

        val res = withTimeoutOrNull(5500L) { done.await() }
        if (res == null) {
            ws.cancel()
            return@withContext if (best != null) Result.success(best) else Result.failure(Exception("Timeout coffre $normalized"))
        }
        return@withContext res
    }

    internal fun resolveEffectiveProfiles(
        profileEvents: List<JSONObject>,
        deletionEvents: List<JSONObject>
    ): List<NostrDirectoryProfile> {
        val deletedATagLatest = mutableMapOf<String, Long>()
        for (delEv in deletionEvents) {
            if (delEv.optInt("kind", -1) != 5) continue
            val pub = delEv.optString("pubkey").lowercase()
            if (pub.length != 64) continue
            val createdAt = delEv.optLong("created_at", 0L)
            val tags = delEv.optJSONArray("tags") ?: continue
            for (i in 0 until tags.length()) {
                val tag = tags.optJSONArray(i) ?: continue
                if (tag.optString(0) == "a") {
                    val aVal = tag.optString(1).lowercase()
                    if (aVal.startsWith("30078:$pub:")) {
                        val prev = deletedATagLatest[aVal] ?: -1L
                        if (createdAt > prev) {
                            deletedATagLatest[aVal] = createdAt
                        }
                    }
                }
            }
        }

        val byAuthor = profileEvents.groupBy { it.optString("pubkey").lowercase() }
        val resolved = mutableListOf<NostrDirectoryProfile>()
        for ((pub, events) in byAuthor) {
            if (pub.length != 64) continue
            val kind30078 = events.filter { ev ->
                if (ev.optInt("kind", -1) != 30078) return@filter false
                val tags = ev.optJSONArray("tags") ?: return@filter true
                var dTag = ""
                for (i in 0 until tags.length()) {
                    val t = tags.optJSONArray(i) ?: continue
                    if (t.optString(0) == "d") {
                        dTag = t.optString(1)
                        break
                    }
                }
                dTag.isBlank() || dTag == "nexo-profile"
            }
            val candidatePool = kind30078.ifEmpty { events.filter { it.optInt("kind", -1) == 0 } }
            val latestEv = candidatePool.maxWithOrNull(
                compareBy<JSONObject> { it.optLong("created_at", 0L) }
                    .thenBy { it.optString("id") }
            ) ?: continue

            if (latestEv.optInt("kind", -1) == 30078) {
                val delAt = deletedATagLatest["30078:$pub:nexo-profile"]
                if (delAt != null && delAt >= latestEv.optLong("created_at", 0L)) {
                    continue
                }
            }

            parseDirectoryProfile(latestEv)?.let { resolved.add(it) }
        }
        return resolved.sortedByDescending { it.createdAtSeconds }
    }

    private suspend fun queryDirectoryAuthorsAndResolve(
        relayUrl: String,
        initialFilters: List<JSONObject>,
        timeoutMs: Long = 6500L
    ): Result<List<NostrDirectoryProfile>> = withContext(Dispatchers.IO) {
        if (initialFilters.isEmpty()) return@withContext Result.success(emptyList())
        val normalized = normalizeRelayUrl(relayUrl)
        val done = CompletableDeferred<Result<List<NostrDirectoryProfile>>>()
        val subId = "nx_dir_${UUID.randomUUID().toString().take(8)}"
        val subLatest = "nx_dl_${UUID.randomUUID().toString().take(8)}"
        val subDel = "nx_dd_${UUID.randomUUID().toString().take(8)}"
        val rawEvents = mutableListOf<JSONObject>()
        val deletionEvents = mutableListOf<JSONObject>()
        val authorSet = linkedSetOf<String>()
        val phaseTwoPendingSubs = mutableSetOf<String>()
        var phaseOneDone = false

        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val req = JSONArray().apply {
                    put("REQ")
                    put(subId)
                    for (f in initialFilters) {
                        put(f)
                    }
                }
                webSocket.send(req.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val arr = JSONArray(text)
                    when (arr.optString(0)) {
                        "EVENT" -> {
                            val ev = arr.optJSONObject(2) ?: return
                            val kind = ev.optInt("kind", -1)
                            val pub = ev.optString("pubkey").lowercase()
                            synchronized(rawEvents) {
                                if (kind == 5) {
                                    deletionEvents.add(ev)
                                } else if (kind == 30078 || kind == 0) {
                                    rawEvents.add(ev)
                                    if (pub.length == 64) authorSet.add(pub)
                                }
                            }
                        }
                        "EOSE", "CLOSED" -> {
                            val sId = arr.optString(1)
                            synchronized(rawEvents) {
                                if (sId == subId && !phaseOneDone) {
                                    phaseOneDone = true
                                    if (authorSet.isEmpty()) {
                                        if (!done.isCompleted) {
                                            done.complete(Result.success(emptyList()))
                                            webSocket.close(1000, "done")
                                        }
                                    } else {
                                        val authorsArr = JSONArray(authorSet.toList())
                                        phaseTwoPendingSubs.add(subLatest)
                                        phaseTwoPendingSubs.add(subDel)
                                        webSocket.send(JSONArray().apply {
                                            put("REQ")
                                            put(subLatest)
                                            put(JSONObject().apply {
                                                put("kinds", JSONArray(listOf(30078)))
                                                put("authors", authorsArr)
                                                put("#d", JSONArray(listOf("nexo-profile")))
                                                put("limit", authorSet.size * 3)
                                            })
                                        }.toString())
                                        webSocket.send(JSONArray().apply {
                                            put("REQ")
                                            put(subDel)
                                            put(JSONObject().apply {
                                                put("kinds", JSONArray(listOf(5)))
                                                put("authors", authorsArr)
                                                put("limit", authorSet.size * 3)
                                            })
                                        }.toString())
                                    }
                                } else if (sId in phaseTwoPendingSubs) {
                                    phaseTwoPendingSubs.remove(sId)
                                    if (phaseTwoPendingSubs.isEmpty() && !done.isCompleted) {
                                        done.complete(
                                            Result.success(resolveEffectiveProfiles(rawEvents, deletionEvents))
                                        )
                                        webSocket.close(1000, "done")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    val snapshot = synchronized(rawEvents) {
                        if (rawEvents.isNotEmpty()) resolveEffectiveProfiles(rawEvents, deletionEvents) else null
                    }
                    if (snapshot != null) {
                        done.complete(Result.success(snapshot))
                    } else {
                        done.complete(Result.failure(t))
                    }
                }
            }
        })

        val res = withTimeoutOrNull(timeoutMs) { done.await() }
        if (res == null) {
            ws.cancel()
            val snapshot = synchronized(rawEvents) {
                if (rawEvents.isNotEmpty()) resolveEffectiveProfiles(rawEvents, deletionEvents) else null
            }
            return@withContext if (snapshot != null) {
                Result.success(snapshot)
            } else {
                Result.failure(Exception("Timeout annuaire $normalized"))
            }
        }
        return@withContext res
    }

    /**
     * Fetches recent active public Quarrel directory profiles (#t = nexo-dir),
     * verifying latest nexo-profile state and kind-5 deletions so released handles do not linger.
     */
    suspend fun fetchDirectoryProfiles(
        relayUrl: String,
        limit: Int = 35
    ): Result<List<NostrDirectoryProfile>> {
        val filter = JSONObject().apply {
            put("kinds", JSONArray(listOf(30078)))
            put("#t", JSONArray(listOf("nexo-dir")))
            put("limit", limit)
        }
        return queryDirectoryAuthorsAndResolve(relayUrl, listOf(filter))
    }

    suspend fun findExactHandleProfiles(
        relayUrl: String,
        rawHandle: String
    ): Result<List<NostrDirectoryProfile>> {
        val norm = HandleCodec.normalizeHandle(rawHandle)
        if (norm.isBlank()) return Result.success(emptyList())
        val filter = JSONObject().apply {
            put("kinds", JSONArray(listOf(30078)))
            put("#t", JSONArray(listOf("nexo-h:$norm")))
            put("limit", 25)
        }
        return queryDirectoryAuthorsAndResolve(relayUrl, listOf(filter)).map { list ->
            list.filter { it.handle.equals(norm, ignoreCase = true) }
        }
    }

    suspend fun searchProfilesByHandle(
        relayUrl: String,
        rawQuery: String
    ): Result<List<NostrDirectoryProfile>> {
        val norm = HandleCodec.normalizeHandle(rawQuery)
        if (norm.isBlank()) return fetchDirectoryProfiles(relayUrl)
        val filters = buildList {
            add(JSONObject().apply {
                put("kinds", JSONArray(listOf(30078)))
                put("#t", JSONArray(listOf("nexo-h:$norm")))
                put("limit", 25)
            })
            if (norm.length >= 3) {
                add(JSONObject().apply {
                    put("kinds", JSONArray(listOf(30078)))
                    put("#t", JSONArray(listOf("nexo-p:${norm.take(3)}")))
                    put("limit", 35)
                })
            }
            if (norm.length >= 2) {
                add(JSONObject().apply {
                    put("kinds", JSONArray(listOf(30078)))
                    put("#t", JSONArray(listOf("nexo-p2:${norm.take(2)}")))
                    put("limit", 35)
                })
            }
            add(JSONObject().apply {
                put("kinds", JSONArray(listOf(30078)))
                put("#t", JSONArray(listOf("nexo-dir")))
                put("limit", 50)
            })
        }
        val cleanLower = rawQuery.trim().lowercase()
        return queryDirectoryAuthorsAndResolve(relayUrl, filters).map { list ->
            list.filter { p ->
                p.handle.contains(norm, ignoreCase = true) ||
                    p.displayName.lowercase().contains(cleanLower) ||
                    HandleCodec.normalizeHandle(p.displayName).contains(norm, ignoreCase = true)
            }
        }
    }

    suspend fun fetchProfileByPubHex(
        relayUrl: String,
        pubHex: String
    ): Result<NostrDirectoryProfile?> = withContext(Dispatchers.IO) {
        val cleanHex = pubHex.trim().lowercase()
        if (cleanHex.length != 64) return@withContext Result.success(null)
        val normalized = normalizeRelayUrl(relayUrl)
        val done = CompletableDeferred<Result<NostrDirectoryProfile?>>()
        val subId = "nx_prof_${UUID.randomUUID().toString().take(8)}"
        val events = mutableListOf<JSONObject>()

        val request = Request.Builder().url(normalized).build()
        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val filter30078 = JSONObject().apply {
                    put("kinds", JSONArray(listOf(30078)))
                    put("authors", JSONArray(listOf(cleanHex)))
                    put("#d", JSONArray(listOf("nexo-profile")))
                    put("limit", 4)
                }
                val filterKind0 = JSONObject().apply {
                    put("kinds", JSONArray(listOf(0)))
                    put("authors", JSONArray(listOf(cleanHex)))
                    put("limit", 4)
                }
                webSocket.send(JSONArray().apply {
                    put("REQ")
                    put(subId)
                    put(filter30078)
                    put(filterKind0)
                }.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val arr = JSONArray(text)
                    when (arr.optString(0)) {
                        "EVENT" -> {
                            val ev = arr.optJSONObject(2) ?: return
                            if (ev.optString("pubkey").equals(cleanHex, ignoreCase = true)) {
                                synchronized(events) { events.add(ev) }
                            }
                        }
                        "EOSE", "CLOSED" -> {
                            if (arr.optString(1) == subId && !done.isCompleted) {
                                val resolved = synchronized(events) { pickBestAuthorProfile(events) }
                                done.complete(Result.success(resolved))
                                webSocket.close(1000, "done")
                            }
                        }
                    }
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!done.isCompleted) {
                    val resolved = synchronized(events) { pickBestAuthorProfile(events) }
                    if (resolved != null) {
                        done.complete(Result.success(resolved))
                    } else {
                        done.complete(Result.failure(t))
                    }
                }
            }
        })

        val res = withTimeoutOrNull(4000L) { done.await() }
        if (res == null) {
            ws.cancel()
            val resolved = synchronized(events) { pickBestAuthorProfile(events) }
            return@withContext if (resolved != null) {
                Result.success(resolved)
            } else {
                Result.failure(Exception("Timeout profil $normalized"))
            }
        }
        res
    }

    private fun pickBestAuthorProfile(events: List<JSONObject>): NostrDirectoryProfile? {
        if (events.isEmpty()) return null
        val sorted = events.sortedWith(
            compareByDescending<JSONObject> { it.optInt("kind", -1) == 30078 }
                .thenByDescending { it.optLong("created_at", 0L) }
                .thenByDescending { it.optString("id") }
        )
        for (ev in sorted) {
            parseAuthorProfileEvent(ev)?.let { return it }
        }
        return null
    }

    suspend fun publishEvent(
        relayUrl: String,
        signedEvent: NostrSignedEvent
    ): Result<String> = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val normalized = normalizeRelayUrl(relayUrl)
        val eventId = signedEvent.id

        // Reuse already-open persistent live socket when ready for lowest latency and zero extra RAM
        val liveConn = liveConnections[normalized]
        val liveWs = liveConn?.takeIf { !it.stopped && it.isOpen }?.webSocket
        if (liveConn != null && liveWs != null) {
            val deferred = CompletableDeferred<Result<String>>()
            liveConn.pendingOk[eventId] = deferred
            val queued = runCatching {
                liveWs.send("[\"EVENT\",${signedEvent.toJsonString()}]")
            }.getOrDefault(false)
            if (queued) {
                val res = withTimeoutOrNull(4500L) { deferred.await() }
                liveConn.pendingOk.remove(eventId)
                if (res != null && res.isSuccess) {
                    recordRelaySuccess(normalized, System.currentTimeMillis() - startMs)
                    return@withContext res
                }
                if (res != null && res.isFailure && liveConn.isOpen) {
                    val msg = res.exceptionOrNull()?.message.orEmpty()
                    if (msg != "Relais déconnecté" && msg != "Connexion fermée") {
                        return@withContext res
                    }
                }
            } else {
                liveConn.pendingOk.remove(eventId)
            }
        }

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

        val res = withTimeoutOrNull(6000L) { done.await() }
        if (res == null) {
            ws.cancel()
            recordRelayFailure(normalized)
            return@withContext Result.failure(Exception("Relais $normalized n'a pas confirmé à temps"))
        }
        res.onSuccess {
            recordRelaySuccess(normalized, System.currentTimeMillis() - startMs)
        }.onFailure {
            // Only mark transport/network failure if WebSocket failed (not protocol rejection)
            val msg = it.message.orEmpty()
            if (msg.contains("timeout", ignoreCase = true) ||
                msg.contains("connect", ignoreCase = true) ||
                msg.contains("reset", ignoreCase = true)
            ) {
                recordRelayFailure(normalized)
            }
        }
        return@withContext res
    }

    fun publishEphemeralFast(
        relayUrl: String,
        signedEvent: NostrSignedEvent
    ): Boolean {
        val normalized = normalizeRelayUrl(relayUrl)
        val liveConn = liveConnections[normalized]
        val liveWs = liveConn?.takeIf { !it.stopped && it.isOpen }?.webSocket ?: return false
        return runCatching {
            liveWs.send("[\"EVENT\",${signedEvent.toJsonString()}]")
        }.getOrDefault(false)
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

    private fun parseEphemeralEvent(ev: JSONObject): NostrEphemeralEvent? {
        val id = ev.optString("id").takeIf { it.isNotBlank() } ?: return null
        val sender = ev.optString("pubkey").takeIf { it.length == 64 }?.lowercase() ?: return null
        val content = ev.optString("content", "").takeIf { it.isNotBlank() } ?: return null
        val tags = ev.optJSONArray("tags") ?: JSONArray()
        var recipient = ""
        for (i in 0 until tags.length()) {
            val tag = tags.optJSONArray(i) ?: continue
            if (tag.optString(0) == "p") {
                recipient = tag.optString(1).lowercase()
                break
            }
        }
        if (recipient.isBlank()) return null
        return NostrEphemeralEvent(
            eventId = id,
            senderPubHex = sender,
            recipientPubHex = recipient,
            encryptedContent = content,
            createdAtMillis = ev.optLong("created_at", 0L) * 1000L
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

    private fun parseAuthorProfileEvent(ev: JSONObject): NostrDirectoryProfile? {
        val pubHex = ev.optString("pubkey").takeIf { it.length == 64 }?.lowercase() ?: return null
        val content = ev.optString("content", "").trim()
        if (content.isBlank()) return null
        val json = runCatching { JSONObject(content) }.getOrNull() ?: return null
        val rawHandle = json.optString("handle", "")
            .ifBlank { json.optString("nexo_handle", "") }
            .ifBlank { json.optString("username", "") }
        val normHandle = HandleCodec.normalizeHandle(rawHandle)
        val displayName = json.optString("display_name", "")
            .ifBlank { json.optString("name", "") }
            .ifBlank { if (normHandle.isNotBlank()) "@$normHandle" else "" }
            .trim()
        if (displayName.isBlank() && normHandle.isBlank()) return null
        val avatarB64 = json.optString("avatar_b64", "")
            .ifBlank { json.optString("picture", "") }
            .takeIf { it.isNotBlank() && !it.startsWith("http", ignoreCase = true) }

        return NostrDirectoryProfile(
            pubHex = pubHex,
            npub = NostrCrypto.hexToNpub(pubHex),
            handle = normHandle,
            displayName = displayName.ifBlank { "@$normHandle" },
            createdAtSeconds = ev.optLong("created_at", 0L),
            avatarBase64 = avatarB64
        )
    }
}
