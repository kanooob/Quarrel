package fr.galaxie.quarrel.p2p

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import fr.galaxie.quarrel.data.local.OutboxPacketEntity
import fr.galaxie.quarrel.data.local.PacketKind
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

data class P2pStatus(
    val isListening: Boolean = false,
    val localIp: String = "127.0.0.1",
    val listenPort: Int = 0,
    val isSyncing: Boolean = false,
    val lastSyncMessage: String = "Prêt (sans serveur)",
    val pendingPeerRequests: List<PeerInvitePayload> = emptyList()
)

class P2pEngine(
    private val context: Context,
    private val repository: NexoRepository
) {
    companion object {
        private const val SERVICE_TYPE = "_nexo._tcp."
        private const val SERVICE_PREFIX = "nexo_"
        private const val SOCKET_TIMEOUT_MS = 4500
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(P2pStatus())
    val status: StateFlow<P2pStatus> = _status.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    private val nsdManager: NsdManager? by lazy {
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    @Volatile
    private var isStarted = false

    @Volatile
    var onCallPacketReceived: ((senderId: String, json: JSONObject) -> Unit)? = null

    fun start() {
        if (isStarted) return
        isStarted = true
        scope.launch {
            val identity = repository.getOrCreateIdentity()
            startTcpServer(identity.peerId)
            acquireMulticastLock()
            registerNsdService(identity.peerId, _status.value.listenPort)
            startNsdDiscovery(identity.peerId)
            syncWithAllPeers()
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        unregisterNsd()
        stopNsdDiscovery()
        releaseMulticastLock()
        scope.launch {
            repository.markAllPeersOffline()
        }
        _status.update {
            it.copy(
                isListening = false,
                listenPort = 0,
                lastSyncMessage = "En veille (hors ligne)"
            )
        }
    }

    private fun startTcpServer(myPeerId: String) {
        try {
            val server = ServerSocket(0).apply { reuseAddress = true }
            serverSocket = server
            val port = server.localPort
            val localIp = InviteLinkCodec.getLocalIpv4Address()
            _status.update {
                it.copy(
                    isListening = true,
                    localIp = localIp,
                    listenPort = port,
                    lastSyncMessage = "Écoute P2P active • $localIp:$port"
                )
            }
            acceptJob = scope.launch {
                while (isActive && !server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    launch { handleIncomingConnection(client, myPeerId) }
                }
            }
        } catch (e: Exception) {
            _status.update {
                it.copy(
                    isListening = false,
                    lastSyncMessage = "Port P2P indisponible : ${e.localizedMessage ?: "erreur"}"
                )
            }
        }
    }

    private suspend fun handleIncomingConnection(socket: Socket, myPeerId: String) {
        socket.use { s ->
            runCatching {
                s.soTimeout = SOCKET_TIMEOUT_MS
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val writer = BufferedWriter(OutputStreamWriter(s.getOutputStream()))
                val line = reader.readLine() ?: return
                val request = JSONObject(line)
                val type = request.optString("type", "")
                val senderId = request.optString("senderId", "")
                val senderName = request.optString("senderName", "")
                val senderPub = request.optString("senderPubKey", "")
                val senderPort = request.optInt("senderPort", 0)
                val senderNostrPubHex = request.optString("senderNostrPubHex", "").trim().lowercase()
                val senderHandle = request.optString("senderHandle", "").trim()
                val remoteHost = s.inetAddress?.hostAddress ?: ""

                if (senderId.isNotBlank() && senderId != myPeerId) {
                    val existing = repository.getPeerById(senderId)
                    if (existing?.isBlocked == true) {
                        // Blocked peers cannot update endpoints or create pending requests
                    } else if (existing != null && existing.isApproved) {
                        val effectivePort = if (senderPort > 0) senderPort else existing.lastPort
                        val effectiveHost = remoteHost.ifBlank { existing.lastHost }
                        repository.updatePeerEndpoint(senderId, effectiveHost, effectivePort, true)
                        if (senderNostrPubHex.length == 64 || senderHandle.isNotBlank()) {
                            repository.linkPeerNostrIdentity(senderId, senderNostrPubHex, senderHandle)
                        }
                        if (!existing.hasCustomNickname && senderName.isNotBlank() && senderName != existing.displayName) {
                            repository.addOrUpdatePeer(
                                peerId = existing.peerId,
                                displayName = senderName,
                                publicKeyBase64 = existing.publicKeyBase64,
                                host = effectiveHost,
                                port = effectivePort,
                                nostrPubHex = senderNostrPubHex.ifBlank { existing.nostrPubHex.orEmpty() },
                                handle = senderHandle.ifBlank { existing.handle },
                                isApproved = true
                            )
                        }
                    } else if (existing == null && senderPub.isNotBlank()) {
                        addPendingPeerRequest(
                            PeerInvitePayload(
                                peerId = senderId,
                                displayName = senderName.ifBlank {
                                    if (senderHandle.isNotBlank()) "@$senderHandle" else "Ami à proximité"
                                },
                                publicKeyBase64 = senderPub,
                                host = remoteHost,
                                port = senderPort,
                                nostrPubHex = senderNostrPubHex
                            )
                        )
                    }
                }

                when (type) {
                    "HELLO" -> {
                        val me = repository.getOrCreateIdentity()
                        val ack = JSONObject().apply {
                            put("type", "HELLO_ACK")
                            put("senderId", me.peerId)
                            put("senderName", me.displayName)
                            put("senderPubKey", me.publicKeyBase64)
                            put("senderPort", _status.value.listenPort)
                            if (me.nostrPublicKeyHex.isNotBlank()) {
                                put("senderNostrPubHex", me.nostrPublicKeyHex.lowercase())
                            }
                            if (me.handle.isNotBlank()) {
                                put("senderHandle", me.handle)
                            }
                        }
                        writer.write(ack.toString())
                        writer.newLine()
                        writer.flush()
                    }

                    "PUSH_PACKET" -> {
                        val packetId = request.getString("packetId")
                        val packetKind = request.getString("packetKind")
                        val ivBase64 = request.getString("ivBase64")
                        val cipherBase64 = request.getString("cipherBase64")
                        val ok = repository.receiveEncryptedPacket(
                            senderId = senderId,
                            packetId = packetId,
                            packetKind = packetKind,
                            ivBase64 = ivBase64,
                            cipherBase64 = cipherBase64,
                            markUnread = true
                        )
                        val reply = JSONObject().apply {
                            put("type", "ACK")
                            put("accepted", ok)
                            put("packetIds", JSONArray().apply { if (ok) put(packetId) })
                        }
                        writer.write(reply.toString())
                        writer.newLine()
                        writer.flush()
                    }

                    "SYNC_REQUEST" -> {
                        val peer = repository.getPeerById(senderId)
                        val packetsJson = JSONArray()
                        if (peer != null && !peer.isBlocked) {
                            val sinceTs = request.optLong("sinceFeedTimestamp", 0L)
                            val knownArr = request.optJSONArray("knownPostIds") ?: JSONArray()
                            val knownIds = buildSet {
                                for (i in 0 until knownArr.length()) {
                                    add(knownArr.optString(i))
                                }
                            }
                            val pendingOutbox = repository.getPendingPacketsForPeer(peer.peerId)
                            val missingPosts = repository.getMyPostsMissingForPeer(
                                peer = peer,
                                sinceTimestamp = sinceTs,
                                knownPostIds = knownIds
                            )
                            val combined = (pendingOutbox + missingPosts)
                                .distinctBy { it.packetId }
                            for (pkt in combined) {
                                packetsJson.put(packetToJson(pkt))
                            }
                        }
                        val me = repository.getOrCreateIdentity()
                        val response = JSONObject().apply {
                            put("type", "SYNC_RESPONSE")
                            put("senderId", me.peerId)
                            put("packets", packetsJson)
                        }
                        writer.write(response.toString())
                        writer.newLine()
                        writer.flush()

                        // Wait for ACK of delivered packets
                        val ackLine = reader.readLine()
                        if (ackLine != null) {
                            val ackObj = JSONObject(ackLine)
                            if (ackObj.optString("type") == "ACK") {
                                val ackArr = ackObj.optJSONArray("packetIds") ?: JSONArray()
                                val ackIds = buildList {
                                    for (i in 0 until ackArr.length()) {
                                        add(ackArr.optString(i))
                                    }
                                }
                                if (ackIds.isNotEmpty()) {
                                    repository.markPacketsAcked(ackIds)
                                }
                            }
                        }
                    }

                    "CALL_PACKET" -> {
                        val peer = repository.getPeerById(senderId)
                        val payloadStr = request.optString("payload", "")
                        val accepted = if (peer != null && peer.isApproved && !peer.isBlocked && payloadStr.isNotBlank()) {
                            val payloadJson = runCatching { JSONObject(payloadStr) }.getOrNull()
                            if (payloadJson != null) {
                                onCallPacketReceived?.invoke(peer.peerId, payloadJson)
                                true
                            } else false
                        } else false
                        val reply = JSONObject().apply {
                            put("type", "ACK")
                            put("accepted", accepted)
                        }
                        writer.write(reply.toString())
                        writer.newLine()
                        writer.flush()
                    }
                }
            }
        }
    }

    fun addPendingPeerRequest(payload: PeerInvitePayload) {
        var added = false
        _status.update { state ->
            if (state.pendingPeerRequests.any { it.peerId == payload.peerId }) {
                state
            } else {
                added = true
                state.copy(pendingPeerRequests = state.pendingPeerRequests + payload)
            }
        }
        if (added) {
            scope.launch {
                val me = repository.getOrCreateIdentity()
                if (me.notificationsEnabled && me.notifyFriendRequests) {
                    fr.galaxie.quarrel.notifications.NexoNotificationHelper.notifyFriendAccessRequest(
                        context = context,
                        peerId = payload.peerId,
                        senderName = payload.displayName
                    )
                }
            }
        }
    }

    fun dismissPendingRequest(peerId: String) {
        _status.update { state ->
            state.copy(
                pendingPeerRequests = state.pendingPeerRequests.filterNot { it.peerId == peerId }
            )
        }
    }

    suspend fun addPeerAndSync(payload: PeerInvitePayload): Result<PeerEntity> =
        withContext(Dispatchers.IO) {
            val me = repository.getOrCreateIdentity()
            if (payload.peerId == me.peerId) {
                return@withContext Result.failure(
                    IllegalArgumentException("Vous ne pouvez pas ajouter votre propre appareil.")
                )
            }
            val peer = repository.addOrUpdatePeer(
                peerId = payload.peerId,
                displayName = payload.displayName,
                publicKeyBase64 = payload.publicKeyBase64,
                host = payload.host,
                port = payload.port,
                nostrPubHex = payload.nostrPubHex,
                isApproved = true
            )
            dismissPendingRequest(peer.peerId)
            sendHello(peer)
            syncWithPeer(peer)
            Result.success(repository.getPeerById(peer.peerId) ?: peer)
        }

    suspend fun sendChatMessage(
        peerId: String,
        text: String,
        imageBytes: ByteArray? = null,
        replyToId: String? = null,
        replyPreview: String? = null,
        replyImagePath: String? = null
    ) {
        withContext(Dispatchers.IO) {
            val peer = repository.getPeerById(peerId) ?: return@withContext
            val (_, packet) = repository.createOutgoingChatMessage(
                peer = peer,
                text = text,
                imageBytes = imageBytes,
                replyToId = replyToId,
                replyPreview = replyPreview,
                replyImagePath = replyImagePath
            )
            val pushed = pushPacketToPeer(peer, packet)
            if (pushed) {
                repository.markPacketsAcked(listOf(packet.packetId))
                _status.update {
                    it.copy(lastSyncMessage = "Message chiffré reçu par ${peer.displayName}")
                }
            } else {
                _status.update {
                    it.copy(
                        lastSyncMessage = "${peer.displayName} hors ligne • message gardé sur votre appareil"
                    )
                }
            }
        }
    }

    suspend fun sendControlPacketToPeer(
        peerId: String,
        ctrlJson: JSONObject,
        queueIfOffline: Boolean = false
    ) {
        withContext(Dispatchers.IO) {
            val peer = repository.getPeerById(peerId) ?: return@withContext
            if (peer.publicKeyBase64.isBlank()) return@withContext
            val me = repository.getOrCreateIdentity()
            val packetId = "ctrl_${java.util.UUID.randomUUID()}"
            val sharedKey = fr.galaxie.quarrel.crypto.CryptoManager.deriveSharedKey(me.privateKeyBase64, peer.publicKeyBase64)
            val encrypted = fr.galaxie.quarrel.crypto.CryptoManager.encrypt(
                sharedKey = sharedKey,
                plaintext = ctrlJson.toString().toByteArray(java.nio.charset.StandardCharsets.UTF_8),
                aad = "${me.peerId}->${peer.peerId}:$packetId"
            )
            val pkt = OutboxPacketEntity(
                packetId = packetId,
                targetPeerId = peer.peerId,
                packetKind = PacketKind.CHAT,
                relatedEntityId = packetId,
                ivBase64 = encrypted.ivBase64,
                cipherBase64 = encrypted.cipherBase64,
                createdAt = System.currentTimeMillis(),
                delivered = false
            )
            if (queueIfOffline) {
                repository.saveOutboxPacket(pkt)
            }
            if (pushPacketToPeer(peer, pkt) && queueIfOffline) {
                repository.markPacketsAcked(listOf(pkt.packetId))
            }
        }
    }

    suspend fun publishFeedPost(
        caption: String,
        imageBytes: ByteArray?,
        filterName: String?,
        targetAudiencePeers: List<PeerEntity> = emptyList()
    ) {
        withContext(Dispatchers.IO) {
            val (_, packets) = repository.createLocalOrP2pFeedPost(
                caption = caption,
                imageBytes = imageBytes,
                filterName = filterName,
                targetAudiencePeers = targetAudiencePeers
            )
            var deliveredCount = 0
            for (packet in packets) {
                val peer = repository.getPeerById(packet.targetPeerId) ?: continue
                if (pushPacketToPeer(peer, packet)) {
                    repository.markPacketsAcked(listOf(packet.packetId))
                    deliveredCount++
                }
            }
            _status.update {
                it.copy(
                    lastSyncMessage = if (packets.isEmpty()) {
                        "Publié dans votre fil local"
                    } else {
                        "Publié • reçu en direct par $deliveredCount/${packets.size} amis"
                    }
                )
            }
        }
    }

    suspend fun pushPacketsForPost(packets: List<OutboxPacketEntity>): Int = withContext(Dispatchers.IO) {
        var deliveredCount = 0
        for (packet in packets) {
            val peer = repository.getPeerById(packet.targetPeerId) ?: continue
            if (pushPacketToPeer(peer, packet)) {
                repository.markPacketsAcked(listOf(packet.packetId))
                deliveredCount++
            }
        }
        deliveredCount
    }

    suspend fun sendCallPacketToPeer(peer: PeerEntity, payload: JSONObject): Boolean =
        withContext(Dispatchers.IO) {
            if (peer.lastHost.isBlank() || peer.lastPort <= 0) return@withContext false
            val me = repository.getOrCreateIdentity()
            runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(peer.lastHost, peer.lastPort), 1800)
                    socket.soTimeout = 1800
                    val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                    val msg = JSONObject().apply {
                        put("type", "CALL_PACKET")
                        put("senderId", me.peerId)
                        put("senderName", me.displayName)
                        put("senderPubKey", me.publicKeyBase64)
                        put("senderPort", _status.value.listenPort)
                        if (me.nostrPublicKeyHex.isNotBlank()) {
                            put("senderNostrPubHex", me.nostrPublicKeyHex.lowercase())
                        }
                        if (me.handle.isNotBlank()) {
                            put("senderHandle", me.handle)
                        }
                        put("payload", payload.toString())
                    }
                    writer.write(msg.toString())
                    writer.newLine()
                    writer.flush()
                    val line = reader.readLine() ?: return@runCatching false
                    JSONObject(line).optBoolean("accepted", false)
                }
            }.getOrDefault(false)
        }

    fun triggerSyncNow() {
        scope.launch {
            syncWithAllPeers()
        }
    }

    suspend fun syncWithAllPeers() = withContext(Dispatchers.IO) {
        val peers = repository.getAllPeersOnce()
        if (peers.isEmpty()) {
            _status.update {
                it.copy(isSyncing = false, lastSyncMessage = "Aucun contact ajouté pour le moment")
            }
            return@withContext
        }
        _status.update {
            it.copy(isSyncing = true, lastSyncMessage = "Synchronisation directe avec ${peers.size} contact(s)…")
        }
        var onlineCount = 0
        var receivedItems = 0
        for (peer in peers) {
            val result = syncWithPeer(peer)
            if (result.first) onlineCount++
            receivedItems += result.second
        }
        _status.update {
            it.copy(
                isSyncing = false,
                lastSyncMessage = when {
                    receivedItems > 0 -> "$receivedItems élément(s) récupéré(s) en direct ($onlineCount en ligne)"
                    onlineCount > 0 -> "$onlineCount contact(s) en ligne • à jour"
                    else -> "Contacts hors ligne • synchronisation auto au retour"
                }
            )
        }
    }

    private suspend fun sendHello(peer: PeerEntity) {
        if (peer.lastHost.isBlank() || peer.lastPort <= 0) return
        val me = repository.getOrCreateIdentity()
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(peer.lastHost, peer.lastPort), SOCKET_TIMEOUT_MS)
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val hello = JSONObject().apply {
                    put("type", "HELLO")
                    put("senderId", me.peerId)
                    put("senderName", me.displayName)
                    put("senderPubKey", me.publicKeyBase64)
                    put("senderPort", _status.value.listenPort)
                    if (me.nostrPublicKeyHex.isNotBlank()) {
                        put("senderNostrPubHex", me.nostrPublicKeyHex.lowercase())
                    }
                    if (me.handle.isNotBlank()) {
                        put("senderHandle", me.handle)
                    }
                }
                writer.write(hello.toString())
                writer.newLine()
                writer.flush()
                val line = reader.readLine()
                if (line != null) {
                    val reply = JSONObject(line)
                    if (reply.optString("type") == "HELLO_ACK") {
                        repository.updatePeerEndpoint(peer.peerId, peer.lastHost, peer.lastPort, true)
                        val ackHex = reply.optString("senderNostrPubHex", "").trim().lowercase()
                        val ackHandle = reply.optString("senderHandle", "").trim()
                        val ackName = reply.optString("senderName", "").trim()
                        if (ackHex.length == 64 || ackHandle.isNotBlank()) {
                            repository.linkPeerNostrIdentity(peer.peerId, ackHex, ackHandle)
                        }
                        if (!peer.hasCustomNickname && ackName.isNotBlank() && ackName != peer.displayName) {
                            repository.addOrUpdatePeer(
                                peerId = peer.peerId,
                                displayName = ackName,
                                publicKeyBase64 = peer.publicKeyBase64,
                                host = peer.lastHost,
                                port = peer.lastPort,
                                nostrPubHex = ackHex.ifBlank { peer.nostrPubHex.orEmpty() },
                                handle = ackHandle.ifBlank { peer.handle },
                                isApproved = true
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun pushPacketToPeer(peer: PeerEntity, packet: OutboxPacketEntity): Boolean {
        if (peer.lastHost.isBlank() || peer.lastPort <= 0) return false
        val me = repository.getOrCreateIdentity()
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(peer.lastHost, peer.lastPort), SOCKET_TIMEOUT_MS)
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                val msg = JSONObject().apply {
                    put("type", "PUSH_PACKET")
                    put("senderId", me.peerId)
                    put("senderName", me.displayName)
                    put("senderPubKey", me.publicKeyBase64)
                    put("senderPort", _status.value.listenPort)
                    if (me.nostrPublicKeyHex.isNotBlank()) {
                        put("senderNostrPubHex", me.nostrPublicKeyHex.lowercase())
                    }
                    if (me.handle.isNotBlank()) {
                        put("senderHandle", me.handle)
                    }
                    put("packetId", packet.packetId)
                    put("packetKind", packet.packetKind)
                    put("ivBase64", packet.ivBase64)
                    put("cipherBase64", packet.cipherBase64)
                }
                writer.write(msg.toString())
                writer.newLine()
                writer.flush()
                val replyLine = reader.readLine() ?: return@runCatching false
                val reply = JSONObject(replyLine)
                val accepted = reply.optBoolean("accepted", false)
                if (accepted) {
                    repository.updatePeerEndpoint(peer.peerId, peer.lastHost, peer.lastPort, true)
                }
                accepted
            }
        }.getOrElse {
            repository.updatePeerEndpoint(peer.peerId, peer.lastHost, peer.lastPort, false)
            false
        }
    }

    private suspend fun syncWithPeer(peer: PeerEntity): Pair<Boolean, Int> {
        // First push any pending outbox packets queued for this peer while they were offline
        val pendingOutgoing = repository.getPendingPacketsForPeer(peer.peerId)
        for (pkt in pendingOutgoing) {
            if (pushPacketToPeer(peer, pkt)) {
                repository.markPacketsAcked(listOf(pkt.packetId))
            }
        }

        if (peer.lastHost.isBlank() || peer.lastPort <= 0) return false to 0
        val me = repository.getOrCreateIdentity()
        val knownPostIds = repository.getKnownPostIdsForAuthor(peer.peerId)

        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(peer.lastHost, peer.lastPort), SOCKET_TIMEOUT_MS)
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream()))
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))

                val req = JSONObject().apply {
                    put("type", "SYNC_REQUEST")
                    put("senderId", me.peerId)
                    put("senderName", me.displayName)
                    put("senderPubKey", me.publicKeyBase64)
                    put("senderPort", _status.value.listenPort)
                    if (me.nostrPublicKeyHex.isNotBlank()) {
                        put("senderNostrPubHex", me.nostrPublicKeyHex.lowercase())
                    }
                    if (me.handle.isNotBlank()) {
                        put("senderHandle", me.handle)
                    }
                    put("sinceFeedTimestamp", peer.lastFeedSyncAt)
                    put("knownPostIds", JSONArray(knownPostIds))
                }
                writer.write(req.toString())
                writer.newLine()
                writer.flush()

                val respLine = reader.readLine() ?: return@runCatching true to 0
                val resp = JSONObject(respLine)
                if (resp.optString("type") != "SYNC_RESPONSE") return@runCatching true to 0

                val packetsArr = resp.optJSONArray("packets") ?: JSONArray()
                val ackedIds = JSONArray()
                var receivedCount = 0
                for (i in 0 until packetsArr.length()) {
                    val pObj = packetsArr.optJSONObject(i) ?: continue
                    val packetId = pObj.optString("packetId")
                    val packetKind = pObj.optString("packetKind")
                    val ivBase64 = pObj.optString("ivBase64")
                    val cipherBase64 = pObj.optString("cipherBase64")
                    val ok = repository.receiveEncryptedPacket(
                        senderId = peer.peerId,
                        packetId = packetId,
                        packetKind = packetKind,
                        ivBase64 = ivBase64,
                        cipherBase64 = cipherBase64,
                        markUnread = true
                    )
                    if (ok) {
                        ackedIds.put(packetId)
                        receivedCount++
                    }
                }

                val ack = JSONObject().apply {
                    put("type", "ACK")
                    put("senderId", me.peerId)
                    put("packetIds", ackedIds)
                }
                writer.write(ack.toString())
                writer.newLine()
                writer.flush()

                repository.updatePeerEndpoint(peer.peerId, peer.lastHost, peer.lastPort, true)
                true to receivedCount
            }
        }.getOrElse {
            repository.updatePeerEndpoint(peer.peerId, peer.lastHost, peer.lastPort, false)
            false to 0
        }
    }

    private fun packetToJson(packet: OutboxPacketEntity): JSONObject {
        return JSONObject().apply {
            put("packetId", packet.packetId)
            put("packetKind", packet.packetKind)
            put("ivBase64", packet.ivBase64)
            put("cipherBase64", packet.cipherBase64)
        }
    }

    private fun registerNsdService(myPeerId: String, port: Int) {
        if (port <= 0) return
        val info = NsdServiceInfo().apply {
            serviceName = "$SERVICE_PREFIX$myPeerId"
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching {
            nsdManager?.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun startNsdDiscovery(myPeerId: String) {
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName ?: return
                if (!name.startsWith(SERVICE_PREFIX) || name == "$SERVICE_PREFIX$myPeerId") return
                resolveNsdService(serviceInfo, myPeerId)
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName ?: return
                if (!name.startsWith(SERVICE_PREFIX)) return
                val lostPeerId = name.removePrefix(SERVICE_PREFIX)
                scope.launch {
                    val peer = repository.getPeerById(lostPeerId) ?: return@launch
                    repository.updatePeerEndpoint(peer.peerId, peer.lastHost, peer.lastPort, false)
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        runCatching {
            nsdManager?.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun resolveNsdService(serviceInfo: NsdServiceInfo, myPeerId: String) {
        @Suppress("DEPRECATION")
        nsdManager?.resolveService(serviceInfo, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceResolved(resolved: NsdServiceInfo) {
                val foundPeerId = resolved.serviceName?.removePrefix(SERVICE_PREFIX) ?: return
                if (foundPeerId == myPeerId) return
                val host = resolved.host?.hostAddress ?: return
                val port = resolved.port
                scope.launch {
                    val peer = repository.getPeerById(foundPeerId) ?: return@launch
                    repository.updatePeerEndpoint(foundPeerId, host, port, true)
                    syncWithPeer(peer.copy(lastHost = host, lastPort = port, isOnline = true))
                }
            }
        })
    }

    private fun unregisterNsd() {
        registrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        registrationListener = null
    }

    private fun stopNsdDiscovery() {
        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("NexoNsdLock")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
        multicastLock = null
    }
}
