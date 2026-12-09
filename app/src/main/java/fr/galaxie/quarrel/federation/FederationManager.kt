package fr.galaxie.quarrel.federation

import android.graphics.Bitmap
import android.util.Base64
import fr.galaxie.quarrel.camera.PhotoProcessor
import fr.galaxie.quarrel.crypto.HandleCodec
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.crypto.NostrSignedEvent
import fr.galaxie.quarrel.data.local.GroupAutoAddPolicy
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.data.local.ServerStatus
import fr.galaxie.quarrel.data.local.ServerType
import fr.galaxie.quarrel.data.repository.NexoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class FederationSyncState(
    val isSyncing: Boolean = false,
    val summaryMessage: String = "Aucun serveur privé configuré",
    val activeServerCount: Int = 0
)

class FederationManager(
    private val repository: NexoRepository,
    private val nostrClient: NostrRelayClient = NostrRelayClient(),
    private val mastodonClient: MastodonClient = MastodonClient()
) {
    companion object {
        // Safe NIP-44 limit: inner rumor <= 39,500B pads to <= 40,960B -> seal b64 <= ~54.7KB + JSON wrapper < 65,535B
        internal const val MAX_GIFT_WRAP_RUMOR_BYTES = 39_500
        private const val MAX_DEDUP_ENTRIES = 4_000
    }

    private val _syncState = MutableStateFlow(FederationSyncState())
    val syncState: StateFlow<FederationSyncState> = _syncState.asStateFlow()

    private val liveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ingestMutex = Mutex()
    private val syncMutex = Mutex()
    private val nostrSyncCursor = AtomicInteger(0)
    private val dedupLock = Any()
    private val seenOuterEventIds = LinkedHashMap<String, Boolean>(512, 0.75f, true)
    private val seenInnerActionKeys = LinkedHashMap<String, Boolean>(512, 0.75f, true)
    @Volatile private var lastVaultCheckAtMs: Long = 0L

    @Volatile
    var onCallPacketReceived: ((senderPubHex: String, json: JSONObject) -> Unit)? = null

    @Volatile
    private var pendingOAuthServerId: String? = null

    @Volatile
    private var lastPublishedHandleKey: String? = null

    suspend fun addNostrRelay(rawUrl: String): Result<ServerEntity> = withContext(Dispatchers.IO) {
        val normalized = nostrClient.normalizeRelayUrl(rawUrl)
        val existing = repository.getServerByUrl(normalized)
        if (existing != null) {
            return@withContext Result.failure(IllegalArgumentException("Ce serveur est déjà ajouté : $normalized"))
        }

        val probe = nostrClient.probeRelay(normalized)
        val info = probe.getOrNull()
        val server = ServerEntity(
            id = UUID.randomUUID().toString(),
            type = ServerType.NOSTR,
            url = normalized,
            name = info?.name ?: normalized.removePrefix("wss://").removePrefix("ws://"),
            description = "Stockage privé chiffré (amis validés uniquement)",
            enabled = true,
            status = if (probe.isSuccess) ServerStatus.CONNECTED else ServerStatus.ERROR,
            lastError = probe.exceptionOrNull()?.localizedMessage,
            lastSyncAt = if (probe.isSuccess) System.currentTimeMillis() else 0L
        )
        repository.upsertServer(server)
        syncAllServers()
        Result.success(server)
    }

    suspend fun addMastodonServer(rawUrl: String): Result<ServerEntity> = withContext(Dispatchers.IO) {
        val normalized = mastodonClient.normalizeBaseUrl(rawUrl)
        val existing = repository.getServerByUrl(normalized)
        if (existing != null) {
            return@withContext Result.failure(IllegalArgumentException("Ce serveur est déjà ajouté : $normalized"))
        }

        val probe = mastodonClient.probeInstance(normalized)
        val info = probe.getOrNull()
        val server = ServerEntity(
            id = UUID.randomUUID().toString(),
            type = ServerType.MASTODON,
            url = normalized,
            name = info?.title ?: normalized.removePrefix("https://").removePrefix("http://"),
            description = "Serveur Mastodon privé (conversations & amis uniquement)",
            enabled = true,
            status = if (probe.isSuccess) ServerStatus.CONNECTED else ServerStatus.ERROR,
            lastError = probe.exceptionOrNull()?.localizedMessage,
            lastSyncAt = if (probe.isSuccess) System.currentTimeMillis() else 0L
        )
        repository.upsertServer(server)
        syncAllServers()
        Result.success(server)
    }

    suspend fun testServerConnection(server: ServerEntity): Result<String> = withContext(Dispatchers.IO) {
        repository.updateServerStatus(server.id, ServerStatus.CONNECTING, null)
        val result = when (server.type) {
            ServerType.NOSTR -> nostrClient.probeRelay(server.url).map { it.name }
            ServerType.MASTODON -> mastodonClient.probeInstance(server.url).map { it.title }
            else -> Result.failure(IllegalStateException("Type inconnu"))
        }
        result.onSuccess {
            repository.updateServerStatus(server.id, ServerStatus.CONNECTED, null)
        }.onFailure { err ->
            repository.updateServerStatus(server.id, ServerStatus.ERROR, err.localizedMessage)
        }
        result
    }

    /**
     * Enforces unique username across local peers and connected Nostr relays.
     */
    suspend fun checkHandleAvailability(rawHandle: String): Result<String> = withContext(Dispatchers.IO) {
        val norm = HandleCodec.normalizeHandle(rawHandle)
        if (norm.length < 2) {
            return@withContext Result.failure(
                IllegalArgumentException("Choisis un nom d'utilisateur d'au moins 2 caractères.")
            )
        }
        val me = repository.getOrCreateIdentity()
        if (repository.isHandleTakenLocally(norm, me.nostrPublicKeyHex)) {
            return@withContext Result.failure(
                IllegalStateException("Le nom d'utilisateur \"$norm\" est déjà pris.")
            )
        }

        repository.ensureDefaultFreeEncryptedServersSeeded()
        val relays = orderRelaysForWrite(
            repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        )
        if (relays.isEmpty()) return@withContext Result.success(norm)

        var anyRelaySuccess = false
        val candidates = mutableListOf<NostrDirectoryProfile>()
        for (relay in relays) {
            val res = nostrClient.findExactHandleProfiles(relay.url, norm)
            res.onSuccess { list ->
                anyRelaySuccess = true
                candidates.addAll(list)
            }
            val earlyMatch = candidates
                .filter { it.handle.equals(norm, ignoreCase = true) }
                .minByOrNull { it.createdAtSeconds }
            if (earlyMatch != null && !earlyMatch.pubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)) {
                return@withContext Result.failure(
                    IllegalStateException("Le nom d'utilisateur \"$norm\" est déjà utilisé par ${earlyMatch.displayName}.")
                )
            }
        }

        val otherClaimant = candidates
            .filter { it.handle.equals(norm, ignoreCase = true) }
            .minByOrNull { it.createdAtSeconds }

        if (otherClaimant != null && !otherClaimant.pubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)) {
            return@withContext Result.failure(
                IllegalStateException("Le nom d'utilisateur \"$norm\" est déjà utilisé par ${otherClaimant.displayName}.")
            )
        }
        if (!anyRelaySuccess) {
            return@withContext Result.failure(
                IllegalStateException("Impossible de vérifier la disponibilité : serveurs injoignables.")
            )
        }
        Result.success(norm)
    }

    private fun compressVaultPayload(rawJson: String): String {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gzip ->
            gzip.write(rawJson.toByteArray(StandardCharsets.UTF_8))
        }
        return "gz1:" + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun decompressVaultPayload(decoded: String): String {
        if (!decoded.startsWith("gz1:")) return decoded
        return runCatching {
            val bytes = Base64.decode(decoded.removePrefix("gz1:"), Base64.DEFAULT)
            GZIPInputStream(ByteArrayInputStream(bytes)).use { gzip ->
                String(gzip.readBytes(), StandardCharsets.UTF_8)
            }
        }.getOrDefault(decoded)
    }

    /**
     * Encrypts and publishes account profile, settings, friends, and groups as a private replaceable
     * NIP-44 kind-30078 event ("quarrel-vault") so signing into another device restores everything.
     */
    suspend fun publishCloudVault(): Int = withContext(Dispatchers.IO) {
        val me = repository.getOrCreateIdentity()
        if (!me.isOnboarded || me.nostrPrivateKeyHex.isBlank() || me.nostrPublicKeyHex.isBlank()) {
            return@withContext 0
        }
        repository.ensureDefaultFreeEncryptedServersSeeded()
        val relays = orderRelaysForWrite(
            repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        )
        if (relays.isEmpty()) return@withContext 0

        val rawJson = repository.buildEncryptedVaultPayloadJson()
        val compact = compressVaultPayload(rawJson)
        val payloadToEncrypt = if (compact.toByteArray(StandardCharsets.UTF_8).size <= 64_000) {
            compact
        } else {
            rawJson.take(64_000)
        }
        val encrypted = runCatching {
            NostrCrypto.nip44Encrypt(me.nostrPrivateKeyHex, me.nostrPublicKeyHex, payloadToEncrypt)
        }.getOrNull() ?: return@withContext 0

        val ev = NostrCrypto.createSignedEvent(
            privateKeyHex = me.nostrPrivateKeyHex,
            kind = 30078,
            content = encrypted,
            tags = listOf(listOf("d", "quarrel-vault"))
        )

        var okCount = 0
        for (relay in relays) {
            if (nostrClient.publishEvent(relay.url, ev).isSuccess) {
                okCount++
            }
        }

        if (okCount > 0) {
            repository.setLastVaultSyncAt(ev.createdAt)
        }
        okCount
    }

    suspend fun syncCloudVault(): Boolean = withContext(Dispatchers.IO) {
        val me = repository.getOrCreateIdentity()
        if (!me.isOnboarded || me.nostrPrivateKeyHex.isBlank() || me.nostrPublicKeyHex.isBlank()) {
            return@withContext false
        }
        val relays = orderRelaysForWrite(
            repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        )
        if (relays.isEmpty()) return@withContext false

        var best: Pair<Long, String>? = null
        for (relay in relays) {
            val candidate = nostrClient.fetchPrivateVault(relay.url, me.nostrPublicKeyHex).getOrNull()
            if (candidate != null && (best == null || candidate.first > best.first)) {
                best = candidate
            }
        }
        val winning = best ?: return@withContext false
        val localPeersEmpty = repository.getAllPeersIncludingGroupsOnce().isEmpty()
        if (winning.first <= me.lastVaultSyncAt && !localPeersEmpty) {
            return@withContext false
        }

        val decrypted = NostrCrypto.nip44Decrypt(me.nostrPrivateKeyHex, me.nostrPublicKeyHex, winning.second)
            ?: return@withContext false
        val jsonStr = decompressVaultPayload(decrypted)
        repository.applyEncryptedVaultPayloadJson(jsonStr, winning.first)
    }

    private data class DecryptedIncoming(
        val eventId: String,
        val senderPubHex: String,
        val recipientPubHex: String,
        val plaintext: String,
        val createdAtMillis: Long,
        val serverUrl: String
    )

    private fun isOuterSeen(key: String): Boolean = synchronized(dedupLock) {
        seenOuterEventIds.containsKey(key)
    }

    private fun markOuterSeen(key: String) = synchronized(dedupLock) {
        seenOuterEventIds[key] = true
        while (seenOuterEventIds.size > MAX_DEDUP_ENTRIES) {
            val oldest = seenOuterEventIds.entries.firstOrNull()?.key ?: break
            seenOuterEventIds.remove(oldest)
        }
    }

    private fun tryClaimInnerAction(key: String): Boolean = synchronized(dedupLock) {
        if (seenInnerActionKeys.containsKey(key)) return@synchronized false
        seenInnerActionKeys[key] = true
        while (seenInnerActionKeys.size > MAX_DEDUP_ENTRIES) {
            val oldest = seenInnerActionKeys.entries.firstOrNull()?.key ?: break
            seenInnerActionKeys.remove(oldest)
        }
        true
    }

    suspend fun startLiveListening() = withContext(Dispatchers.IO) {
        repository.ensureDefaultFreeEncryptedServersSeeded()
        val me = repository.getOrCreateIdentity()
        if (!me.isOnboarded || me.nostrPrivateKeyHex.isBlank() || me.nostrPublicKeyHex.isBlank()) {
            nostrClient.stopLiveSubscriptions()
            return@withContext
        }
        val relays = repository.getEnabledServersOnce()
            .filter { it.type == ServerType.NOSTR }
            .map { it.url }
        if (relays.isEmpty()) {
            nostrClient.stopLiveSubscriptions()
            return@withContext
        }
        nostrClient.startLiveSubscriptions(
            relayUrls = relays,
            myPubHex = me.nostrPublicKeyHex,
            onEnvelope = { relayUrl, env ->
                liveScope.launch {
                    val currentMe = repository.getOrCreateIdentity()
                    if (currentMe.nostrPrivateKeyHex.isBlank()) return@launch
                    val decrypted = decryptSingleEnvelope(currentMe.nostrPrivateKeyHex, currentMe.nostrPublicKeyHex, relayUrl, env)
                        ?: return@launch
                    val outerKey = "${currentMe.nostrPublicKeyHex.lowercase()}:${env.eventId}"
                    val processedCleanly = ingestMutex.withLock {
                        if (isOuterSeen(outerKey)) return@withLock true
                        processDecryptedIncoming(currentMe, decrypted).also { cached ->
                            if (cached) markOuterSeen(outerKey)
                        }
                    }
                    if (!processedCleanly) {
                        // Pending peer skipped: do not permanently mark seen so approving immediately picks it up
                    }
                }
            },
            onEphemeral = { _, eph ->
                liveScope.launch {
                    val currentMe = repository.getOrCreateIdentity()
                    if (currentMe.nostrPrivateKeyHex.isBlank()) return@launch
                    val plain = NostrCrypto.nip44Decrypt(
                        currentMe.nostrPrivateKeyHex,
                        eph.senderPubHex,
                        eph.encryptedContent
                    ) ?: return@launch
                    val json = runCatching { JSONObject(plain) }.getOrNull() ?: return@launch
                    val nxType = json.optString("nx")
                    if (nxType.startsWith("call_")) {
                        onCallPacketReceived?.invoke(eph.senderPubHex.lowercase(), json)
                    }
                }
            }
        )
    }

    fun stopLiveListening() {
        nostrClient.stopLiveSubscriptions()
    }

    private fun decryptSingleEnvelope(
        myPrivHex: String,
        myPubHex: String,
        serverUrl: String,
        env: NostrEncryptedEnvelope
    ): DecryptedIncoming? {
        return if (env.isGiftWrapped && env.rawEventJson != null) {
            val unwrapped = NostrCrypto.unwrapGiftWrap(myPrivHex, env.rawEventJson) ?: return null
            DecryptedIncoming(
                eventId = unwrapped.eventId,
                senderPubHex = unwrapped.senderPubHex,
                recipientPubHex = unwrapped.recipientPubHex.ifBlank { myPubHex.lowercase() },
                plaintext = unwrapped.content,
                createdAtMillis = unwrapped.createdAtMillis,
                serverUrl = serverUrl
            )
        } else {
            val isMine = env.senderPubHex.equals(myPubHex, ignoreCase = true)
            val otherHex = if (isMine) env.recipientPubHex else env.senderPubHex
            val plain = NostrCrypto.nip04Decrypt(myPrivHex, otherHex, env.encryptedContent) ?: return null
            DecryptedIncoming(
                eventId = env.eventId,
                senderPubHex = env.senderPubHex.lowercase(),
                recipientPubHex = env.recipientPubHex.lowercase(),
                plaintext = plain,
                createdAtMillis = env.createdAtMillis,
                serverUrl = serverUrl
            )
        }
    }

    private fun orderRelaysForWrite(relays: List<ServerEntity>): List<ServerEntity> {
        if (relays.size <= 1) return relays
        val byNormUrl = relays.associateBy { nostrClient.normalizeRelayUrl(it.url) }
        val rankedUrls = nostrClient.rankRelaysByHealth(relays.map { it.url })
        return rankedUrls.mapNotNull { byNormUrl[it] }
    }

    private fun pickRoundRobinSyncRelays(
        relays: List<ServerEntity>,
        forceAll: Boolean
    ): List<ServerEntity> {
        if (relays.size <= 1) return relays
        if (forceAll) return orderRelaysForWrite(relays)
        val stable = relays.sortedWith(compareBy<ServerEntity>({ it.addedAt }, { it.url.lowercase() }))
        val byNormUrl = stable.associateBy { nostrClient.normalizeRelayUrl(it.url) }
        val cursor = nostrSyncCursor.getAndIncrement()
        val rotatedUrls = nostrClient.pickNextRoundRobinOrder(stable.map { it.url }, cursor)
        return rotatedUrls.mapNotNull { byNormUrl[it] }
    }

    private suspend fun publishEventToRelaysInParallel(
        relays: List<ServerEntity>,
        signedEvent: NostrSignedEvent
    ): Int {
        if (relays.isEmpty()) return 0
        var okCount = 0
        for (relay in orderRelaysForWrite(relays)) {
            if (nostrClient.publishEvent(relay.url, signedEvent).isSuccess) {
                okCount++
            }
        }
        return okCount
    }

    private suspend fun publishPerRecipientInParallel(
        relays: List<ServerEntity>,
        recipientKeys: List<String>,
        buildEvent: (String) -> NostrSignedEvent?
    ): Int {
        if (relays.isEmpty() || recipientKeys.isEmpty()) return 0
        val events = recipientKeys
            .map { it.trim().lowercase() }
            .filter { hex -> hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' } }
            .distinct()
            .mapNotNull { hex -> runCatching { buildEvent(hex) }.getOrNull() }
        if (events.isEmpty()) return 0

        // Publish relay-by-relay with bounded per-relay concurrency to avoid memory/socket spikes
        var relaysReached = 0
        val perRelayConcurrency = Semaphore(2)
        for (relay in orderRelaysForWrite(relays)) {
            val sentForRelay = coroutineScope {
                events.map { ev ->
                    async {
                        perRelayConcurrency.withPermit {
                            nostrClient.publishEvent(relay.url, ev).isSuccess
                        }
                    }
                }.awaitAll().count { it }
            }
            if (sentForRelay > 0) relaysReached++
        }
        return relaysReached
    }

    suspend fun sendFastCallPayload(
        recipientHex: String,
        payload: JSONObject,
        alsoPersistGiftWrap: Boolean
    ) = withContext(Dispatchers.IO) {
        val cleanRecipient = recipientHex.trim().lowercase()
        if (cleanRecipient.length != 64) return@withContext
        val relays = orderRelaysForWrite(
            repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        )
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        if (me.nostrPrivateKeyHex.isBlank()) return@withContext

        val payloadStr = payload.toString()
        val ephCipher = runCatching {
            NostrCrypto.nip44Encrypt(me.nostrPrivateKeyHex, cleanRecipient, payloadStr)
        }.getOrNull()
        if (ephCipher != null) {
            val ephEv = NostrCrypto.createSignedEvent(
                privateKeyHex = me.nostrPrivateKeyHex,
                kind = 24242,
                content = ephCipher,
                tags = listOf(listOf("p", cleanRecipient))
            )
            var pushedFast = false
            for (relay in relays) {
                if (nostrClient.publishEphemeralFast(relay.url, ephEv)) {
                    pushedFast = true
                }
            }
            if (!pushedFast) {
                nostrClient.publishEvent(relays.first().url, ephEv)
            }
        }
        if (alsoPersistGiftWrap) {
            val gw = runCatching {
                NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = cleanRecipient,
                    content = payloadStr,
                    rumorTags = listOf(listOf("p", cleanRecipient))
                )
            }.getOrNull()
            if (gw != null) {
                publishEventToRelaysInParallel(relays, gw)
            }
        }
    }

    /**
     * Syncs ONLY encrypted friend-only items from configured private servers.
     * In routine mode, polls 1 Nostr relay per turn (round-robin with instant backup failover)
     * and uses incremental since windows to keep RAM and network overhead low.
     */
    suspend fun syncAllServers(forceAllRelays: Boolean = false): Int = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            repository.ensureDefaultFreeEncryptedServersSeeded()
            val servers = repository.getEnabledServersOnce()
            if (servers.isEmpty()) {
                _syncState.value = FederationSyncState(
                    isSyncing = false,
                    summaryMessage = "Ajoutez un serveur privé pour synchroniser vos amis",
                    activeServerCount = 0
                )
                return@withLock 0
            }

            _syncState.value = FederationSyncState(
                isSyncing = true,
                summaryMessage = "Synchronisation chiffrée (${servers.size} serveur(s))…",
                activeServerCount = servers.size
            )

            val nowMs = System.currentTimeMillis()
            val meInitial = repository.getOrCreateIdentity()
            if (forceAllRelays ||
                lastVaultCheckAtMs == 0L ||
                meInitial.lastVaultSyncAt == 0L ||
                (nowMs - lastVaultCheckAtMs) >= 90_000L
            ) {
                syncCloudVault()
                lastVaultCheckAtMs = nowMs
            }

            val me = repository.getOrCreateIdentity()
            if (me.isOnboarded && me.useHandle && me.publicDirectoryEnabled) {
                publishMyHandleToServers(force = false)
            }
            startLiveListening()

            var importedCount = 0
            val nostrRelays = servers.filter { it.type == ServerType.NOSTR }
            val mastodonServers = servers.filter { it.type == ServerType.MASTODON }

            val orderedNostr = pickRoundRobinSyncRelays(nostrRelays, forceAll = forceAllRelays)
            for (server in orderedNostr) {
                repository.updateServerStatus(server.id, ServerStatus.CONNECTING, null)
                val useIncremental = !forceAllRelays && server.lastSyncAt > 0L
                val sinceSec = if (useIncremental) {
                    ((server.lastSyncAt / 1000L) - 180_000L).coerceAtLeast(0L)
                } else {
                    null
                }
                val res = nostrClient.fetchPrivateEnvelopes(
                    relayUrl = server.url,
                    myPubHex = me.nostrPublicKeyHex,
                    sinceSeconds = sinceSec,
                    giftWrapLimit = if (useIncremental) 250 else 500,
                    dmLimit = if (useIncremental) 100 else 200
                )
                res.onSuccess { envelopes ->
                    repository.updateServerStatus(server.id, ServerStatus.CONNECTED, null)

                    val myHexLower = me.nostrPublicKeyHex.lowercase()
                    val decryptedList = envelopes.mapNotNull { env ->
                        val outerKey = "$myHexLower:${env.eventId}"
                        if (isOuterSeen(outerKey)) return@mapNotNull null
                        val dec = decryptSingleEnvelope(
                            myPrivHex = me.nostrPrivateKeyHex,
                            myPubHex = me.nostrPublicKeyHex,
                            serverUrl = server.url,
                            env = env
                        ) ?: return@mapNotNull null
                        outerKey to dec
                    }.sortedBy { it.second.createdAtMillis }

                    ingestMutex.withLock {
                        for ((outerKey, item) in decryptedList) {
                            if (isOuterSeen(outerKey)) continue
                            val didProcessAndComplete = processDecryptedIncoming(
                                me = me,
                                item = item,
                                onImported = { importedCount++ }
                            )
                            if (didProcessAndComplete) {
                                markOuterSeen(outerKey)
                            }
                        }
                    }
                }.onFailure { err ->
                    repository.updateServerStatus(
                        server.id,
                        ServerStatus.ERROR,
                        err.localizedMessage ?: "Erreur serveur"
                    )
                    if (nostrClient.getActiveLiveRelayUrl() == nostrClient.normalizeRelayUrl(server.url)) {
                        nostrClient.rotateLiveRelayIfUnhealthy()
                    }
                }

                // In round-robin mode, stop after the first healthy relay succeeds; on failure, automatically try next backup.
                if (!forceAllRelays && res.isSuccess) {
                    break
                }
            }

            for (server in mastodonServers) {
                repository.updateServerStatus(server.id, ServerStatus.CONNECTING, null)
                val res = mastodonClient.fetchPrivateConversations(server)
                res.onSuccess { posts ->
                    repository.updateServerStatus(server.id, ServerStatus.CONNECTED, null)
                    repository.upsertFederatedPosts(posts)
                    importedCount += posts.size
                }.onFailure { err ->
                    repository.updateServerStatus(
                        server.id,
                        ServerStatus.ERROR,
                        err.localizedMessage ?: "Erreur HTTP"
                    )
                }
            }

            repository.markStalePeersOffline(System.currentTimeMillis() - 180_000L)

            // Backfill real pseudos for any unapproved pending contacts that only have an npub placeholder
            val pendingWithoutPseudo = repository.getAllPeersIncludingGroupsOnce().filter { peer ->
                !peer.isApproved &&
                    !peer.isBlocked &&
                    !peer.isGroup &&
                    !peer.hasCustomNickname &&
                    !peer.nostrPubHex.isNullOrBlank() &&
                    peer.displayName.startsWith("npub1", ignoreCase = true)
            }
            for (pending in pendingWithoutPseudo) {
                val hex = pending.nostrPubHex ?: continue
                val resolved = resolveProfileByPubHex(hex)
                if (resolved != null &&
                    (resolved.displayName.isNotBlank() || resolved.handle.isNotBlank())
                ) {
                    val avBytes = resolved.avatarBase64?.let {
                        runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull()
                    }
                    repository.addOrUpdateNostrContact(
                        pubHex = hex,
                        displayName = resolved.displayName.ifBlank { null },
                        handle = resolved.handle.ifBlank { null },
                        avatarBytes = avBytes,
                        isApproved = false
                    )
                }
            }

            val refreshedServers = repository.getEnabledServersOnce()
            val healthyCount = refreshedServers.count { it.status != ServerStatus.ERROR }
            _syncState.value = FederationSyncState(
                isSyncing = false,
                summaryMessage = "$healthyCount/${refreshedServers.size} serveur(s) privé(s) actif(s)",
                activeServerCount = healthyCount
            )
            importedCount
        }
    }

    /**
     * Returns true if the item is finalized (processed or permanently rejected, e.g. blocked),
     * or false if deferred waiting for the user to approve a pending friend request.
     */
    private suspend fun processDecryptedIncoming(
        me: fr.galaxie.quarrel.data.identity.LocalIdentity,
        item: DecryptedIncoming,
        onImported: () -> Unit = {}
    ): Boolean {
        val isMine = item.senderPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
        val decrypted = item.plaintext
        val myHexLower = me.nostrPublicKeyHex.lowercase()

        val json = runCatching { JSONObject(decrypted) }.getOrNull()
        if (json != null && json.has("nx")) {
            val nxType = json.optString("nx")
            val existingPeer = if (!isMine) {
                repository.getPeerByNostrPubHex(item.senderPubHex)
            } else {
                repository.getPeerByNostrPubHex(item.recipientPubHex)
            }

            if (!isMine && existingPeer?.isBlocked == true) {
                return true
            }

            val postAudienceType = if (nxType == "post") json.optString("audienceType", "") else ""
            if (nxType == "group_chat" || nxType == "group_update") {
                val rawGroupId = json.optString("groupId", "")
                val normGroupId = if (rawGroupId.startsWith("group_")) rawGroupId else "group_$rawGroupId"
                val existingGroup = if (rawGroupId.isNotBlank()) repository.getPeerById(normGroupId) else null
                if (!isMine) {
                    if (existingGroup == null) {
                        if (existingPeer?.allowGroupAutoAdd == false) {
                            return true
                        }
                        val allowedByPolicy = when (me.groupAutoAddPolicy) {
                            GroupAutoAddPolicy.NOBODY -> false
                            GroupAutoAddPolicy.EVERYONE -> true
                            else -> existingPeer?.isApproved == true
                        }
                        if (!allowedByPolicy) {
                            return false
                        }
                    } else if (existingGroup.isBlocked || !existingGroup.isApproved) {
                        return true
                    }
                }
            } else if (nxType == "post" && postAudienceType == "group") {
                val rawGroupId = json.optString("audienceId", "")
                val normGroupId = if (rawGroupId.startsWith("group_")) rawGroupId else "group_$rawGroupId"
                val existingGroup = if (rawGroupId.isNotBlank()) repository.getPeerById(normGroupId) else null
                if (!isMine) {
                    val membersArr = json.optJSONArray("groupMembers") ?: JSONArray()
                    val payloadMemberHexes = buildList {
                        for (i in 0 until membersArr.length()) {
                            val v = membersArr.optString(i).trim().lowercase()
                            if (v.isNotBlank()) add(v)
                        }
                    }
                    if (existingGroup == null) {
                        if (rawGroupId.isBlank() || existingPeer?.allowGroupAutoAdd == false) {
                            return true
                        }
                        val allowedByPolicy = when (me.groupAutoAddPolicy) {
                            GroupAutoAddPolicy.NOBODY -> false
                            GroupAutoAddPolicy.EVERYONE -> true
                            else -> existingPeer?.isApproved == true
                        }
                        if (!allowedByPolicy || item.senderPubHex.lowercase() !in payloadMemberHexes) {
                            return false
                        }
                        val gName = json.optString("groupName", "")
                            .ifBlank { json.optString("audienceLabel", "") }
                            .ifBlank { "Groupe" }
                        repository.ensureIncomingGroupExists(
                            groupId = normGroupId,
                            groupName = gName,
                            memberHexes = payloadMemberHexes
                        )
                    } else {
                        if (existingGroup.isBlocked || !existingGroup.isApproved) {
                            return true
                        }
                        val memberHexes = repository.resolveGroupMemberHexes(existingGroup)
                        val memberPeerIds = repository.extractGroupMemberPeerIds(existingGroup)
                        val isSenderMember = item.senderPubHex.lowercase() in memberHexes ||
                            (existingPeer != null && existingPeer.peerId in memberPeerIds)
                        if (!isSenderMember && existingPeer?.isApproved != true) {
                            return false
                        }
                    }
                }
            } else {
                if ((nxType == "like_post" || nxType == "comment_post" || nxType == "delete_comment_post" || nxType == "comment_count_post") && !isMine && existingPeer?.isApproved != true) {
                    return false
                }
                if (!isMine && existingPeer == null) {
                    var reqName = json.optString("name", "")
                        .ifBlank { json.optString("authorName", "") }
                        .ifBlank { json.optString("senderName", "") }
                        .trim()
                    var reqHandle = json.optString("handle", "").trim()
                    var reqAvatarBytes: ByteArray? = json.optString("avatar", "")
                        .takeIf { it.isNotBlank() }
                        ?.let { runCatching { Base64.decode(it, Base64.DEFAULT) }.getOrNull() }

                    if (reqName.isBlank() || reqName.startsWith("npub1", ignoreCase = true)) {
                        val resolved = resolveProfileByPubHex(item.senderPubHex)
                        if (resolved != null) {
                            if (resolved.displayName.isNotBlank() &&
                                !resolved.displayName.startsWith("npub1", ignoreCase = true)
                            ) {
                                reqName = resolved.displayName
                            }
                            if (reqHandle.isBlank() && resolved.handle.isNotBlank()) {
                                reqHandle = resolved.handle
                            }
                            if (reqAvatarBytes == null && !resolved.avatarBase64.isNullOrBlank()) {
                                reqAvatarBytes = runCatching {
                                    Base64.decode(resolved.avatarBase64, Base64.DEFAULT)
                                }.getOrNull()
                            }
                        }
                    }

                    repository.addOrUpdateNostrContact(
                        pubHex = item.senderPubHex,
                        displayName = reqName.ifBlank { null },
                        handle = reqHandle.ifBlank { null },
                        avatarBytes = reqAvatarBytes,
                        isApproved = false
                    )
                    // Keep event uncached so once user approves peer, buffered posts/messages sync immediately
                    return false
                }

                if (!isMine && existingPeer?.isApproved != true) {
                    if (nxType == "hello" || nxType == "profile" || nxType == "presence") {
                        val hName = json.optString("name", "").trim()
                        val hHandle = json.optString("handle", "").trim()
                        val avB64 = json.optString("avatar", "")
                        val avBytes = if (avB64.isNotBlank()) {
                            runCatching { Base64.decode(avB64, Base64.DEFAULT) }.getOrNull()
                        } else null
                        if (hName.isNotBlank() || hHandle.isNotBlank() || avBytes != null) {
                            repository.addOrUpdateNostrContact(
                                pubHex = item.senderPubHex,
                                displayName = hName.ifBlank { null },
                                handle = hHandle.ifBlank { null },
                                avatarBytes = avBytes,
                                isApproved = false
                            )
                            return true
                        }
                    }
                    return false
                }
            }

            // Inner logical deduplication across multiple relays + live stream + periodic poll
            val logicalId = when (nxType) {
                "post", "chat", "group_chat", "comment_post" -> json.optString("id", item.eventId)
                "edit", "edit_post", "delete", "delete_post" ->
                    "${json.optString("targetId")}:${json.optLong("ts", item.createdAtMillis)}"
                "delete_comment_post" -> json.optString("commentId", item.eventId)
                "like_post" ->
                    "${json.optString("targetId")}:${json.optBoolean("liked", true)}:${json.optLong("ts", item.createdAtMillis)}"
                "comment_count_post" ->
                    "${json.optString("targetId")}:${json.optInt("count", 0)}:${json.optLong("ts", item.createdAtMillis)}"
                "react" ->
                    "${json.optString("targetId")}:${json.optString("emoji")}:${json.optLong("ts", item.createdAtMillis)}"
                "presence", "location", "profile", "avatar" ->
                    json.optLong("ts", item.createdAtMillis).toString()
                "call_invite", "call_accept", "call_reject", "call_hangup", "call_participants_update" ->
                    "${json.optString("callId", item.eventId)}:${json.optLong("ts", item.createdAtMillis)}"
                else -> item.eventId
            }
            val innerDedupKey = "$myHexLower:${item.senderPubHex.lowercase()}:$nxType:$logicalId"
            if (!tryClaimInnerAction(innerDedupKey)) {
                return true
            }

            when (nxType) {
                "hello" -> {
                    val hName = json.optString("name", "")
                    val hHandle = json.optString("handle", "")
                    val avB64 = json.optString("avatar", "")
                    val avBytes = if (avB64.isNotBlank()) runCatching { Base64.decode(avB64, Base64.DEFAULT) }.getOrNull() else null
                    if (!isMine && existingPeer != null) {
                        repository.addOrUpdateNostrContact(
                            pubHex = item.senderPubHex,
                            displayName = hName.ifBlank { null },
                            handle = hHandle.ifBlank { null },
                            avatarBytes = avBytes,
                            isApproved = existingPeer.isApproved
                        )
                    }
                }
                "profile" -> {
                    if (!isMine && existingPeer != null) {
                        val pName = json.optString("name", "")
                        val hasHandle = json.has("handle")
                        val pHandle = json.optString("handle", "")
                        val avB64 = json.optString("avatar", "")
                        val avBytes = if (avB64.isNotBlank()) runCatching { Base64.decode(avB64, Base64.DEFAULT) }.getOrNull() else null
                        repository.addOrUpdateNostrContact(
                            pubHex = item.senderPubHex,
                            displayName = pName.ifBlank { null },
                            handle = if (hasHandle) pHandle else null,
                            avatarBytes = avBytes,
                            isApproved = existingPeer.isApproved,
                            allowClearHandle = hasHandle
                        )
                    }
                }
                "post" -> {
                    val postId = json.optString("id", item.eventId)
                    val authorName = json.optString("authorName", existingPeer?.displayName ?: me.displayName)
                    val caption = json.optString("caption", "")
                    val filterName = json.optString("filter", "").ifBlank { null }
                    val ts = json.optLong("ts", item.createdAtMillis)
                    val audienceType = json.optString("audienceType", "")
                    val rawAudienceId = json.optString("audienceId", "")
                    val normGroupAudienceId = if (audienceType == "group" && rawAudienceId.isNotBlank()) {
                        if (rawAudienceId.startsWith("group_")) rawAudienceId else "group_$rawAudienceId"
                    } else rawAudienceId
                    val rawAudienceLabel = json.optString("audienceLabel", "")
                        .removePrefix("Uniquement : groupe ")
                        .removePrefix("Uniquement : ")
                        .trim()
                    val resolvedAudiencePeerId = when {
                        audienceType == "group" && normGroupAudienceId.isNotBlank() -> normGroupAudienceId
                        !isMine && (audienceType == "peer" || audienceType == "multi") ->
                            existingPeer?.peerId ?: "nostr_${item.senderPubHex.lowercase().take(16)}"
                        isMine && audienceType == "peer" && rawAudienceId.isNotBlank() ->
                            repository.getPeerByNostrPubHex(rawAudienceId)?.peerId ?: rawAudienceId
                        isMine && audienceType == "multi" && rawAudienceId.isNotBlank() -> rawAudienceId
                        else -> null
                    }
                    val resolvedGroupPeer = if (audienceType == "group" && normGroupAudienceId.isNotBlank()) {
                        repository.getPeerById(normGroupAudienceId)
                    } else null
                    val resolvedAudienceLabel = when {
                        audienceType == "group" -> resolvedGroupPeer?.displayName
                            ?: rawAudienceLabel.ifBlank { "Groupe" }
                        !isMine && (audienceType == "peer" || audienceType == "multi") ->
                            "Privé"
                        isMine && (audienceType == "peer" || audienceType == "multi") ->
                            rawAudienceLabel.ifBlank {
                                repository.getPeerByNostrPubHex(rawAudienceId)?.displayName ?: "Privé"
                            }
                        else -> ""
                    }
                    val imgB64 = json.optString("img", "")
                    val imgBytes = if (imgB64.isNotBlank()) {
                        runCatching { Base64.decode(imgB64, Base64.DEFAULT) }.getOrNull()
                    } else null

                    if (repository.saveIncomingServerPost(
                            postId = postId,
                            senderPubHex = item.senderPubHex,
                            authorName = authorName,
                            caption = caption,
                            filterName = filterName,
                            imageBytes = imgBytes,
                            serverUrl = item.serverUrl,
                            timestampMillis = ts,
                            audiencePeerId = resolvedAudiencePeerId,
                            audienceLabel = resolvedAudienceLabel
                        )
                    ) {
                        onImported()
                    }
                }
                "chat" -> {
                    val msgId = json.optString("id", item.eventId)
                    val text = json.optString("text", "")
                    val ts = json.optLong("ts", item.createdAtMillis)
                    val imgB64 = json.optString("img", "")
                    val replyToId = json.optString("replyToId", "").ifBlank { null }
                    val replyPreview = json.optString("replyPreview", "").ifBlank { null }
                    val replyImgB64 = json.optString("replyImg", "")
                    val imgBytes = if (imgB64.isNotBlank()) {
                        runCatching { Base64.decode(imgB64, Base64.DEFAULT) }.getOrNull()
                    } else null
                    val replyImgPath = if (replyImgB64.isNotBlank()) {
                        runCatching { Base64.decode(replyImgB64, Base64.DEFAULT) }.getOrNull()
                            ?.let { repository.saveMediaBytes(it, "reply") }
                    } else null

                    if (!isMine) {
                        if (repository.saveIncomingServerChat(
                                eventId = msgId,
                                senderPubHex = item.senderPubHex,
                                text = text,
                                imageBytes = imgBytes,
                                timestampMillis = ts,
                                replyToId = replyToId,
                                replyPreview = replyPreview,
                                replyImagePath = replyImgPath
                            )
                        ) {
                            onImported()
                        }
                    } else {
                        val targetPeer = existingPeer ?: item.recipientPubHex
                            .takeIf { it.length == 64 && !it.equals(me.nostrPublicKeyHex, ignoreCase = true) }
                            ?.let {
                                repository.addOrUpdateNostrContact(
                                    pubHex = it,
                                    isApproved = true
                                )
                            }
                        if (targetPeer != null && targetPeer.isApproved && !targetPeer.isBlocked) {
                            if (repository.saveSyncedOutgoingServerChat(
                                    eventId = msgId,
                                    recipientPubHex = item.recipientPubHex,
                                    text = text,
                                    imageBytes = imgBytes,
                                    timestampMillis = ts,
                                    targetPeerOverride = targetPeer,
                                    replyToId = replyToId,
                                    replyPreview = replyPreview,
                                    replyImagePath = replyImgPath
                                )
                            ) {
                                onImported()
                            }
                        }
                    }
                }
                "group_chat" -> {
                    val groupId = json.optString("groupId", "")
                    val groupName = json.optString("groupName", "Groupe")
                    val membersArr = json.optJSONArray("members") ?: JSONArray()
                    val memberHexes = buildList {
                        for (i in 0 until membersArr.length()) {
                            val v = membersArr.optString(i).trim().lowercase()
                            if (v.isNotBlank()) add(v)
                        }
                    }
                    if (groupId.isNotBlank()) {
                        val groupPeer = repository.ensureIncomingGroupExists(
                            groupId = groupId,
                            groupName = groupName,
                            memberHexes = memberHexes
                        )
                        val msgId = json.optString("id", item.eventId)
                        val text = json.optString("text", "")
                        val senderName = json.optString("senderName", existingPeer?.displayName ?: "")
                        val ts = json.optLong("ts", item.createdAtMillis)
                        val imgB64 = json.optString("img", "")
                        val replyToId = json.optString("replyToId", "").ifBlank { null }
                        val replyPreview = json.optString("replyPreview", "").ifBlank { null }
                        val replyImgB64 = json.optString("replyImg", "")
                        val imgBytes = if (imgB64.isNotBlank()) {
                            runCatching { Base64.decode(imgB64, Base64.DEFAULT) }.getOrNull()
                        } else null
                        val replyImgPath = if (replyImgB64.isNotBlank()) {
                            runCatching { Base64.decode(replyImgB64, Base64.DEFAULT) }.getOrNull()
                                ?.let { repository.saveMediaBytes(it, "reply") }
                        } else null

                        if (!isMine) {
                            if (repository.saveIncomingServerChat(
                                    eventId = msgId,
                                    senderPubHex = item.senderPubHex,
                                    text = text,
                                    imageBytes = imgBytes,
                                    timestampMillis = ts,
                                    targetPeerOverride = groupPeer,
                                    senderNameOverride = senderName,
                                    replyToId = replyToId,
                                    replyPreview = replyPreview,
                                    replyImagePath = replyImgPath
                                )
                            ) {
                                onImported()
                            }
                        } else {
                            if (repository.saveSyncedOutgoingServerChat(
                                    eventId = msgId,
                                    recipientPubHex = item.recipientPubHex,
                                    text = text,
                                    imageBytes = imgBytes,
                                    timestampMillis = ts,
                                    targetPeerOverride = groupPeer,
                                    replyToId = replyToId,
                                    replyPreview = replyPreview,
                                    replyImagePath = replyImgPath
                                )
                            ) {
                                onImported()
                            }
                        }
                    }
                }
                "group_update" -> {
                    val groupId = json.optString("groupId", "")
                    val groupName = json.optString("groupName", "Groupe")
                    val membersArr = json.optJSONArray("members") ?: JSONArray()
                    val memberHexes = buildList {
                        for (i in 0 until membersArr.length()) {
                            val v = membersArr.optString(i).trim().lowercase()
                            if (v.isNotBlank()) add(v)
                        }
                    }
                    val avB64 = json.optString("avatar", "")
                    val avBytes = if (avB64.isNotBlank()) {
                        runCatching { Base64.decode(avB64, Base64.DEFAULT) }.getOrNull()
                    } else null
                    if (groupId.isNotBlank()) {
                        repository.ensureIncomingGroupExists(
                            groupId = groupId,
                            groupName = groupName,
                            memberHexes = memberHexes,
                            avatarBytes = avBytes
                        )
                    }
                }
                "edit" -> {
                    val targetId = json.optString("targetId", "")
                    val newText = json.optString("newText", "")
                    if (targetId.isNotBlank() && newText.isNotBlank()) {
                        repository.editChatMessage(targetId, newText)
                    }
                }
                "edit_post" -> {
                    val targetId = json.optString("targetId", "")
                    val newCaption = json.optString("newCaption", "")
                    val editTs = json.optLong("ts", item.createdAtMillis)
                    if (targetId.isNotBlank()) {
                        val senderKeys = buildSet {
                            add(item.senderPubHex.trim().lowercase())
                            existingPeer?.peerId?.trim()?.lowercase()?.let { add(it) }
                            if (isMine) {
                                add(me.peerId.trim().lowercase())
                                me.nostrPublicKeyHex.trim().lowercase().takeIf { it.isNotBlank() }?.let { add(it) }
                            }
                        }
                        repository.applyOrQueueRemotePostEdit(
                            postId = targetId,
                            senderKeys = senderKeys,
                            newCaption = newCaption,
                            editTsMillis = editTs
                        )
                    }
                }
                "delete_post" -> {
                    val targetId = json.optString("targetId", "")
                    if (targetId.isNotBlank()) {
                        val existing = repository.getPostById(targetId)
                        val canDelete = existing != null && (
                            if (isMine) {
                                existing.authorId == me.peerId ||
                                    existing.authorNostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
                            } else {
                                existing.authorNostrPubHex.equals(item.senderPubHex, ignoreCase = true) ||
                                    (existingPeer != null && existing.authorId == existingPeer.peerId)
                            }
                        )
                        if (canDelete) {
                            repository.deletePost(targetId)
                        }
                    }
                }
                "like_post" -> {
                    val targetId = json.optString("targetId", "")
                    val liked = json.optBoolean("liked", true)
                    val actorKey = if (isMine) {
                        me.nostrPublicKeyHex.ifBlank { me.peerId }.lowercase()
                    } else {
                        item.senderPubHex.lowercase()
                    }
                    if (targetId.isNotBlank()) {
                        repository.applyRemotePostLike(targetId, actorKey, liked)
                    }
                }
                "comment_post" -> {
                    val commentId = json.optString("id", item.eventId)
                    val postId = json.optString("postId", "")
                    val text = json.optString("text", "")
                    val ts = json.optLong("ts", item.createdAtMillis)
                    val senderId = if (isMine) me.peerId else (existingPeer?.peerId ?: "nostr_${item.senderPubHex.lowercase().take(16)}")
                    val senderName = if (isMine) me.displayName else (existingPeer?.displayName ?: json.optString("authorName", "Ami"))
                    if (commentId.isNotBlank() && postId.isNotBlank() && text.isNotBlank()) {
                        if (repository.saveIncomingFeedComment(
                                commentId = commentId,
                                postId = postId,
                                senderId = senderId,
                                senderName = senderName,
                                senderPubHex = item.senderPubHex,
                                text = text,
                                timestamp = ts
                            )
                        ) {
                            onImported()
                        }
                    }
                }
                "delete_comment_post" -> {
                    val commentId = json.optString("commentId", "")
                    if (commentId.isNotBlank()) {
                        val actorKeys = buildSet {
                            add(item.senderPubHex.trim().lowercase())
                            existingPeer?.peerId?.trim()?.lowercase()?.let { add(it) }
                            if (isMine) {
                                add(me.peerId.trim().lowercase())
                                me.nostrPublicKeyHex.trim().lowercase().takeIf { it.isNotBlank() }?.let { add(it) }
                            }
                        }
                        repository.deleteFeedCommentIfAuthorized(commentId, actorKeys)
                    }
                }
                "comment_count_post" -> {
                    val targetId = json.optString("targetId", "")
                    val count = json.optInt("count", -1)
                    if (targetId.isNotBlank() && count >= 0) {
                        val senderKeys = buildSet {
                            add(item.senderPubHex.trim().lowercase())
                            existingPeer?.peerId?.trim()?.lowercase()?.let { add(it) }
                            if (isMine) {
                                add(me.peerId.trim().lowercase())
                                me.nostrPublicKeyHex.trim().lowercase().takeIf { it.isNotBlank() }?.let { add(it) }
                            }
                        }
                        repository.applyRemoteCommentCount(targetId, count, senderKeys)
                    }
                }
                "delete" -> {
                    val targetId = json.optString("targetId", "")
                    if (targetId.isNotBlank()) {
                        repository.softDeleteChatMessage(targetId)
                    }
                }
                "react" -> {
                    val targetId = json.optString("targetId", "")
                    val emoji = json.optString("emoji", "")
                    val add = if (json.has("add")) json.optBoolean("add") else null
                    val actor = if (isMine) "me" else (existingPeer?.peerId ?: item.senderPubHex)
                    if (targetId.isNotBlank() && emoji.isNotBlank()) {
                        repository.applyRemoteReaction(targetId, emoji, actor, add)
                    }
                }
                "presence" -> {
                    if (!isMine && existingPeer != null) {
                        val ts = json.optLong("ts", item.createdAtMillis)
                        if (ts > existingPeer.activityUpdatedAt) {
                            val actType = json.optString("activityType", "")
                            val actDetail = json.optString("activityDetail", "")
                            val reportedOnline = json.optBoolean("online", false)
                            val fresh = (System.currentTimeMillis() - ts) < 180_000L
                            val effectiveOnline = reportedOnline && fresh
                            val effectiveStatus = if (effectiveOnline) "online" else "offline"
                            repository.updatePeerPresence(
                                peerId = existingPeer.peerId,
                                isOnline = effectiveOnline,
                                type = actType,
                                detail = actDetail,
                                updatedAt = ts,
                                seenAt = ts,
                                presenceStatus = effectiveStatus
                            )
                        }
                    }
                }
                "location" -> {
                    if (!isMine && existingPeer != null) {
                        val ts = json.optLong("ts", item.createdAtMillis)
                        if (ts >= existingPeer.locationUpdatedAt) {
                            val fresh = (System.currentTimeMillis() - ts) < NexoRepository.LOCATION_TTL_MS
                            val hasCoords = fresh && json.has("lat") && json.has("lon") && !json.isNull("lat")
                            repository.updatePeerLocation(
                                peerId = existingPeer.peerId,
                                lat = if (hasCoords) json.optDouble("lat") else null,
                                lon = if (hasCoords) json.optDouble("lon") else null,
                                label = if (hasCoords) json.optString("label", "") else "",
                                updatedAt = if (hasCoords) ts else 0L
                            )
                        }
                    }
                }
                "avatar" -> {
                    if (!isMine && existingPeer != null) {
                        val avB64 = json.optString("img", "")
                        val avBytes = if (avB64.isNotBlank()) runCatching { Base64.decode(avB64, Base64.DEFAULT) }.getOrNull() else null
                        if (avBytes != null) {
                            repository.updatePeerAvatarFromBytes(existingPeer.peerId, avBytes)
                        }
                    }
                }
                "read" -> {
                    if (!isMine && existingPeer != null) {
                        val upToTs = json.optLong("upToTs", 0L)
                        repository.markOutgoingMessagesRead(existingPeer.peerId, upToTs)
                    }
                }
                "call_invite", "call_accept", "call_reject", "call_hangup", "call_participants_update" -> {
                    if (!isMine && existingPeer != null) {
                        onCallPacketReceived?.invoke(item.senderPubHex.lowercase(), json)
                    }
                }
            }
        } else {
            val friendHex = if (isMine) item.recipientPubHex else item.senderPubHex
            val existingPeer = repository.getPeerByNostrPubHex(friendHex)
            if (existingPeer != null && existingPeer.isApproved && !existingPeer.isBlocked) {
                val innerDedupKey = "$myHexLower:${item.senderPubHex.lowercase()}:raw:${item.eventId}"
                if (!tryClaimInnerAction(innerDedupKey)) return true
                val saved = if (isMine) {
                    repository.saveSyncedOutgoingServerChat(
                        eventId = item.eventId,
                        recipientPubHex = item.recipientPubHex,
                        text = decrypted,
                        imageBytes = null,
                        timestampMillis = item.createdAtMillis
                    )
                } else {
                    repository.saveIncomingServerChat(
                        eventId = item.eventId,
                        senderPubHex = item.senderPubHex,
                        text = decrypted,
                        imageBytes = null,
                        timestampMillis = item.createdAtMillis
                    )
                }
                if (saved) onImported()
            } else if (!isMine) {
                return false
            }
        }
        return true
    }

    /**
     * Encrypts and stores a photo/post privately on configured servers ONLY for approved friends
     * who are allowed to view photos (`allowPhotos == true`), or a targeted subset of friends/groups.
     */
    suspend fun publishPrivatePostToServers(
        postId: String,
        caption: String,
        imageBytes: ByteArray?,
        filterName: String?,
        targetAudiencePeers: List<PeerEntity> = emptyList()
    ): Int = withContext(Dispatchers.IO) {
        val me = repository.getOrCreateIdentity()
        val enabled = repository.getEnabledServersOnce()
        if (enabled.isEmpty()) return@withContext 0

        val photoPeers = repository.getApprovedServerPeersForPhotosOnce()
        val blockedHexes = repository.getBlockedPeersOnce().mapNotNull { it.nostrPubHex?.lowercase() }.toSet()
        val nostrRelays = enabled.filter { it.type == ServerType.NOSTR }
        val mastodonServers = enabled.filter { it.type == ServerType.MASTODON && !it.accessToken.isNullOrBlank() }

        var serversReached = 0
        val distinctTargets = targetAudiencePeers.distinctBy { it.peerId }

        if (nostrRelays.isNotEmpty() && me.nostrPrivateKeyHex.isNotBlank()) {
            val single = distinctTargets.singleOrNull()
            val audienceType = when {
                distinctTargets.isEmpty() -> ""
                single != null && single.isGroup -> "group"
                single != null -> "peer"
                else -> "multi"
            }
            val audienceId = when {
                distinctTargets.isEmpty() -> ""
                single != null && single.isGroup -> single.peerId
                single != null -> single.nostrPubHex ?: single.peerId
                else -> distinctTargets.joinToString(",") { it.peerId }
            }
            val audienceLabel = if (distinctTargets.isNotEmpty()) {
                distinctTargets.joinToString(", ") { it.displayName }
            } else {
                ""
            }

            val singleGroupMembers = if (audienceType == "group" && single != null) {
                (repository.resolveGroupMemberHexes(single) + me.nostrPublicKeyHex.lowercase())
                    .filter { it.length == 64 }
                    .distinct()
            } else emptyList()

            val now = System.currentTimeMillis()
            val (ownerInnerJson, boundedBytes) = buildJsonWithBoundedImage(imageBytes) { imgB64 ->
                JSONObject().apply {
                    put("nx", "post")
                    put("id", postId)
                    put("authorName", me.displayName)
                    put("caption", caption)
                    put("filter", filterName ?: "")
                    put("ts", now)
                    if (audienceType.isNotBlank()) {
                        put("audienceType", audienceType)
                        put("audienceId", audienceId)
                        put("audienceLabel", audienceLabel)
                    }
                    if (audienceType == "group" && single != null) {
                        put("groupName", single.displayName)
                        put("groupMembers", JSONArray(singleGroupMembers))
                    }
                    if (imgB64.isNotBlank()) {
                        put("img", imgB64)
                    }
                }.toString()
            }

            // Never leak co-recipient names/IDs when sending to specific non-group friends
            val peerSanitizedInnerJson = if (audienceType == "peer" || audienceType == "multi") {
                val imgB64 = boundedBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) }.orEmpty()
                JSONObject().apply {
                    put("nx", "post")
                    put("id", postId)
                    put("authorName", me.displayName)
                    put("caption", caption)
                    put("filter", filterName ?: "")
                    put("ts", now)
                    put("audienceType", "peer")
                    put("audienceLabel", "Privé")
                    if (imgB64.isNotBlank()) {
                        put("img", imgB64)
                    }
                }.toString()
            } else {
                ownerInnerJson
            }

            val allPeers = repository.getApprovedServerPeersOnce()
            val targetFriendHexes = if (distinctTargets.isEmpty()) {
                if (imageBytes != null) {
                    photoPeers.mapNotNull { it.nostrPubHex }
                } else {
                    allPeers.mapNotNull { it.nostrPubHex }
                }
            } else {
                distinctTargets.flatMap { target ->
                    when {
                        target.isBlocked -> emptyList()
                        target.isGroup -> repository.resolveGroupMemberHexes(target)
                            .filter { it.lowercase() !in blockedHexes }
                        else -> listOfNotNull(target.nostrPubHex)
                    }
                }
            }
            val recipientKeys = (targetFriendHexes + me.nostrPublicKeyHex)
                .map { it.trim().lowercase() }
                .filter { hex -> hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' } }
                .distinct()
            val myHexLower = me.nostrPublicKeyHex.trim().lowercase()
            serversReached += publishPerRecipientInParallel(nostrRelays, recipientKeys) { recipientHex ->
                val contentForRecipient = if (recipientHex.equals(myHexLower, ignoreCase = true)) {
                    ownerInnerJson
                } else {
                    peerSanitizedInnerJson
                }
                NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = recipientHex,
                    content = contentForRecipient,
                    rumorTags = listOf(listOf("p", recipientHex))
                )
            }
        }

        if (distinctTargets.isEmpty()) {
            for (server in mastodonServers) {
                val token = server.accessToken ?: continue
                val mediaIds = mutableListOf<String>()
                if (imageBytes != null) {
                    mastodonClient.uploadMedia(server.url, token, imageBytes, caption).onSuccess { (id, _) ->
                        mediaIds.add(id)
                    }
                }
                if (mastodonClient.publishPrivateStatus(server.url, token, caption, mediaIds, directOnly = true).isSuccess) {
                    serversReached++
                }
            }
        }

        serversReached
    }

    suspend fun broadcastPostLikeToServers(post: fr.galaxie.quarrel.data.local.FeedPostEntity, liked: Boolean) =
        withContext(Dispatchers.IO) {
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) return@withContext
            val me = repository.getOrCreateIdentity()
            if (me.nostrPrivateKeyHex.isBlank()) return@withContext

            val blockedHexes = repository.getBlockedPeersOnce().mapNotNull { it.nostrPubHex?.lowercase() }.toSet()
            val payload = JSONObject().apply {
                put("nx", "like_post")
                put("targetId", post.id)
                put("liked", liked)
                put("ts", System.currentTimeMillis())
            }.toString()

            val targetHexes = mutableListOf<String>()
            val audienceIds = post.audiencePeerId
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()

            if (audienceIds.isEmpty()) {
                repository.getApprovedServerPeersOnce()
                    .mapNotNull { it.nostrPubHex }
                    .forEach { targetHexes.add(it) }
                post.authorNostrPubHex?.takeIf { it.isNotBlank() }?.let { targetHexes.add(it) }
            } else {
                val isMine = post.authorId == me.peerId ||
                    post.authorNostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
                if (isMine) {
                    for (id in audienceIds) {
                        val p = repository.getPeerById(id) ?: repository.getPeerByNostrPubHex(id)
                        if (p != null && !p.isBlocked) {
                            if (p.isGroup) {
                                targetHexes.addAll(repository.extractGroupMemberHexes(p))
                            } else {
                                p.nostrPubHex?.let { targetHexes.add(it) }
                            }
                        }
                    }
                } else {
                    val firstPeer = repository.getPeerById(audienceIds.first())
                    if (firstPeer != null && firstPeer.isGroup && !firstPeer.isBlocked) {
                        targetHexes.addAll(repository.extractGroupMemberHexes(firstPeer))
                    }
                    post.authorNostrPubHex?.takeIf { it.isNotBlank() }?.let { targetHexes.add(it) }
                }
            }

            val recipientKeys = (targetHexes
                .filter { it.isNotBlank() && it.lowercase() !in blockedHexes } + me.nostrPublicKeyHex)
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }

            publishPerRecipientInParallel(relays, recipientKeys) { recipientHex ->
                NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = recipientHex,
                    content = payload,
                    rumorTags = listOf(listOf("p", recipientHex))
                )
            }
        }

    suspend fun broadcastEditPostToServers(post: fr.galaxie.quarrel.data.local.FeedPostEntity) =
        withContext(Dispatchers.IO) {
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) return@withContext
            val me = repository.getOrCreateIdentity()
            if (me.nostrPrivateKeyHex.isBlank()) return@withContext
            val blockedHexes = repository.getBlockedPeersOnce().mapNotNull { it.nostrPubHex?.lowercase() }.toSet()
            val payload = JSONObject().apply {
                put("nx", "edit_post")
                put("targetId", post.id)
                put("newCaption", post.caption)
                put("ts", System.currentTimeMillis())
            }.toString()

            val audienceIds = post.audiencePeerId
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
            val targetHexes = if (audienceIds.isEmpty()) {
                val hasImage = !post.imagePath.isNullOrBlank() || !post.remoteImageUrl.isNullOrBlank()
                val basePeers = if (hasImage) {
                    repository.getApprovedServerPeersForPhotosOnce()
                } else {
                    repository.getApprovedServerPeersOnce()
                }
                basePeers.mapNotNull { it.nostrPubHex }
            } else {
                audienceIds.flatMap { id ->
                    val target = repository.getPeerById(id) ?: repository.getPeerByNostrPubHex(id)
                    when {
                        target == null || target.isBlocked -> emptyList()
                        target.isGroup -> repository.resolveGroupMemberHexes(target)
                        else -> listOfNotNull(target.nostrPubHex)
                    }
                }
            }
            val recipientKeys = (targetHexes
                .filter { it.isNotBlank() && it.lowercase() !in blockedHexes } + me.nostrPublicKeyHex)
                .map { it.trim().lowercase() }
                .filter { hex -> hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' } }
                .distinct()
            publishPerRecipientInParallel(relays, recipientKeys) { recipientHex ->
                NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = recipientHex,
                    content = payload,
                    rumorTags = listOf(listOf("p", recipientHex))
                )
            }
        }

    suspend fun broadcastDeletePostToServers(
        postId: String,
        targetAudiencePeers: List<PeerEntity> = emptyList()
    ) = withContext(Dispatchers.IO) {
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        if (me.nostrPrivateKeyHex.isBlank()) return@withContext
        val photoPeers = repository.getApprovedServerPeersForPhotosOnce()
        val payload = JSONObject().apply {
            put("nx", "delete_post")
            put("targetId", postId)
            put("ts", System.currentTimeMillis())
        }.toString()
        val targetFriendHexes = if (targetAudiencePeers.isEmpty()) {
            photoPeers.mapNotNull { it.nostrPubHex }
        } else {
            targetAudiencePeers.flatMap { target ->
                if (target.isGroup) repository.extractGroupMemberHexes(target)
                else listOfNotNull(target.nostrPubHex)
            }
        }
        val recipientKeys = (targetFriendHexes + me.nostrPublicKeyHex)
            .filter { it.isNotBlank() }
            .distinct()
        publishPerRecipientInParallel(relays, recipientKeys) { recipientHex ->
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = recipientHex,
                content = payload,
                rumorTags = listOf(listOf("p", recipientHex))
            )
        }
    }

    private suspend fun resolveFeedActionRecipients(
        post: fr.galaxie.quarrel.data.local.FeedPostEntity,
        myPubHex: String
    ): List<String> {
        val me = repository.getOrCreateIdentity()
        val blockedHexes = repository.getBlockedPeersOnce()
            .mapNotNull { it.nostrPubHex?.trim()?.lowercase() }
            .toSet()
        val targetHexes = mutableListOf<String>()
        val audienceIds = post.audiencePeerId
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

        if (audienceIds.isEmpty()) {
            val hasImage = !post.imagePath.isNullOrBlank() || !post.remoteImageUrl.isNullOrBlank()
            val basePeers = if (hasImage) {
                repository.getApprovedServerPeersForPhotosOnce()
            } else {
                repository.getApprovedServerPeersOnce()
            }
            basePeers.mapNotNull { it.nostrPubHex }.forEach { targetHexes.add(it) }
            post.authorNostrPubHex?.takeIf { it.isNotBlank() }?.let { targetHexes.add(it) }
        } else {
            val isMine = post.authorId == me.peerId ||
                post.authorNostrPubHex.equals(myPubHex, ignoreCase = true)
            if (isMine) {
                for (id in audienceIds) {
                    val p = repository.getPeerById(id) ?: repository.getPeerByNostrPubHex(id)
                    if (p != null && !p.isBlocked) {
                        if (p.isGroup) {
                            targetHexes.addAll(repository.resolveGroupMemberHexes(p))
                        } else {
                            p.nostrPubHex?.let { targetHexes.add(it) }
                        }
                    }
                }
            } else {
                val firstPeer = repository.getPeerById(audienceIds.first())
                    ?: repository.getPeerByNostrPubHex(audienceIds.first())
                if (firstPeer != null && firstPeer.isGroup && !firstPeer.isBlocked) {
                    targetHexes.addAll(repository.resolveGroupMemberHexes(firstPeer))
                }
                post.authorNostrPubHex?.takeIf { it.isNotBlank() }?.let { targetHexes.add(it) }
            }
        }

        return (targetHexes + myPubHex)
            .map { it.trim().lowercase() }
            .filter { hex ->
                hex.length == 64 &&
                    hex.all { it in '0'..'9' || it in 'a'..'f' } &&
                    hex !in blockedHexes
            }
            .distinct()
    }

    private suspend fun resolvePrivateCommentRecipients(
        post: fr.galaxie.quarrel.data.local.FeedPostEntity,
        comment: fr.galaxie.quarrel.data.local.PostCommentEntity?,
        myPubHex: String
    ): List<String> {
        val blockedHexes = repository.getBlockedPeersOnce()
            .mapNotNull { it.nostrPubHex?.trim()?.lowercase() }
            .toSet()
        val targetHexes = mutableListOf<String>()
        post.authorNostrPubHex?.takeIf { it.isNotBlank() }?.let { targetHexes.add(it) }
        repository.getPeerById(post.authorId)?.nostrPubHex?.takeIf { it.isNotBlank() }?.let { targetHexes.add(it) }
        if (comment != null) {
            comment.authorNostrPubHex?.takeIf { it.isNotBlank() }?.let { targetHexes.add(it) }
            repository.getPeerById(comment.authorId)?.nostrPubHex?.takeIf { it.isNotBlank() }?.let { targetHexes.add(it) }
        }
        return (targetHexes + myPubHex)
            .map { it.trim().lowercase() }
            .filter { hex ->
                hex.length == 64 &&
                    hex.all { it in '0'..'9' || it in 'a'..'f' } &&
                    hex !in blockedHexes
            }
            .distinct()
    }

    suspend fun broadcastPostCommentToServers(
        post: fr.galaxie.quarrel.data.local.FeedPostEntity,
        comment: fr.galaxie.quarrel.data.local.PostCommentEntity
    ) = withContext(Dispatchers.IO) {
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        if (me.nostrPrivateKeyHex.isBlank()) return@withContext

        val payload = JSONObject().apply {
            put("nx", "comment_post")
            put("id", comment.id)
            put("postId", post.id)
            put("authorName", me.displayName)
            put("text", comment.text)
            put("ts", comment.timestamp)
        }.toString()

        // Private: only the post author (and my own devices) receive comment text
        val recipientKeys = resolvePrivateCommentRecipients(post, null, me.nostrPublicKeyHex)
        publishPerRecipientInParallel(relays, recipientKeys) { recipientHex ->
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = recipientHex,
                content = payload,
                rumorTags = listOf(listOf("p", recipientHex))
            )
        }
    }

    suspend fun broadcastDeleteCommentToServers(
        post: fr.galaxie.quarrel.data.local.FeedPostEntity,
        commentId: String,
        comment: fr.galaxie.quarrel.data.local.PostCommentEntity? = null
    ) = withContext(Dispatchers.IO) {
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        if (me.nostrPrivateKeyHex.isBlank()) return@withContext

        val payload = JSONObject().apply {
            put("nx", "delete_comment_post")
            put("commentId", commentId)
            put("postId", post.id)
            put("ts", System.currentTimeMillis())
        }.toString()

        val recipientKeys = resolvePrivateCommentRecipients(post, comment, me.nostrPublicKeyHex)
        publishPerRecipientInParallel(relays, recipientKeys) { recipientHex ->
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = recipientHex,
                content = payload,
                rumorTags = listOf(listOf("p", recipientHex))
            )
        }
    }

    suspend fun broadcastCommentCountToServers(
        post: fr.galaxie.quarrel.data.local.FeedPostEntity,
        count: Int
    ) = withContext(Dispatchers.IO) {
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        if (me.nostrPrivateKeyHex.isBlank()) return@withContext

        val payload = JSONObject().apply {
            put("nx", "comment_count_post")
            put("targetId", post.id)
            put("count", count.coerceAtLeast(0))
            put("ts", System.currentTimeMillis())
        }.toString()

        val recipientKeys = resolveFeedActionRecipients(post, me.nostrPublicKeyHex)
        publishPerRecipientInParallel(relays, recipientKeys) { recipientHex ->
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = recipientHex,
                content = payload,
                rumorTags = listOf(listOf("p", recipientHex))
            )
        }
    }

    suspend fun sendEncryptedServerChat(
        peer: PeerEntity,
        plaintext: String,
        imageBytes: ByteArray? = null,
        replyToId: String? = null,
        replyPreview: String? = null,
        replyImagePath: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!peer.isApproved) {
            return@withContext Result.failure(IllegalStateException("Vous devez d'abord valider l'accès de cet ami."))
        }
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        val me = repository.getOrCreateIdentity()
        val msgId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val replyThumbBytes = repository.prepareCompactReplyThumbnail(replyImagePath)

        if (peer.isGroup) {
            val memberHexes = repository.resolveGroupMemberHexes(peer)
                .filter { !it.equals(me.nostrPublicKeyHex, ignoreCase = true) }
            val allHexes = (memberHexes + me.nostrPublicKeyHex.lowercase()).distinct()
            val (innerJson, compactImg) = buildJsonWithBoundedImage(imageBytes) { imgB64 ->
                JSONObject().apply {
                    put("nx", "group_chat")
                    put("groupId", peer.peerId)
                    put("groupName", peer.displayName)
                    put("members", JSONArray(allHexes))
                    put("senderName", me.displayName)
                    put("id", msgId)
                    put("text", plaintext)
                    put("ts", now)
                    if (replyToId != null) put("replyToId", replyToId)
                    if (replyPreview != null) put("replyPreview", replyPreview)
                    if (replyThumbBytes != null) {
                        put("replyImg", Base64.encodeToString(replyThumbBytes, Base64.NO_WRAP))
                    }
                    if (imgB64.isNotBlank()) {
                        put("img", imgB64)
                    }
                }.toString()
            }

            var relaysReached = 0
            if (relays.isNotEmpty() && memberHexes.isNotEmpty()) {
                val allTargets = (memberHexes + me.nostrPublicKeyHex)
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase() }
                relaysReached = publishPerRecipientInParallel(relays, allTargets) { targetHex ->
                    NostrCrypto.createGiftWrappedEvent(
                        senderPrivHex = me.nostrPrivateKeyHex,
                        recipientPubHex = targetHex,
                        content = innerJson,
                        rumorTags = listOf(listOf("p", targetHex))
                    )
                }
            }
            repository.saveOutgoingServerChat(
                peer = peer,
                messageId = msgId,
                text = plaintext,
                imageBytes = compactImg ?: imageBytes,
                timestampMillis = now,
                delivered = relaysReached > 0 || memberHexes.isEmpty(),
                replyToId = replyToId,
                replyPreview = replyPreview,
                replyImagePath = replyImagePath
            )
            return@withContext Result.success(Unit)
        }

        val theirPubHex = peer.nostrPubHex
            ?: return@withContext Result.failure(IllegalArgumentException("Clé de cet ami manquante"))
        if (relays.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Aucun serveur activé dans Paramètres"))
        }

        val (innerJson, compactImg) = buildJsonWithBoundedImage(imageBytes) { imgB64 ->
            JSONObject().apply {
                put("nx", "chat")
                put("id", msgId)
                put("text", plaintext)
                put("ts", now)
                if (replyToId != null) put("replyToId", replyToId)
                if (replyPreview != null) put("replyPreview", replyPreview)
                if (replyThumbBytes != null) {
                    put("replyImg", Base64.encodeToString(replyThumbBytes, Base64.NO_WRAP))
                }
                if (imgB64.isNotBlank()) {
                    put("img", imgB64)
                }
            }.toString()
        }

        val ev = NostrCrypto.createGiftWrappedEvent(
            senderPrivHex = me.nostrPrivateKeyHex,
            recipientPubHex = theirPubHex,
            content = innerJson,
            rumorTags = listOf(listOf("p", theirPubHex))
        )

        val selfCopy = if (me.nostrPublicKeyHex.isNotBlank()) {
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = me.nostrPublicKeyHex,
                content = innerJson,
                rumorTags = listOf(listOf("p", theirPubHex))
            )
        } else null

        var sentCount = 0
        for (relay in orderRelaysForWrite(relays)) {
            val mainOk = nostrClient.publishEvent(relay.url, ev).isSuccess
            if (mainOk) {
                sentCount++
                if (selfCopy != null) {
                    nostrClient.publishEvent(relay.url, selfCopy)
                }
            }
        }

        repository.saveOutgoingServerChat(
            peer = peer,
            messageId = msgId,
            text = plaintext,
            imageBytes = compactImg ?: imageBytes,
            timestampMillis = now,
            delivered = sentCount > 0,
            replyToId = replyToId,
            replyPreview = replyPreview,
            replyImagePath = replyImagePath
        )
        if (sentCount > 0) Result.success(Unit)
        else Result.failure(Exception("Serveur injoignable pour le moment"))
    }

    suspend fun sendEncryptedControlToPeerOrGroup(
        peer: PeerEntity,
        payload: JSONObject
    ) = withContext(Dispatchers.IO) {
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        val recipients = if (peer.isGroup) {
            repository.resolveGroupMemberHexes(peer)
                .filter { !it.equals(me.nostrPublicKeyHex, ignoreCase = true) }
        } else {
            listOfNotNull(peer.nostrPubHex)
        }
        val text = payload.toString()
        val allTargets = (recipients + me.nostrPublicKeyHex)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
        publishPerRecipientInParallel(relays, allTargets) { targetHex ->
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = targetHex,
                content = text,
                rumorTags = listOf(listOf("p", targetHex))
            )
        }
    }

    suspend fun broadcastPresenceToApprovedPeers(
        activityType: String,
        activityDetail: String,
        isOnline: Boolean = true,
        presenceStatus: String = if (isOnline) "online" else "offline"
    ) =
        withContext(Dispatchers.IO) {
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) return@withContext
            val me = repository.getOrCreateIdentity()
            if (me.nostrPrivateKeyHex.isBlank()) return@withContext
            val payload = JSONObject().apply {
                put("nx", "presence")
                put("online", isOnline)
                put("status", if (isOnline) "online" else "offline")
                put("activityType", activityType)
                put("activityDetail", activityDetail)
                put("ts", System.currentTimeMillis())
            }.toString()
            val recipientHexes = repository.getApprovedServerPeersOnce().mapNotNull { it.nostrPubHex }
            publishPerRecipientInParallel(relays, recipientHexes) { hex ->
                NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = hex,
                    content = payload,
                    rumorTags = listOf(listOf("p", hex))
                )
            }
        }

    suspend fun broadcastLocationToApprovedPeers(lat: Double?, lon: Double?, label: String) =
        withContext(Dispatchers.IO) {
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) return@withContext
            val me = repository.getOrCreateIdentity()
            if (me.nostrPrivateKeyHex.isBlank()) return@withContext
            val payload = JSONObject().apply {
                put("nx", "location")
                if (lat != null && lon != null) {
                    put("lat", lat)
                    put("lon", lon)
                }
                put("label", label)
                put("ts", System.currentTimeMillis())
            }.toString()
            val recipientHexes = repository.getApprovedServerPeersOnce().mapNotNull { it.nostrPubHex }
            publishPerRecipientInParallel(relays, recipientHexes) { hex ->
                NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = hex,
                    content = payload,
                    rumorTags = listOf(listOf("p", hex))
                )
            }
        }

    suspend fun broadcastMyProfileToApprovedPeers() = withContext(Dispatchers.IO) {
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        val me = repository.getOrCreateIdentity()
        if (relays.isEmpty() || me.nostrPrivateKeyHex.isBlank()) return@withContext
        val avBytes = repository.getMyCompactAvatarBytes()
        val avB64 = avBytes?.takeIf { it.size <= 14_000 }?.let { Base64.encodeToString(it, Base64.NO_WRAP) } ?: ""
        val payload = JSONObject().apply {
            put("nx", "profile")
            put("name", me.displayName)
            put("handle", if (me.useHandle) me.normalizedHandle else "")
            if (avB64.isNotBlank()) put("avatar", avB64)
            put("ts", System.currentTimeMillis())
        }.toString()
        val recipientHexes = repository.getApprovedServerPeersOnce().mapNotNull { it.nostrPubHex }
        publishPerRecipientInParallel(relays, recipientHexes) { hex ->
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = hex,
                content = payload,
                rumorTags = listOf(listOf("p", hex))
            )
        }
    }

    suspend fun broadcastMyAvatarToApprovedPeers(avatarBytes: ByteArray) =
        withContext(Dispatchers.IO) {
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) return@withContext
            val me = repository.getOrCreateIdentity()
            if (me.nostrPrivateKeyHex.isBlank()) return@withContext
            val (payload, _) = buildJsonWithBoundedImage(avatarBytes) { imgB64 ->
                JSONObject().apply {
                    put("nx", "avatar")
                    put("img", imgB64)
                    put("ts", System.currentTimeMillis())
                }.toString()
            }
            val recipientHexes = repository.getApprovedServerPeersOnce().mapNotNull { it.nostrPubHex }
            publishPerRecipientInParallel(relays, recipientHexes) { hex ->
                NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = hex,
                    content = payload,
                    rumorTags = listOf(listOf("p", hex))
                )
            }
        }

    suspend fun sendGroupUpdateToMembers(
        group: PeerEntity,
        extraRecipientHexes: List<String> = emptyList()
    ) = withContext(Dispatchers.IO) {
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        val memberHexes = repository.extractGroupMemberHexes(group)
        val allHexes = (memberHexes + me.nostrPublicKeyHex.lowercase())
            .filter { it.isNotBlank() }
            .distinct()
        val recipients = (memberHexes + extraRecipientHexes.map { it.lowercase() })
            .filter { it.isNotBlank() && !it.equals(me.nostrPublicKeyHex, ignoreCase = true) }
            .distinct()
        if (recipients.isEmpty()) return@withContext

        val avBytes = repository.getCompactAvatarBytesForPath(group.avatarPath)
        val payload = JSONObject().apply {
            put("nx", "group_update")
            put("groupId", group.peerId)
            put("groupName", group.displayName)
            put("members", JSONArray(allHexes))
            put("ts", System.currentTimeMillis())
            if (avBytes != null && avBytes.size <= 18_000) {
                put("avatar", Base64.encodeToString(avBytes, Base64.NO_WRAP))
            }
        }.toString()

        publishPerRecipientInParallel(relays, recipients) { targetHex ->
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = targetHex,
                content = payload,
                rumorTags = listOf(listOf("p", targetHex))
            )
        }
    }

    suspend fun leaveGroupAndNotifyMembers(group: PeerEntity) = withContext(Dispatchers.IO) {
        if (!group.isGroup) return@withContext
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        val remainingHexes = repository.extractGroupMemberHexes(group)
            .filter { it.isNotBlank() && !it.equals(me.nostrPublicKeyHex, ignoreCase = true) }
            .distinct()
        if (remainingHexes.isEmpty()) return@withContext

        val avBytes = repository.getCompactAvatarBytesForPath(group.avatarPath)
        val payload = JSONObject().apply {
            put("nx", "group_update")
            put("groupId", group.peerId)
            put("groupName", group.displayName)
            put("members", JSONArray(remainingHexes))
            put("ts", System.currentTimeMillis())
            if (avBytes != null && avBytes.size <= 18_000) {
                put("avatar", Base64.encodeToString(avBytes, Base64.NO_WRAP))
            }
        }.toString()

        publishPerRecipientInParallel(relays, remainingHexes) { targetHex ->
            NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = targetHex,
                content = payload,
                rumorTags = listOf(listOf("p", targetHex))
            )
        }
    }

    suspend fun sendFriendHandshakeOverServers(theirNostrPubHex: String) = withContext(Dispatchers.IO) {
        if (theirNostrPubHex.isBlank()) return@withContext
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext
        val me = repository.getOrCreateIdentity()
        val avBytes = repository.getMyCompactAvatarBytes()
        val helloJson = JSONObject().apply {
            put("nx", "hello")
            put("name", me.displayName)
            if (me.useHandle && me.normalizedHandle.isNotBlank()) {
                put("handle", me.normalizedHandle)
            }
            put("peerId", me.peerId)
            if (avBytes != null && avBytes.size <= 14_000) {
                put("avatar", Base64.encodeToString(avBytes, Base64.NO_WRAP))
            }
        }.toString()
        val ev = NostrCrypto.createGiftWrappedEvent(
            senderPrivHex = me.nostrPrivateKeyHex,
            recipientPubHex = theirNostrPubHex,
            content = helloJson,
            rumorTags = listOf(listOf("p", theirNostrPubHex))
        )
        publishEventToRelaysInParallel(relays, ev)

        if (me.isOnboarded) {
            val presenceJson = JSONObject().apply {
                put("nx", "presence")
                put("name", me.displayName)
                if (me.useHandle && me.normalizedHandle.isNotBlank()) {
                    put("handle", me.normalizedHandle)
                }
                put("online", true)
                put("status", "online")
                put("activityType", if (me.shareActivityStatus) me.activityType else "")
                put("activityDetail", if (me.shareActivityStatus) me.activityDetail else "")
                put("ts", System.currentTimeMillis())
            }.toString()
            val presenceEv = NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = theirNostrPubHex,
                content = presenceJson,
                rumorTags = listOf(listOf("p", theirNostrPubHex))
            )
            publishEventToRelaysInParallel(relays, presenceEv)
        }
    }

    suspend fun publishMyHandleToServers(force: Boolean = false): Int = withContext(Dispatchers.IO) {
        val me = repository.getOrCreateIdentity()
        if (!me.useHandle || !me.publicDirectoryEnabled) return@withContext 0
        if (me.nostrPrivateKeyHex.isBlank() || me.nostrPublicKeyHex.isBlank()) return@withContext 0
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext 0

        val normHandle = me.normalizedHandle
        if (normHandle.isBlank()) return@withContext 0

        val avBytes = repository.getMyCompactAvatarBytes()
        val avB64 = avBytes?.takeIf { it.size <= 14_000 }?.let { Base64.encodeToString(it, Base64.NO_WRAP) } ?: ""

        val publishKey = "${me.nostrPublicKeyHex}:$normHandle:${me.displayName}:${avB64.hashCode()}:${relays.joinToString(",") { it.url }}"
        if (!force && lastPublishedHandleKey == publishKey) return@withContext relays.size

        val tags = buildList {
            add(listOf("d", "nexo-profile"))
            add(listOf("t", "nexo-dir"))
            add(listOf("t", "nexo-h:$normHandle"))
            if (normHandle.length >= 2) {
                add(listOf("t", "nexo-p2:${normHandle.take(2)}"))
            }
            if (normHandle.length >= 3) {
                add(listOf("t", "nexo-p:${normHandle.take(3)}"))
            }
        }
        val contentJson = JSONObject().apply {
            put("handle", normHandle)
            put("nexo_handle", normHandle)
            put("name", me.displayName)
            put("display_name", me.displayName)
            if (avB64.isNotBlank()) put("avatar_b64", avB64)
        }.toString()

        // Only publish kind 30078 when user explicitly opts into public directory (never pollute kind 0)
        val dirEvent = NostrCrypto.createSignedEvent(
            privateKeyHex = me.nostrPrivateKeyHex,
            kind = 30078,
            content = contentJson,
            tags = tags
        )

        var okCount = 0
        for (relay in orderRelaysForWrite(relays)) {
            if (nostrClient.publishEvent(relay.url, dirEvent).isSuccess) {
                okCount++
            }
        }

        if (okCount > 0) {
            lastPublishedHandleKey = publishKey
        }
        okCount
    }

    suspend fun removeMyHandleFromPublicDirectory(): Int = withContext(Dispatchers.IO) {
        lastPublishedHandleKey = null
        val me = repository.getOrCreateIdentity()
        if (me.nostrPrivateKeyHex.isBlank() || me.nostrPublicKeyHex.isBlank()) return@withContext 0
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext 0

        // Overwrite replaceable kind 30078 (d = nexo-profile) with empty payload and no search tags
        val blankProfileEvent = NostrCrypto.createSignedEvent(
            privateKeyHex = me.nostrPrivateKeyHex,
            kind = 30078,
            content = "",
            tags = listOf(listOf("d", "nexo-profile"))
        )
        val deleteRefEvent = NostrCrypto.createSignedEvent(
            privateKeyHex = me.nostrPrivateKeyHex,
            kind = 5,
            content = "",
            tags = listOf(listOf("a", "30078:${me.nostrPublicKeyHex}:nexo-profile"))
        )

        var okCount = 0
        for (relay in orderRelaysForWrite(relays)) {
            val r1 = nostrClient.publishEvent(relay.url, blankProfileEvent)
            nostrClient.publishEvent(relay.url, deleteRefEvent)
            if (r1.isSuccess) okCount++
        }
        okCount
    }

    /**
     * Searches configured Nostr servers for friends matching @handle (or returns directory profiles when blank).
     * Deduplicates exact @handles so only the canonical earliest claimant owns a given @handle.
     */
    suspend fun searchFriendsByHandle(rawQuery: String): Result<List<NostrDirectoryProfile>> =
        withContext(Dispatchers.IO) {
            val trimmed = rawQuery.trim()
            val me = repository.getOrCreateIdentity()

            val blockedHexes = repository.getBlockedPeersOnce()
                .mapNotNull { it.nostrPubHex?.lowercase() }
                .toSet()

            if (trimmed.isNotBlank()) {
                val directHex = NostrCrypto.decodeNpubToHex(trimmed)
                if (directHex != null) {
                    if (directHex.equals(me.nostrPublicKeyHex, ignoreCase = true) ||
                        directHex.lowercase() in blockedHexes
                    ) {
                        return@withContext Result.success(emptyList())
                    }
                    val npub = NostrCrypto.hexToNpub(directHex)
                    val resolved = resolveProfileByPubHex(directHex)
                    return@withContext Result.success(
                        listOf(
                            NostrDirectoryProfile(
                                pubHex = directHex,
                                npub = npub,
                                handle = resolved?.handle?.ifBlank { npub.take(12) } ?: npub.take(12),
                                displayName = resolved?.displayName?.ifBlank { npub.take(16) + "…" }
                                    ?: (npub.take(16) + "…"),
                                createdAtSeconds = resolved?.createdAtSeconds
                                    ?: (System.currentTimeMillis() / 1000L),
                                avatarBase64 = resolved?.avatarBase64
                            )
                        )
                    )
                }
            }

            repository.ensureDefaultFreeEncryptedServersSeeded()
            val relays = orderRelaysForWrite(
                repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            )
            if (relays.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Activez au moins un serveur dans Paramètres pour voir les profils.")
                )
            }

            val normQuery = if (trimmed.isBlank()) "" else HandleCodec.normalizeHandle(trimmed)
            val merged = linkedMapOf<String, NostrDirectoryProfile>()
            var anySuccess = false

            for (relay in relays) {
                val res = if (normQuery.isBlank()) {
                    nostrClient.fetchDirectoryProfiles(relay.url)
                } else {
                    nostrClient.searchProfilesByHandle(relay.url, normQuery)
                }
                res.onSuccess { list ->
                    anySuccess = true
                    for (profile in list) {
                        if (profile.pubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)) continue
                        if (profile.pubHex.lowercase() in blockedHexes) continue
                        val prev = merged[profile.pubHex]
                        if (prev == null || profile.createdAtSeconds >= prev.createdAtSeconds) {
                            merged[profile.pubHex] = profile
                        }
                    }
                }
            }

            if (!anySuccess && merged.isEmpty()) {
                return@withContext Result.failure(Exception("Impossible de joindre les serveurs pour charger les profils."))
            }

            // Enforce 1 owner per @handle (earliest registration keeps the handle)
            val uniqueByHandle = linkedMapOf<String, NostrDirectoryProfile>()
            for (p in merged.values.sortedBy { it.createdAtSeconds }) {
                val hKey = p.handle.lowercase()
                if (!uniqueByHandle.containsKey(hKey)) {
                    uniqueByHandle[hKey] = p
                }
            }

            val sorted = uniqueByHandle.values.sortedWith(
                compareByDescending<NostrDirectoryProfile> { normQuery.isNotBlank() && it.handle == normQuery }
                    .thenByDescending { normQuery.isNotBlank() && it.handle.startsWith(normQuery) }
                    .thenByDescending { it.createdAtSeconds }
            )
            Result.success(sorted)
        }

    private suspend fun resolveProfileByPubHex(pubHex: String): NostrDirectoryProfile? {
        val relays = orderRelaysForWrite(
            repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        )
        if (relays.isEmpty()) return null
        var best: NostrDirectoryProfile? = null
        for (relay in relays.take(2)) {
            val profile = nostrClient.fetchProfileByPubHex(relay.url, pubHex).getOrNull()
            if (profile != null && (best == null || profile.createdAtSeconds >= best.createdAtSeconds)) {
                best = profile
            }
        }
        return best
    }

    internal fun buildJsonWithBoundedImage(
        imageBytes: ByteArray?,
        buildJson: (imgB64: String) -> String
    ): Pair<String, ByteArray?> {
        if (imageBytes == null || imageBytes.isEmpty()) {
            return buildJson("") to null
        }
        val emptyJson = buildJson("")
        val baseBytesSize = emptyJson.toByteArray(StandardCharsets.UTF_8).size
        // Base64 expands 3 bytes -> 4 bytes plus JSON escaping/field overhead
        val maxRawBudget = (((MAX_GIFT_WRAP_RUMOR_BYTES - baseBytesSize) * 3) / 4) - 128
        if (maxRawBudget < 1024) {
            return emptyJson to null
        }

        val compressed = compressForEncryptedRelay(imageBytes, maxRawBudget.coerceAtMost(27_000))
        val candidateB64 = Base64.encodeToString(compressed, Base64.NO_WRAP)
        val candidateJson = buildJson(candidateB64)
        if (candidateJson.toByteArray(StandardCharsets.UTF_8).size <= MAX_GIFT_WRAP_RUMOR_BYTES) {
            return candidateJson to compressed
        }
        // Final fallback pass at strict budget
        val tight = compressForEncryptedRelay(imageBytes, (maxRawBudget * 3) / 4)
        val tightB64 = Base64.encodeToString(tight, Base64.NO_WRAP)
        val tightJson = buildJson(tightB64)
        return if (tightJson.toByteArray(StandardCharsets.UTF_8).size <= MAX_GIFT_WRAP_RUMOR_BYTES) {
            tightJson to tight
        } else {
            emptyJson to null
        }
    }

    internal fun compressForEncryptedRelay(jpegBytes: ByteArray, maxBytes: Int = 26_000): ByteArray {
        return runCatching {
            val raw = PhotoProcessor.decodeSampledBitmapFromBytes(jpegBytes, maxDimension = 640, preferRgb565 = true)
                ?: return jpegBytes.takeIf { it.size <= maxBytes } ?: ByteArray(0)
            var bestBytes = ByteArray(0)
            for (maxDim in listOf(640, 480, 360, 260, 180)) {
                val scale = maxDim.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1).toFloat()
                val scaled = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * scale).toInt().coerceAtLeast(1),
                        (raw.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                } else raw

                // Always re-encode to strip all EXIF/GPS/device metadata and fit NIP-44 GiftWrap budget
                var quality = 70
                var resultBytes: ByteArray
                do {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    resultBytes = out.toByteArray()
                    quality -= 12
                } while (resultBytes.size > maxBytes && quality >= 16)

                if (scaled != raw) scaled.recycle()
                if (bestBytes.isEmpty() || resultBytes.size < bestBytes.size) {
                    bestBytes = resultBytes
                }
                if (bestBytes.size <= maxBytes) break
            }
            raw.recycle()
            bestBytes
        }.getOrElse {
            jpegBytes.takeIf { it.size <= maxBytes } ?: ByteArray(0)
        }
    }

    suspend fun startMastodonOAuth(server: ServerEntity): Result<String> = withContext(Dispatchers.IO) {
        val res = mastodonClient.registerOAuthApp(server.url)
        res.onSuccess { app ->
            pendingOAuthServerId = server.id
            repository.updateServerAuth(
                id = server.id,
                token = server.accessToken,
                handle = server.accountHandle,
                clientId = app.clientId,
                clientSecret = app.clientSecret
            )
        }
        res.map { it.authorizeUrl }
    }

    suspend fun completeMastodonOAuth(code: String): Result<String> = withContext(Dispatchers.IO) {
        val serverId = pendingOAuthServerId
            ?: return@withContext Result.failure(IllegalStateException("Aucune connexion Mastodon en attente"))
        val server = repository.getServerById(serverId)
            ?: return@withContext Result.failure(IllegalStateException("Serveur introuvable"))
        val clientId = server.clientId ?: return@withContext Result.failure(IllegalStateException("Client ID manquant"))
        val clientSecret = server.clientSecret ?: return@withContext Result.failure(IllegalStateException("Client Secret manquant"))

        val tokenRes = mastodonClient.exchangeOAuthCode(server.url, clientId, clientSecret, code)
        val token = tokenRes.getOrElse { return@withContext Result.failure(it) }
        connectMastodonToken(server, token)
    }

    suspend fun connectMastodonToken(server: ServerEntity, rawToken: String): Result<String> =
        withContext(Dispatchers.IO) {
            val token = rawToken.trim()
            val acctRes = mastodonClient.verifyCredentials(server.url, token)
            acctRes.map { info ->
                repository.updateServerAuth(
                    id = server.id,
                    token = token,
                    handle = info.handle,
                    clientId = server.clientId,
                    clientSecret = server.clientSecret
                )
                pendingOAuthServerId = null
                syncAllServers()
                info.handle
            }
        }

    suspend fun disconnectMastodonAccount(server: ServerEntity) = withContext(Dispatchers.IO) {
        repository.updateServerAuth(
            id = server.id,
            token = null,
            handle = null,
            clientId = server.clientId,
            clientSecret = server.clientSecret
        )
    }
}
