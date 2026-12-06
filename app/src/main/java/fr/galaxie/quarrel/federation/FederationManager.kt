package fr.galaxie.quarrel.federation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import fr.galaxie.quarrel.crypto.HandleCodec
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.data.local.GroupAutoAddPolicy
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.data.local.ServerStatus
import fr.galaxie.quarrel.data.local.ServerType
import fr.galaxie.quarrel.data.repository.NexoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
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
    private val _syncState = MutableStateFlow(FederationSyncState())
    val syncState: StateFlow<FederationSyncState> = _syncState.asStateFlow()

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
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext Result.success(norm)

        var anyRelaySuccess = false
        val candidates = mutableListOf<NostrDirectoryProfile>()
        coroutineScope {
            relays.map { relay ->
                async {
                    nostrClient.findExactHandleProfiles(relay.url, norm)
                }
            }.awaitAll().forEach { res ->
                res.onSuccess { list ->
                    anyRelaySuccess = true
                    candidates.addAll(list)
                }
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
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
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
        coroutineScope {
            relays.map { relay ->
                async {
                    if (nostrClient.publishEvent(relay.url, ev).isSuccess) 1 else 0
                }
            }.awaitAll().sum()
        }.also { okCount = it }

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
        val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
        if (relays.isEmpty()) return@withContext false

        val fetched = coroutineScope {
            relays.map { relay ->
                async { nostrClient.fetchPrivateVault(relay.url, me.nostrPublicKeyHex) }
            }.awaitAll()
        }
        val best = fetched.mapNotNull { it.getOrNull() }.maxByOrNull { it.first } ?: return@withContext false
        val localPeersEmpty = repository.getAllPeersIncludingGroupsOnce().isEmpty()
        if (best.first <= me.lastVaultSyncAt && !localPeersEmpty) {
            return@withContext false
        }

        val decrypted = NostrCrypto.nip44Decrypt(me.nostrPrivateKeyHex, me.nostrPublicKeyHex, best.second)
            ?: return@withContext false
        val jsonStr = decompressVaultPayload(decrypted)
        repository.applyEncryptedVaultPayloadJson(jsonStr, best.first)
    }

    /**
     * Syncs ONLY encrypted friend-only items from configured private servers.
     */
    suspend fun syncAllServers(): Int = withContext(Dispatchers.IO) {
        repository.ensureDefaultFreeEncryptedServersSeeded()
        val servers = repository.getEnabledServersOnce()
        if (servers.isEmpty()) {
            _syncState.value = FederationSyncState(
                isSyncing = false,
                summaryMessage = "Ajoutez un serveur privé pour synchroniser vos amis",
                activeServerCount = 0
            )
            return@withContext 0
        }

        _syncState.value = FederationSyncState(
            isSyncing = true,
            summaryMessage = "Synchronisation chiffrée (${servers.size} serveur(s))…",
            activeServerCount = servers.size
        )

        syncCloudVault()

        val me = repository.getOrCreateIdentity()
        if (me.isOnboarded && me.useHandle && me.publicDirectoryEnabled) {
            publishMyHandleToServers(force = false)
        }
        var importedCount = 0
        var connectedCount = 0

        data class DecryptedIncoming(
            val eventId: String,
            val senderPubHex: String,
            val recipientPubHex: String,
            val plaintext: String,
            val createdAtMillis: Long,
            val serverUrl: String
        )

        coroutineScope {
            servers.map { server ->
                async {
                    repository.updateServerStatus(server.id, ServerStatus.CONNECTING, null)
                    when (server.type) {
                        ServerType.NOSTR -> {
                            val res = nostrClient.fetchPrivateEnvelopes(server.url, me.nostrPublicKeyHex)
                            res.onSuccess { envelopes ->
                                connectedCount++
                                repository.updateServerStatus(server.id, ServerStatus.CONNECTED, null)

                                // Decrypt first (Gift Wrap outer timestamps are randomly jittered for privacy)
                                val decryptedList = envelopes.mapNotNull { env ->
                                    if (env.isGiftWrapped && env.rawEventJson != null) {
                                        val unwrapped = NostrCrypto.unwrapGiftWrap(
                                            me.nostrPrivateKeyHex,
                                            env.rawEventJson
                                        ) ?: return@mapNotNull null
                                        DecryptedIncoming(
                                            eventId = unwrapped.eventId,
                                            senderPubHex = unwrapped.senderPubHex,
                                            recipientPubHex = unwrapped.recipientPubHex.ifBlank { me.nostrPublicKeyHex.lowercase() },
                                            plaintext = unwrapped.content,
                                            createdAtMillis = unwrapped.createdAtMillis,
                                            serverUrl = server.url
                                        )
                                    } else {
                                        val isMine = env.senderPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
                                        val otherHex = if (isMine) env.recipientPubHex else env.senderPubHex
                                        val plain = NostrCrypto.nip04Decrypt(
                                            me.nostrPrivateKeyHex,
                                            otherHex,
                                            env.encryptedContent
                                        ) ?: return@mapNotNull null
                                        DecryptedIncoming(
                                            eventId = env.eventId,
                                            senderPubHex = env.senderPubHex.lowercase(),
                                            recipientPubHex = env.recipientPubHex.lowercase(),
                                            plaintext = plain,
                                            createdAtMillis = env.createdAtMillis,
                                            serverUrl = server.url
                                        )
                                    }
                                }.sortedBy { it.createdAtMillis }

                                for (item in decryptedList) {
                                    val isMine = item.senderPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
                                    val decrypted = item.plaintext

                                    val json = runCatching { JSONObject(decrypted) }.getOrNull()
                                    if (json != null && json.has("nx")) {
                                        val nxType = json.optString("nx")
                                        val existingPeer = if (!isMine) {
                                            repository.getPeerByNostrPubHex(item.senderPubHex)
                                        } else {
                                            repository.getPeerByNostrPubHex(item.recipientPubHex)
                                        }

                                        if (!isMine && existingPeer?.isBlocked == true) {
                                            continue
                                        }

                                        if (nxType == "group_chat" || nxType == "group_update") {
                                            val rawGroupId = json.optString("groupId", "")
                                            val normGroupId = if (rawGroupId.startsWith("group_")) rawGroupId else "group_$rawGroupId"
                                            val existingGroup = if (rawGroupId.isNotBlank()) repository.getPeerById(normGroupId) else null
                                            if (!isMine) {
                                                if (existingGroup == null) {
                                                    if (existingPeer?.allowGroupAutoAdd == false) {
                                                        continue
                                                    }
                                                    val allowedByPolicy = when (me.groupAutoAddPolicy) {
                                                        GroupAutoAddPolicy.NOBODY -> false
                                                        GroupAutoAddPolicy.EVERYONE -> true
                                                        else -> existingPeer?.isApproved == true
                                                    }
                                                    if (!allowedByPolicy) {
                                                        continue
                                                    }
                                                } else if (existingGroup.isBlocked || !existingGroup.isApproved) {
                                                    continue
                                                }
                                            }
                                        } else {
                                            if (nxType == "like_post" && !isMine && existingPeer?.isApproved != true) {
                                                continue
                                            }
                                            if (!isMine && existingPeer == null) {
                                                val reqName = json.optString("name", "")
                                                    .ifBlank { json.optString("authorName", "") }
                                                    .ifBlank { json.optString("senderName", "") }
                                                    .ifBlank { NostrCrypto.hexToNpub(item.senderPubHex).take(14) + "…" }
                                                val reqHandle = json.optString("handle", "")
                                                repository.addOrUpdateNostrContact(
                                                    pubHex = item.senderPubHex,
                                                    displayName = reqName,
                                                    handle = reqHandle,
                                                    isApproved = false
                                                )
                                                continue
                                            }

                                            if (!isMine && existingPeer?.isApproved != true) {
                                                continue
                                            }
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
                                            "post" -> {
                                                val postId = json.optString("id", item.eventId)
                                                val authorName = json.optString("authorName", existingPeer?.displayName ?: me.displayName)
                                                val caption = json.optString("caption", "")
                                                val filterName = json.optString("filter", "").ifBlank { null }
                                                val ts = json.optLong("ts", item.createdAtMillis)
                                                val audienceType = json.optString("audienceType", "")
                                                val audienceId = json.optString("audienceId", "")
                                                val rawAudienceLabel = json.optString("audienceLabel", "")
                                                    .removePrefix("Uniquement : groupe ")
                                                    .removePrefix("Uniquement : ")
                                                    .trim()
                                                val resolvedAudiencePeerId = when {
                                                    audienceType == "group" && audienceId.isNotBlank() -> audienceId
                                                    !isMine && (audienceType == "peer" || audienceType == "multi") -> existingPeer?.peerId
                                                    isMine && audienceType == "peer" && audienceId.isNotBlank() ->
                                                        repository.getPeerByNostrPubHex(audienceId)?.peerId ?: audienceId
                                                    isMine && audienceType == "multi" && audienceId.isNotBlank() -> audienceId
                                                    else -> null
                                                }
                                                val resolvedGroupPeer = if (audienceType == "group" && audienceId.isNotBlank()) {
                                                    repository.getPeerById(audienceId)
                                                } else null
                                                val resolvedAudienceLabel = when {
                                                    audienceType == "group" -> resolvedGroupPeer?.displayName
                                                        ?: rawAudienceLabel.ifBlank { "Groupe" }
                                                    !isMine && (audienceType == "peer" || audienceType == "multi") ->
                                                        existingPeer?.displayName ?: authorName
                                                    isMine && (audienceType == "peer" || audienceType == "multi") ->
                                                        rawAudienceLabel.ifBlank {
                                                            repository.getPeerByNostrPubHex(audienceId)?.displayName ?: "Privé"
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
                                                    importedCount++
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
                                                        importedCount++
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
                                                            importedCount++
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
                                                            importedCount++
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
                                                            importedCount++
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
                                                if (targetId.isNotBlank()) {
                                                    val existing = repository.getPostById(targetId)
                                                    val canEdit = existing != null && (
                                                        if (isMine) {
                                                            existing.authorId == me.peerId ||
                                                                existing.authorNostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
                                                        } else {
                                                            existing.authorNostrPubHex.equals(item.senderPubHex, ignoreCase = true) ||
                                                                (existingPeer != null && existing.authorId == existingPeer.peerId)
                                                        }
                                                    )
                                                    if (canEdit) {
                                                        repository.editFeedPost(targetId, newCaption)
                                                    }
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
                                                        val isPlayingMedia = fr.galaxie.quarrel.data.local.ActivityType.isMediaActivity(actType)
                                                        val reportedOnline = json.optBoolean("online", actType.isNotBlank())
                                                        val reportedStatus = json.optString("status", "")
                                                        val fresh = (System.currentTimeMillis() - ts) < 180_000L
                                                        val effectiveOnline = (reportedOnline || isPlayingMedia) && fresh
                                                        val effectiveStatus = if (!effectiveOnline) {
                                                            "offline"
                                                        } else {
                                                            reportedStatus.takeIf { it in setOf("online", "idle", "dnd", "offline") } ?: "online"
                                                        }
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
                                                        val hasCoords = json.has("lat") && json.has("lon") && !json.isNull("lat")
                                                        repository.updatePeerLocation(
                                                            peerId = existingPeer.peerId,
                                                            lat = if (hasCoords) json.optDouble("lat") else null,
                                                            lon = if (hasCoords) json.optDouble("lon") else null,
                                                            label = json.optString("label", ""),
                                                            updatedAt = ts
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
                                        }
                                    } else {
                                        val friendHex = if (isMine) item.recipientPubHex else item.senderPubHex
                                        val existingPeer = repository.getPeerByNostrPubHex(friendHex)
                                        if (existingPeer != null && existingPeer.isApproved && !existingPeer.isBlocked) {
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
                                            if (saved) importedCount++
                                        }
                                    }
                                }
                            }.onFailure { err ->
                                repository.updateServerStatus(
                                    server.id,
                                    ServerStatus.ERROR,
                                    err.localizedMessage ?: "Erreur serveur"
                                )
                            }
                        }

                        ServerType.MASTODON -> {
                            val res = mastodonClient.fetchPrivateConversations(server)
                            res.onSuccess { posts ->
                                connectedCount++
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
                    }
                }
            }.awaitAll()
        }

        repository.markStalePeersOffline(System.currentTimeMillis() - 180_000L)

        _syncState.value = FederationSyncState(
            isSyncing = false,
            summaryMessage = "$connectedCount/${servers.size} serveur(s) privé(s) actif(s)",
            activeServerCount = connectedCount
        )
        importedCount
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

        val compactImageBytes = imageBytes?.let { compressForEncryptedRelay(it) }
        val imgB64 = compactImageBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) } ?: ""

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

            val innerJson = JSONObject().apply {
                put("nx", "post")
                put("id", postId)
                put("authorName", me.displayName)
                put("caption", caption)
                put("filter", filterName ?: "")
                put("ts", System.currentTimeMillis())
                if (audienceType.isNotBlank()) {
                    put("audienceType", audienceType)
                    put("audienceId", audienceId)
                    put("audienceLabel", audienceLabel)
                }
                if (imgB64.isNotBlank()) {
                    put("img", imgB64)
                }
            }.toString()

            val targetFriendHexes = if (distinctTargets.isEmpty()) {
                photoPeers.mapNotNull { it.nostrPubHex }
            } else {
                distinctTargets.flatMap { target ->
                    when {
                        target.isBlocked -> emptyList()
                        target.isGroup -> repository.extractGroupMemberHexes(target)
                            .filter { it.lowercase() !in blockedHexes }
                        else -> listOfNotNull(target.nostrPubHex)
                    }
                }
            }
            val recipientKeys = (targetFriendHexes + me.nostrPublicKeyHex)
                .filter { it.isNotBlank() }
                .distinct()
            for (relay in nostrRelays) {
                var relayOk = false
                for (recipientHex in recipientKeys) {
                    val ev = NostrCrypto.createGiftWrappedEvent(
                        senderPrivHex = me.nostrPrivateKeyHex,
                        recipientPubHex = recipientHex,
                        content = innerJson,
                        rumorTags = listOf(listOf("p", recipientHex))
                    )
                    if (nostrClient.publishEvent(relay.url, ev).isSuccess) {
                        relayOk = true
                    }
                }
                if (relayOk) serversReached++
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

            for (recipientHex in recipientKeys) {
                val ev = NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = recipientHex,
                    content = payload,
                    rumorTags = listOf(listOf("p", recipientHex))
                )
                for (relay in relays) {
                    nostrClient.publishEvent(relay.url, ev)
                }
            }
        }

    suspend fun broadcastEditPostToServers(postId: String, newCaption: String) =
        withContext(Dispatchers.IO) {
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) return@withContext
            val me = repository.getOrCreateIdentity()
            if (me.nostrPrivateKeyHex.isBlank()) return@withContext
            val photoPeers = repository.getApprovedServerPeersForPhotosOnce()
            val payload = JSONObject().apply {
                put("nx", "edit_post")
                put("targetId", postId)
                put("newCaption", newCaption)
                put("ts", System.currentTimeMillis())
            }.toString()
            val recipientKeys = (photoPeers.mapNotNull { it.nostrPubHex } + me.nostrPublicKeyHex)
                .filter { it.isNotBlank() }
                .distinct()
            for (recipientHex in recipientKeys) {
                val ev = NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = recipientHex,
                    content = payload,
                    rumorTags = listOf(listOf("p", recipientHex))
                )
                for (relay in relays) {
                    nostrClient.publishEvent(relay.url, ev)
                }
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
        for (recipientHex in recipientKeys) {
            val ev = NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = recipientHex,
                content = payload,
                rumorTags = listOf(listOf("p", recipientHex))
            )
            for (relay in relays) {
                nostrClient.publishEvent(relay.url, ev)
            }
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
        val compactImg = imageBytes?.let { compressForEncryptedRelay(it) }
        val replyThumbBytes = repository.prepareCompactReplyThumbnail(replyImagePath)

        if (peer.isGroup) {
            val memberHexes = repository.extractGroupMemberHexes(peer)
                .filter { !it.equals(me.nostrPublicKeyHex, ignoreCase = true) }
            val allHexes = (memberHexes + me.nostrPublicKeyHex.lowercase()).distinct()
            val innerJson = JSONObject().apply {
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
                if (compactImg != null) {
                    put("img", Base64.encodeToString(compactImg, Base64.NO_WRAP))
                }
            }.toString()

            var sentCount = 0
            if (relays.isNotEmpty() && memberHexes.isNotEmpty()) {
                for (memberHex in memberHexes) {
                    val ev = NostrCrypto.createGiftWrappedEvent(
                        senderPrivHex = me.nostrPrivateKeyHex,
                        recipientPubHex = memberHex,
                        content = innerJson,
                        rumorTags = listOf(listOf("p", memberHex))
                    )
                    for (relay in relays) {
                        if (nostrClient.publishEvent(relay.url, ev).isSuccess) sentCount++
                    }
                }
                if (sentCount > 0 && me.nostrPublicKeyHex.isNotBlank()) {
                    val selfCopy = NostrCrypto.createGiftWrappedEvent(
                        senderPrivHex = me.nostrPrivateKeyHex,
                        recipientPubHex = me.nostrPublicKeyHex,
                        content = innerJson,
                        rumorTags = listOf(listOf("p", me.nostrPublicKeyHex))
                    )
                    relays.firstOrNull()?.let { nostrClient.publishEvent(it.url, selfCopy) }
                }
            }
            repository.saveOutgoingServerChat(
                peer = peer,
                messageId = msgId,
                text = plaintext,
                imageBytes = compactImg ?: imageBytes,
                timestampMillis = now,
                delivered = sentCount > 0 || memberHexes.isEmpty(),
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

        val innerJson = JSONObject().apply {
            put("nx", "chat")
            put("id", msgId)
            put("text", plaintext)
            put("ts", now)
            if (replyToId != null) put("replyToId", replyToId)
            if (replyPreview != null) put("replyPreview", replyPreview)
            if (replyThumbBytes != null) {
                put("replyImg", Base64.encodeToString(replyThumbBytes, Base64.NO_WRAP))
            }
            if (compactImg != null) {
                put("img", Base64.encodeToString(compactImg, Base64.NO_WRAP))
            }
        }.toString()

        val ev = NostrCrypto.createGiftWrappedEvent(
            senderPrivHex = me.nostrPrivateKeyHex,
            recipientPubHex = theirPubHex,
            content = innerJson,
            rumorTags = listOf(listOf("p", theirPubHex))
        )

        var sentCount = 0
        for (relay in relays) {
            if (nostrClient.publishEvent(relay.url, ev).isSuccess) {
                sentCount++
            }
        }
        // Self-copy Gift Wrap so sent messages remain recoverable on nsec restore without leaking metadata
        if (sentCount > 0 && me.nostrPublicKeyHex.isNotBlank()) {
            val selfCopy = NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = me.nostrPublicKeyHex,
                content = innerJson,
                rumorTags = listOf(listOf("p", theirPubHex))
            )
            relays.firstOrNull()?.let { nostrClient.publishEvent(it.url, selfCopy) }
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
            repository.extractGroupMemberHexes(peer)
                .filter { !it.equals(me.nostrPublicKeyHex, ignoreCase = true) }
        } else {
            listOfNotNull(peer.nostrPubHex)
        }
        val text = payload.toString()
        var sentAny = false
        for (targetHex in recipients) {
            val ev = NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = targetHex,
                content = text,
                rumorTags = listOf(listOf("p", targetHex))
            )
            for (relay in relays) {
                if (nostrClient.publishEvent(relay.url, ev).isSuccess) sentAny = true
            }
        }
        if (sentAny && me.nostrPublicKeyHex.isNotBlank()) {
            val selfCopy = NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = me.nostrPublicKeyHex,
                content = text,
                rumorTags = listOf(listOf("p", me.nostrPublicKeyHex))
            )
            relays.firstOrNull()?.let { nostrClient.publishEvent(it.url, selfCopy) }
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
            val payload = JSONObject().apply {
                put("nx", "presence")
                put("online", isOnline)
                put("status", presenceStatus)
                put("activityType", activityType)
                put("activityDetail", activityDetail)
                put("ts", System.currentTimeMillis())
            }.toString()
            val friends = repository.getApprovedServerPeersOnce()
            for (friend in friends) {
                val hex = friend.nostrPubHex ?: continue
                val ev = NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = hex,
                    content = payload,
                    rumorTags = listOf(listOf("p", hex))
                )
                for (relay in relays) {
                    nostrClient.publishEvent(relay.url, ev)
                }
            }
        }

    suspend fun broadcastLocationToApprovedPeers(lat: Double?, lon: Double?, label: String) =
        withContext(Dispatchers.IO) {
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) return@withContext
            val me = repository.getOrCreateIdentity()
            val payload = JSONObject().apply {
                put("nx", "location")
                if (lat != null && lon != null) {
                    put("lat", lat)
                    put("lon", lon)
                }
                put("label", label)
                put("ts", System.currentTimeMillis())
            }.toString()
            val friends = repository.getApprovedServerPeersOnce()
            for (friend in friends) {
                val hex = friend.nostrPubHex ?: continue
                val ev = NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = hex,
                    content = payload,
                    rumorTags = listOf(listOf("p", hex))
                )
                for (relay in relays) {
                    nostrClient.publishEvent(relay.url, ev)
                }
            }
        }

    suspend fun broadcastMyAvatarToApprovedPeers(avatarBytes: ByteArray) =
        withContext(Dispatchers.IO) {
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) return@withContext
            val me = repository.getOrCreateIdentity()
            val payload = JSONObject().apply {
                put("nx", "avatar")
                put("img", Base64.encodeToString(avatarBytes, Base64.NO_WRAP))
                put("ts", System.currentTimeMillis())
            }.toString()
            val friends = repository.getApprovedServerPeersOnce()
            for (friend in friends) {
                val hex = friend.nostrPubHex ?: continue
                val ev = NostrCrypto.createGiftWrappedEvent(
                    senderPrivHex = me.nostrPrivateKeyHex,
                    recipientPubHex = hex,
                    content = payload,
                    rumorTags = listOf(listOf("p", hex))
                )
                for (relay in relays) {
                    nostrClient.publishEvent(relay.url, ev)
                }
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

        for (targetHex in recipients) {
            val ev = NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = targetHex,
                content = payload,
                rumorTags = listOf(listOf("p", targetHex))
            )
            for (relay in relays) {
                nostrClient.publishEvent(relay.url, ev)
            }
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

        for (targetHex in remainingHexes) {
            val ev = NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = me.nostrPrivateKeyHex,
                recipientPubHex = targetHex,
                content = payload,
                rumorTags = listOf(listOf("p", targetHex))
            )
            for (relay in relays) {
                nostrClient.publishEvent(relay.url, ev)
            }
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
            if (avBytes != null) {
                put("avatar", Base64.encodeToString(avBytes, Base64.NO_WRAP))
            }
        }.toString()
        val ev = NostrCrypto.createGiftWrappedEvent(
            senderPrivHex = me.nostrPrivateKeyHex,
            recipientPubHex = theirNostrPubHex,
            content = helloJson,
            rumorTags = listOf(listOf("p", theirNostrPubHex))
        )
        for (relay in relays) {
            nostrClient.publishEvent(relay.url, ev)
        }
        if (me.isOnboarded) {
            val effectiveStatus = when {
                me.discordUserId.isNotBlank() && me.discordStatus != "offline" -> me.discordStatus
                else -> "online"
            }
            val presenceJson = JSONObject().apply {
                put("nx", "presence")
                put("online", true)
                put("status", effectiveStatus)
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
            for (relay in relays) {
                nostrClient.publishEvent(relay.url, presenceEv)
            }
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
        coroutineScope {
            relays.map { relay ->
                async {
                    val r1 = nostrClient.publishEvent(relay.url, dirEvent)
                    if (r1.isSuccess) 1 else 0
                }
            }.awaitAll().sum()
        }.also { okCount = it }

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

        coroutineScope {
            relays.map { relay ->
                async {
                    val r1 = nostrClient.publishEvent(relay.url, blankProfileEvent)
                    nostrClient.publishEvent(relay.url, deleteRefEvent)
                    if (r1.isSuccess) 1 else 0
                }
            }.awaitAll().sum()
        }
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
                    return@withContext Result.success(
                        listOf(
                            NostrDirectoryProfile(
                                pubHex = directHex,
                                npub = npub,
                                handle = npub.take(12),
                                displayName = npub.take(16) + "…",
                                createdAtSeconds = System.currentTimeMillis() / 1000L
                            )
                        )
                    )
                }
            }

            repository.ensureDefaultFreeEncryptedServersSeeded()
            val relays = repository.getEnabledServersOnce().filter { it.type == ServerType.NOSTR }
            if (relays.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Activez au moins un serveur dans Paramètres pour voir les profils.")
                )
            }

            val normQuery = if (trimmed.isBlank()) "" else HandleCodec.normalizeHandle(trimmed)
            val merged = linkedMapOf<String, NostrDirectoryProfile>()
            var anySuccess = false

            coroutineScope {
                relays.map { relay ->
                    async {
                        if (normQuery.isBlank()) {
                            nostrClient.fetchDirectoryProfiles(relay.url)
                        } else {
                            nostrClient.searchProfilesByHandle(relay.url, normQuery)
                        }
                    }
                }.awaitAll().forEach { res ->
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

    private fun compressForEncryptedRelay(jpegBytes: ByteArray): ByteArray {
        return runCatching {
            val raw = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return jpegBytes
            val maxDim = 640
            val scale = maxDim.toFloat() / maxOf(raw.width, raw.height).toFloat()
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(1),
                    (raw.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else raw

            // Always re-encode to strip all EXIF/GPS/device metadata and fit within NIP-44 64KB limit
            var quality = 70
            var resultBytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                resultBytes = out.toByteArray()
                quality -= 12
            } while (resultBytes.size > 36_000 && quality >= 22)

            if (scaled != raw) scaled.recycle()
            raw.recycle()
            resultBytes
        }.getOrDefault(jpegBytes)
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
