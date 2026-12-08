package fr.galaxie.quarrel.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import fr.galaxie.quarrel.camera.PhotoProcessor
import fr.galaxie.quarrel.crypto.CryptoManager
import fr.galaxie.quarrel.crypto.HandleCodec
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.data.identity.IdentityStore
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.identity.SavedAccountSummary
import fr.galaxie.quarrel.data.local.ChatMessageDao
import fr.galaxie.quarrel.data.local.ChatMessageEntity
import fr.galaxie.quarrel.data.local.DeliveryStatus
import fr.galaxie.quarrel.data.local.FeedPostDao
import fr.galaxie.quarrel.data.local.FeedPostEntity
import fr.galaxie.quarrel.data.local.GroupAutoAddPolicy
import fr.galaxie.quarrel.data.local.NexoDatabase
import fr.galaxie.quarrel.data.local.OutboxDao
import fr.galaxie.quarrel.data.local.OutboxPacketEntity
import fr.galaxie.quarrel.data.local.PacketKind
import fr.galaxie.quarrel.data.local.PeerDao
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.PeerProtocol
import fr.galaxie.quarrel.data.local.PostCommentDao
import fr.galaxie.quarrel.data.local.PostCommentEntity
import fr.galaxie.quarrel.data.local.PostSourceType
import fr.galaxie.quarrel.data.local.ServerDao
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.data.local.ServerStatus
import fr.galaxie.quarrel.data.local.ServerType
import fr.galaxie.quarrel.notifications.NexoNotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class NexoRepository(
    private val context: Context,
    private val initialDatabase: NexoDatabase,
    val identityStore: IdentityStore
) {
    private val isFixedInMemoryDb: Boolean =
        initialDatabase.openHelper.databaseName == null

    private fun currentDb(): NexoDatabase =
        if (isFixedInMemoryDb) initialDatabase
        else NexoDatabase.getInstance(context, identityStore.currentDbName)

    private val activeDbFlow: Flow<NexoDatabase> =
        if (isFixedInMemoryDb) {
            kotlinx.coroutines.flow.flowOf(initialDatabase)
        } else {
            identityStore.activeDbNameFlow
                .map { dbName -> NexoDatabase.getInstance(context, dbName) }
        }

    private val peerDao: PeerDao get() = currentDb().peerDao()
    private val chatDao: ChatMessageDao get() = currentDb().chatMessageDao()
    private val feedDao: FeedPostDao get() = currentDb().feedPostDao()
    private val outboxDao: OutboxDao get() = currentDb().outboxDao()
    private val serverDao: ServerDao get() = currentDb().serverDao()
    private val postCommentDao: PostCommentDao get() = currentDb().postCommentDao()

    private val pendingPostEditsPrefs by lazy {
        context.getSharedPreferences("quarrel_pending_post_edits", Context.MODE_PRIVATE)
    }
    private val pendingPostEditsLock = Any()
    private val serverSeedMutex = Mutex()

    private val mediaDir: File by lazy {
        File(context.filesDir, "media").apply { mkdirs() }
    }

    @Volatile
    var activeChatPeerId: String? = null

    val identityFlow: Flow<LocalIdentity?> = identityStore.identityFlow
    val savedAccountsFlow: Flow<List<SavedAccountSummary>> = identityStore.savedAccountsFlow
    val canCancelAddAccountFlow: Flow<Boolean> = identityStore.canCancelAddAccountFlow

    val approvedPeersFlow: Flow<List<PeerEntity>> = activeDbFlow.flatMapLatest { it.peerDao().observeApprovedPeers() }
    val pendingPeersFlow: Flow<List<PeerEntity>> = activeDbFlow.flatMapLatest { it.peerDao().observePendingPeers() }
    val blockedPeersFlow: Flow<List<PeerEntity>> = activeDbFlow.flatMapLatest { it.peerDao().observeBlockedPeers() }
    val peersFlow: Flow<List<PeerEntity>> = activeDbFlow.flatMapLatest { it.peerDao().observeApprovedPeers() }
    val latestMessagesFlow: Flow<List<ChatMessageEntity>> = activeDbFlow
        .flatMapLatest { it.chatMessageDao().observeLatestMessagesPerPeer() }
        .map { list -> list.distinctBy { it.peerId } }
    val pendingOutboxCountFlow: Flow<Int> = activeDbFlow.flatMapLatest { it.outboxDao().observeTotalPendingCount() }
    val serversFlow: Flow<List<ServerEntity>> = activeDbFlow.flatMapLatest { it.serverDao().observeAllServers() }
    val allFeedCommentsFlow: Flow<List<PostCommentEntity>> = activeDbFlow.flatMapLatest { it.postCommentDao().observeAllComments() }

    private val _authorCommentCountEvents = MutableSharedFlow<Pair<String, Int>>(extraBufferCapacity = 32)
    val authorCommentCountEvents: SharedFlow<Pair<String, Int>> = _authorCommentCountEvents.asSharedFlow()

    private val _autoReadReceiptEvents = MutableSharedFlow<Pair<PeerEntity, Long>>(extraBufferCapacity = 32)
    val autoReadReceiptEvents: SharedFlow<Pair<PeerEntity, Long>> = _autoReadReceiptEvents.asSharedFlow()

    fun observeApprovedFriendsFeed(myPeerId: String, myNostrPubHex: String): Flow<List<FeedPostEntity>> =
        activeDbFlow.flatMapLatest { it.feedPostDao().observeApprovedFriendsFeed(myPeerId, myNostrPubHex) }

    fun observePeer(peerId: String): Flow<PeerEntity?> =
        activeDbFlow.flatMapLatest { it.peerDao().observePeerById(peerId) }

    fun observeMessagesForPeer(peerId: String): Flow<List<ChatMessageEntity>> =
        activeDbFlow.flatMapLatest { it.chatMessageDao().observeMessagesForPeer(peerId) }

    suspend fun getOrCreateIdentity(): LocalIdentity = identityStore.getOrCreateIdentity()

    suspend fun updateDisplayName(name: String) {
        val cleaned = name.trim().take(28)
        if (cleaned.isEmpty()) return
        identityStore.updateDisplayName(cleaned)
        val me = identityStore.getOrCreateIdentity()
        feedDao.updateMyPostsAuthorName(me.peerId, me.nostrPublicKeyHex, cleaned)
        postCommentDao.updateMyCommentsAuthorName(me.peerId, me.nostrPublicKeyHex, cleaned)
    }

    suspend fun updateHandle(rawHandle: String): String = identityStore.updateHandle(rawHandle)

    suspend fun setUseHandle(enabled: Boolean) = identityStore.setUseHandle(enabled)

    suspend fun setOnboarded(onboarded: Boolean) = identityStore.setOnboarded(onboarded)

    suspend fun setNotificationsEnabled(enabled: Boolean) = identityStore.setNotificationsEnabled(enabled)

    suspend fun setGroupAutoAddPolicy(policy: String) = identityStore.setGroupAutoAddPolicy(policy)

    suspend fun setNotifyDirectChats(enabled: Boolean) = identityStore.setNotifyDirectChats(enabled)

    suspend fun setNotifyGroupChats(enabled: Boolean) = identityStore.setNotifyGroupChats(enabled)

    suspend fun setNotifyFriendPhotos(enabled: Boolean) = identityStore.setNotifyFriendPhotos(enabled)

    suspend fun setNotifyFriendRequests(enabled: Boolean) = identityStore.setNotifyFriendRequests(enabled)

    suspend fun setLastVaultSyncAt(tsSeconds: Long) = identityStore.setLastVaultSyncAt(tsSeconds)

    suspend fun setAutoDeleteHours(hours: Int) = identityStore.setAutoDeleteHours(hours)

    suspend fun setActivityStatus(type: String, detail: String, source: String = "") =
        identityStore.setActivityStatus(type, detail, source)

    suspend fun setLastSeenFeedTimestamp(timestampMillis: Long) =
        identityStore.setLastSeenFeedTimestamp(timestampMillis)

    suspend fun setShareActivityStatus(enabled: Boolean) =
        identityStore.setShareActivityStatus(enabled)

    suspend fun ensureShareActivityDefaultMigrated() =
        identityStore.ensureShareActivityDefaultMigrated()

    suspend fun setShowStreaksAndScore(enabled: Boolean) =
        identityStore.setShowStreaksAndScore(enabled)

    suspend fun setShareLocation(enabled: Boolean) =
        identityStore.setShareLocation(enabled)

    suspend fun setSharePreciseLocation(enabled: Boolean) =
        identityStore.setSharePreciseLocation(enabled)

    suspend fun setShowMapFeature(enabled: Boolean) =
        identityStore.setShowMapFeature(enabled)

    suspend fun setEnableExternalFilters(enabled: Boolean) =
        identityStore.setEnableExternalFilters(enabled)

    suspend fun setPublicDirectoryEnabled(enabled: Boolean) =
        identityStore.setPublicDirectoryEnabled(enabled)

    suspend fun updateMyLocation(lat: Double?, lon: Double?, label: String) =
        identityStore.updateMyLocation(lat, lon, label)

    suspend fun setAppLockPin(pin: String) = identityStore.setAppLockPin(pin)

    suspend fun setAppLockBiometricEnabled(enabled: Boolean) =
        identityStore.setAppLockBiometricEnabled(enabled)

    suspend fun disableAppLock() = identityStore.disableAppLock()

    suspend fun setAutoDetectAudioActivity(enabled: Boolean) =
        identityStore.setAutoDetectAudioActivity(enabled)

    suspend fun setDiscordAccount(
        userId: String,
        username: String,
        accessToken: String,
        status: String = "online"
    ) = identityStore.setDiscordAccount(userId, username, accessToken, status)

    suspend fun updateDiscordStatus(status: String) = identityStore.updateDiscordStatus(status)

    suspend fun clearDiscordAccount() = identityStore.clearDiscordAccount()

    suspend fun isHandleTakenLocally(normHandle: String, myNostrPubHex: String): Boolean {
        val cleaned = HandleCodec.normalizeHandle(normHandle)
        if (cleaned.isBlank()) return false
        val peer = peerDao.getPeerByHandle(cleaned) ?: return false
        return !peer.nostrPubHex.equals(myNostrPubHex, ignoreCase = true)
    }

    suspend fun saveMyProfilePhoto(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val file = File(mediaDir, "avatar_me_${System.currentTimeMillis()}.jpg")
        val scaled = scaleSquareAvatar(bitmap, 320)
        file.outputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 86, out)
        }
        if (scaled != bitmap) scaled.recycle()
        identityStore.setAvatarPath(file.absolutePath)
        file.absolutePath
    }

    suspend fun getMyCompactAvatarBytes(): ByteArray? = withContext(Dispatchers.IO) {
        val me = getOrCreateIdentity()
        val path = me.avatarPath ?: return@withContext null
        val file = File(path)
        if (!file.exists()) return@withContext null
        runCatching {
            val bmp = PhotoProcessor.decodeSampledBitmapFromFile(path, maxDimension = 320, preferRgb565 = true)
                ?: return@runCatching null
            val small = scaleSquareAvatar(bmp, 128)
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 60, out)
            if (small != bmp) small.recycle()
            bmp.recycle()
            out.toByteArray()
        }.getOrNull()
    }

    suspend fun updatePeerAvatarFromBytes(peerId: String, bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) return
        val path = saveMediaBytes(bytes, "avatar_${peerId.take(8)}")
        peerDao.updatePeerAvatar(peerId, path)
        val peer = peerDao.getPeerById(peerId)
        val pubHex = peer?.nostrPubHex
        if (peer != null && !pubHex.isNullOrBlank()) {
            feedDao.updateNostrAuthorProfile(pubHex, peer.displayName, path)
        }
    }

    suspend fun importNostrPrivateKey(
        raw: String,
        newDisplayName: String? = null,
        newHandle: String? = null
    ): Result<LocalIdentity> =
        identityStore.importNostrPrivateKey(raw, newDisplayName, newHandle)

    suspend fun switchToAccount(accountId: String): Boolean = identityStore.switchToAccount(accountId)

    suspend fun startAddNewAccountFlow(): LocalIdentity = identityStore.startAddNewAccountFlow()

    suspend fun cancelAddNewAccountFlow(): Boolean = identityStore.cancelAddNewAccountFlow()

    suspend fun removeSavedAccount(accountId: String) = withContext(Dispatchers.IO) {
        val dbName = identityStore.removeSavedAccount(accountId)
        if (!dbName.isNullOrBlank()) {
            NexoDatabase.closeAndRemove(dbName)
            context.deleteDatabase(dbName)
        }
    }

    suspend fun logoutToWelcome() = withContext(Dispatchers.IO) {
        val currentPeers = peerDao.getAllPeersOnce()
        for (p in currentPeers) {
            outboxDao.deletePacketsForPeer(p.peerId)
            chatDao.deleteConversation(p.peerId)
            feedDao.deletePostsByAuthor(p.peerId)
            peerDao.deletePeer(p.peerId)
        }
        val me = getOrCreateIdentity()
        feedDao.deletePostsByAuthor(me.peerId)
        identityStore.regenerateFreshDraftAccount()
    }

    suspend fun getAllPeersOnce(): List<PeerEntity> = peerDao.getAllP2pPeersOnce()

    suspend fun getAllP2pPeersForPhotosOnce(): List<PeerEntity> = peerDao.getAllP2pPeersForPhotosOnce()

    suspend fun getApprovedServerPeersOnce(): List<PeerEntity> = peerDao.getApprovedServerPeersOnce()

    suspend fun getApprovedServerPeersForPhotosOnce(): List<PeerEntity> =
        peerDao.getApprovedServerPeersForPhotosOnce()

    suspend fun getAllPeersIncludingGroupsOnce(): List<PeerEntity> = peerDao.getAllPeersOnce()

    suspend fun getBlockedPeersOnce(): List<PeerEntity> = peerDao.getBlockedPeersOnce()

    suspend fun getPeerById(peerId: String): PeerEntity? = peerDao.getPeerById(peerId)

    suspend fun getPeerByNostrPubHex(pubHex: String): PeerEntity? = peerDao.getPeerByNostrPubHex(pubHex)

    suspend fun addOrUpdatePeer(
        peerId: String,
        displayName: String,
        publicKeyBase64: String,
        host: String,
        port: Int,
        nostrPubHex: String = "",
        handle: String = "",
        isApproved: Boolean = true
    ): PeerEntity {
        val existing = peerDao.getPeerById(peerId)
        val normHandle = HandleCodec.normalizeHandle(handle)
        val updated = if (existing != null) {
            existing.copy(
                displayName = if (existing.hasCustomNickname) existing.displayName else displayName.ifBlank { existing.displayName },
                publicKeyBase64 = publicKeyBase64.ifBlank { existing.publicKeyBase64 },
                lastHost = host.ifBlank { existing.lastHost },
                lastPort = if (port > 0) port else existing.lastPort,
                nostrPubHex = nostrPubHex.ifBlank { existing.nostrPubHex ?: "" }.ifBlank { null },
                handle = normHandle.ifBlank { existing.handle },
                isApproved = existing.isApproved || isApproved,
                protocol = PeerProtocol.P2P
            )
        } else {
            PeerEntity(
                peerId = peerId,
                displayName = displayName,
                publicKeyBase64 = publicKeyBase64,
                lastHost = host,
                lastPort = port,
                isOnline = false,
                lastSeenAt = 0L,
                protocol = PeerProtocol.P2P,
                nostrPubHex = nostrPubHex.ifBlank { null },
                handle = normHandle,
                isApproved = isApproved
            )
        }
        peerDao.upsertPeer(updated)
        return updated
    }

    suspend fun linkPeerNostrIdentity(
        peerId: String,
        nostrPubHex: String,
        handle: String = ""
    ) {
        val normHex = nostrPubHex.trim().lowercase().takeIf { hex ->
            hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }
        } ?: ""
        val normHandle = HandleCodec.normalizeHandle(handle)
        if (normHex.isBlank() && normHandle.isBlank()) return
        peerDao.linkPeerNostrIdentity(peerId, normHex, normHandle)
        if (normHex.isNotBlank()) {
            val dupId = "nostr_${normHex.take(16)}"
            if (dupId != peerId) {
                val dup = peerDao.getPeerById(dupId)
                if (dup != null && !dup.isApproved && !dup.isBlocked) {
                    peerDao.deletePeer(dupId)
                }
            }
        }
    }

    suspend fun addOrUpdateNostrContact(
        pubHex: String,
        displayName: String? = null,
        handle: String? = null,
        avatarBytes: ByteArray? = null,
        isApproved: Boolean = true,
        isCustomNickname: Boolean = false,
        allowClearHandle: Boolean = false
    ): PeerEntity {
        val normalizedHex = pubHex.lowercase()
        val normHandle = handle?.let { HandleCodec.normalizeHandle(it) } ?: ""
        val existingByHex = peerDao.getPeerByNostrPubHex(normalizedHex)
        val savedAvatarPath = avatarBytes?.let { saveMediaBytes(it, "avatar_${normalizedHex.take(8)}") }

        if (existingByHex != null) {
            if (existingByHex.isBlocked && !isApproved) {
                return existingByHex
            }
            val cleanIncoming = displayName?.trim()?.take(28)?.takeIf {
                it.isNotBlank() && !it.startsWith("npub1", ignoreCase = true)
            }
            val nextHandle = when {
                normHandle.isNotBlank() -> normHandle
                allowClearHandle && handle != null -> ""
                else -> existingByHex.handle
            }
            val nextDisplayName = when {
                isCustomNickname && cleanIncoming != null -> cleanIncoming
                existingByHex.hasCustomNickname -> existingByHex.displayName
                cleanIncoming != null -> cleanIncoming
                existingByHex.displayName.startsWith("npub1", ignoreCase = true) && nextHandle.isNotBlank() -> "@$nextHandle"
                else -> existingByHex.displayName
            }
            val nextAvatar = savedAvatarPath ?: existingByHex.avatarPath
            val updated = existingByHex.copy(
                displayName = nextDisplayName,
                handle = nextHandle,
                avatarPath = nextAvatar,
                nostrPubHex = normalizedHex,
                isApproved = existingByHex.isApproved || isApproved,
                hasCustomNickname = existingByHex.hasCustomNickname || (isCustomNickname && cleanIncoming != null)
            )
            peerDao.upsertPeer(updated)
            feedDao.updateNostrAuthorProfile(normalizedHex, nextDisplayName, nextAvatar)
            postCommentDao.updateNostrAuthorName(normalizedHex, nextDisplayName)
            return updated
        }

        val peerId = "nostr_${normalizedHex.take(16)}"
        val npubShort = NostrCrypto.hexToNpub(normalizedHex).take(14) + "…"
        val cleanIncoming = displayName?.trim()?.take(28)?.takeIf {
            it.isNotBlank() && !it.startsWith("npub1", ignoreCase = true)
        }
        val finalName = cleanIncoming
            ?: normHandle.takeIf { it.isNotBlank() }?.let { "@$it" }
            ?: npubShort
        val created = PeerEntity(
            peerId = peerId,
            displayName = finalName,
            publicKeyBase64 = "",
            lastHost = "Serveur privé",
            lastPort = 443,
            isOnline = false,
            lastSeenAt = 0L,
            protocol = PeerProtocol.NOSTR,
            nostrPubHex = normalizedHex,
            handle = normHandle,
            avatarPath = savedAvatarPath,
            isApproved = isApproved,
            hasCustomNickname = isCustomNickname && cleanIncoming != null
        )
        peerDao.upsertPeer(created)
        val me = getOrCreateIdentity()
        if (!isApproved && me.notificationsEnabled && me.notifyFriendRequests) {
            val notifName = finalName.takeIf { !it.startsWith("npub1", ignoreCase = true) } ?: "Nouvel ami"
            NexoNotificationHelper.notifyFriendAccessRequest(context, peerId, notifName)
        }
        return created
    }

    suspend fun createGroup(
        groupName: String,
        memberPeers: List<PeerEntity>,
        avatarBitmap: Bitmap? = null
    ): PeerEntity {
        val me = getOrCreateIdentity()
        val groupId = "group_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val memberHexes = memberPeers.mapNotNull { it.nostrPubHex?.lowercase() }
            .plus(me.nostrPublicKeyHex.lowercase())
            .filter { it.isNotBlank() }
            .distinct()
        val memberPeerIds = memberPeers.map { it.peerId }.plus(me.peerId).distinct()
        val membersJson = JSONObject().apply {
            put("hexes", JSONArray(memberHexes))
            put("peerIds", JSONArray(memberPeerIds))
        }.toString()

        val avatarPath = avatarBitmap?.let { bmp ->
            val f = File(mediaDir, "avatar_${groupId}.jpg")
            val scaled = scaleSquareAvatar(bmp, 320)
            f.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            if (scaled != bmp) scaled.recycle()
            f.absolutePath
        }

        val entity = PeerEntity(
            peerId = groupId,
            displayName = groupName.trim().ifBlank { "Nouveau groupe" },
            publicKeyBase64 = "",
            lastHost = "Groupe chiffré",
            lastPort = 0,
            isOnline = true,
            lastSeenAt = System.currentTimeMillis(),
            protocol = PeerProtocol.NOSTR,
            nostrPubHex = null,
            isApproved = true,
            allowPhotos = true,
            avatarPath = avatarPath,
            isGroup = true,
            groupMembersJson = membersJson
        )
        peerDao.upsertPeer(entity)
        return entity
    }

    suspend fun updateGroup(
        groupId: String,
        newName: String,
        memberPeers: List<PeerEntity>,
        newAvatarBitmap: Bitmap? = null
    ): PeerEntity? = withContext(Dispatchers.IO) {
        val existing = peerDao.getPeerById(groupId) ?: return@withContext null
        val me = getOrCreateIdentity()
        val memberHexes = memberPeers.mapNotNull { it.nostrPubHex?.lowercase() }
            .plus(me.nostrPublicKeyHex.lowercase())
            .filter { it.isNotBlank() }
            .distinct()
        val memberPeerIds = memberPeers.map { it.peerId }.plus(me.peerId).distinct()
        val membersJson = JSONObject().apply {
            put("hexes", JSONArray(memberHexes))
            put("peerIds", JSONArray(memberPeerIds))
        }.toString()

        val avatarPath = newAvatarBitmap?.let { bmp ->
            val f = File(mediaDir, "avatar_${groupId}_${System.currentTimeMillis()}.jpg")
            val scaled = scaleSquareAvatar(bmp, 320)
            f.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            if (scaled != bmp) scaled.recycle()
            f.absolutePath
        } ?: existing.avatarPath

        val updated = existing.copy(
            displayName = newName.trim().ifBlank { existing.displayName },
            avatarPath = avatarPath,
            groupMembersJson = membersJson,
            lastSeenAt = System.currentTimeMillis()
        )
        peerDao.upsertPeer(updated)
        updated
    }

    suspend fun getCompactAvatarBytesForPath(path: String?): ByteArray? = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext null
        val file = File(path)
        if (!file.exists()) return@withContext null
        runCatching {
            val bmp = PhotoProcessor.decodeSampledBitmapFromFile(path, maxDimension = 320, preferRgb565 = true)
                ?: return@runCatching null
            val small = scaleSquareAvatar(bmp, 128)
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 60, out)
            if (small != bmp) small.recycle()
            bmp.recycle()
            out.toByteArray()
        }.getOrNull()
    }

    suspend fun ensureIncomingGroupExists(
        groupId: String,
        groupName: String,
        memberHexes: List<String>,
        avatarBytes: ByteArray? = null
    ): PeerEntity {
        val normalizedId = if (groupId.startsWith("group_")) groupId else "group_$groupId"
        val existing = peerDao.getPeerById(normalizedId)
        val me = getOrCreateIdentity()
        val allHexes = (memberHexes.map { it.lowercase() } + me.nostrPublicKeyHex.lowercase())
            .filter { it.isNotBlank() }
            .distinct()
        val membersJson = JSONObject().apply {
            put("hexes", JSONArray(allHexes))
            put("peerIds", JSONArray(emptyList<String>()))
        }.toString()
        val savedAvatar = avatarBytes?.let { saveMediaBytes(it, "avatar_${normalizedId.take(10)}") }

        if (existing != null) {
            val updated = existing.copy(
                displayName = groupName.ifBlank { existing.displayName },
                groupMembersJson = membersJson,
                avatarPath = savedAvatar ?: existing.avatarPath,
                lastSeenAt = System.currentTimeMillis()
            )
            peerDao.upsertPeer(updated)
            return updated
        }

        val created = PeerEntity(
            peerId = normalizedId,
            displayName = groupName.ifBlank { "Groupe" },
            publicKeyBase64 = "",
            lastHost = "Groupe chiffré",
            lastPort = 0,
            isOnline = true,
            lastSeenAt = System.currentTimeMillis(),
            protocol = PeerProtocol.NOSTR,
            avatarPath = savedAvatar,
            isApproved = true,
            isGroup = true,
            groupMembersJson = membersJson
        )
        peerDao.upsertPeer(created)
        return created
    }

    fun extractGroupMemberHexes(group: PeerEntity): List<String> {
        if (!group.isGroup || group.groupMembersJson.isBlank()) return emptyList()
        return runCatching {
            val obj = JSONObject(group.groupMembersJson)
            val arr = obj.optJSONArray("hexes") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim().lowercase()
                    if (v.isNotBlank()) add(v)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun extractGroupMemberPeerIds(group: PeerEntity): List<String> =
        extractGroupMemberPeerIdsStatic(group)

    suspend fun resolveGroupMemberPeers(group: PeerEntity): List<PeerEntity> {
        if (!group.isGroup) return emptyList()
        val byId = extractGroupMemberPeerIds(group).mapNotNull { peerDao.getPeerById(it) }
        val byHex = extractGroupMemberHexes(group).mapNotNull { peerDao.getPeerByNostrPubHex(it) }
        return (byId + byHex).distinctBy { it.peerId }
    }

    suspend fun resolveGroupMemberHexes(group: PeerEntity): List<String> {
        if (!group.isGroup) return emptyList()
        val directHexes = extractGroupMemberHexes(group)
        val fromPeerIds = extractGroupMemberPeerIds(group)
            .mapNotNull { peerDao.getPeerById(it)?.nostrPubHex?.trim()?.lowercase() }
        return (directHexes + fromPeerIds)
            .map { it.trim().lowercase() }
            .filter { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
            .distinct()
    }

    suspend fun approvePeer(peerId: String) {
        peerDao.setPeerApproved(peerId, true)
    }

    suspend fun setPeerAllowPhotos(peerId: String, allowPhotos: Boolean) {
        peerDao.setPeerAllowPhotos(peerId, allowPhotos)
    }

    suspend fun blockPeer(peerId: String) {
        peerDao.setPeerBlocked(peerId, true)
        peerDao.setPeerAllowPhotos(peerId, false)
    }

    suspend fun unblockPeer(peerId: String) {
        peerDao.setPeerBlocked(peerId, false)
        peerDao.setPeerApproved(peerId, true)
    }

    suspend fun setPeerAllowGroupAutoAdd(peerId: String, allow: Boolean) {
        peerDao.setPeerAllowGroupAutoAdd(peerId, allow)
    }

    suspend fun updatePeerNickname(peerId: String, rawNickname: String): PeerEntity? {
        val existing = peerDao.getPeerById(peerId) ?: return null
        val cleaned = rawNickname.trim().take(28)
        val finalName = if (cleaned.isNotBlank()) {
            cleaned
        } else {
            existing.handle.takeIf { it.isNotBlank() }?.let { "@$it" }
                ?: existing.nostrPubHex?.let { NostrCrypto.hexToNpub(it).take(14) + "…" }
                ?: "Ami"
        }
        val isCustom = cleaned.isNotBlank()
        peerDao.updatePeerDisplayName(peerId, finalName, isCustom)
        return existing.copy(displayName = finalName, hasCustomNickname = isCustom)
    }

    suspend fun updatePeerActivity(peerId: String, type: String, detail: String, updatedAt: Long) {
        peerDao.updatePeerActivity(peerId, type, detail, updatedAt)
    }

    suspend fun updatePeerPresence(
        peerId: String,
        isOnline: Boolean,
        type: String,
        detail: String,
        updatedAt: Long,
        seenAt: Long,
        presenceStatus: String = ""
    ) {
        peerDao.updatePeerActivity(peerId, type, detail, updatedAt)
        peerDao.updatePeerOnlineStatus(peerId, isOnline, seenAt, presenceStatus)
    }

    suspend fun markStalePeersOffline(staleBeforeMillis: Long) {
        peerDao.markStalePeersOffline(staleBeforeMillis)
        peerDao.clearStalePeerActivities(staleBeforeMillis - 120_000L)
    }

    suspend fun updatePeerLocation(
        peerId: String,
        lat: Double?,
        lon: Double?,
        label: String,
        updatedAt: Long
    ) {
        peerDao.updatePeerLocation(peerId, lat, lon, label, updatedAt)
    }

    suspend fun pruneExpiredLocations(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val cutoffMillis = nowMillis - LOCATION_TTL_MS
        peerDao.clearExpiredPeerLocations(cutoffMillis)
        val me = getOrCreateIdentity()
        val hasMyCoords = me.myLatitude != null && me.myLongitude != null
        val isMyLocationExpired = hasMyCoords &&
            me.myLocationUpdatedAt > 0L &&
            (nowMillis - me.myLocationUpdatedAt) >= LOCATION_TTL_MS
        if (isMyLocationExpired) {
            identityStore.updateMyLocation(null, null, "")
            return true
        }
        return false
    }

    suspend fun updatePeerEndpoint(
        peerId: String,
        host: String,
        port: Int,
        isOnline: Boolean
    ) {
        peerDao.updateEndpoint(
            peerId = peerId,
            host = host,
            port = port,
            isOnline = isOnline,
            seenAt = System.currentTimeMillis()
        )
    }

    suspend fun markAllPeersOffline() {
        peerDao.markAllOffline()
    }

    suspend fun clearUnread(peerId: String): Long? {
        peerDao.clearUnread(peerId)
        NexoNotificationHelper.cancelMessageNotification(context, peerId)
        val updatedCount = chatDao.markIncomingMessagesRead(peerId)
        return if (updatedCount > 0) chatDao.getLatestIncomingTimestamp(peerId) else null
    }

    suspend fun markOutgoingMessagesRead(peerId: String, upToTs: Long) {
        if (upToTs > 0L) {
            chatDao.markOutgoingMessagesReadUpTo(peerId, upToTs)
        }
    }

    suspend fun removePeer(peerId: String) {
        outboxDao.deletePacketsForPeer(peerId)
        chatDao.deleteConversation(peerId)
        feedDao.deletePostsByAuthor(peerId)
        peerDao.deletePeer(peerId)
    }

    suspend fun saveMediaBytes(bytes: ByteArray, prefix: String = "img"): String =
        withContext(Dispatchers.IO) {
            val file = File(mediaDir, "${prefix}_${UUID.randomUUID()}.jpg")
            file.writeBytes(bytes)
            file.absolutePath
        }

    suspend fun prepareCompactReplyThumbnail(imagePath: String?): ByteArray? =
        withContext(Dispatchers.IO) {
            val path = imagePath?.takeIf { it.isNotBlank() } ?: return@withContext null
            val file = File(path)
            if (!file.exists()) return@withContext null
            runCatching {
                val raw = PhotoProcessor.decodeSampledBitmapFromFile(path, maxDimension = 240, preferRgb565 = true)
                    ?: return@runCatching null
                val maxDim = 160
                val scale = maxDim.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1).toFloat()
                val scaled = if (scale < 1f) {
                    Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * scale).toInt().coerceAtLeast(1),
                        (raw.height * scale).toInt().coerceAtLeast(1),
                        true
                    )
                } else raw
                var quality = 68
                var outBytes: ByteArray
                do {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    outBytes = out.toByteArray()
                    quality -= 14
                } while (outBytes.size > 12_000 && quality >= 24)
                if (scaled != raw) scaled.recycle()
                raw.recycle()
                outBytes
            }.getOrNull()
        }

    suspend fun downloadUrlToMediaFile(url: String?): String? =
        withContext(Dispatchers.IO) {
            val cleanUrl = url?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                ?: return@withContext null
            runCatching {
                val conn = (java.net.URL(cleanUrl).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 7000
                    setRequestProperty("User-Agent", "NexoApp/1.0")
                }
                val bytes = conn.inputStream.use { it.readBytes() }
                conn.disconnect()
                if (bytes.isNotEmpty()) {
                    val sanitized = stripImageMetadata(bytes)
                    saveMediaBytes(sanitized, "reply")
                } else null
            }.getOrNull()
        }

    fun stripImageMetadata(jpegBytes: ByteArray): ByteArray {
        return runCatching {
            val bmp = PhotoProcessor.decodeSampledBitmapFromBytes(jpegBytes, maxDimension = 1440, preferRgb565 = true)
                ?: return jpegBytes
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
            bmp.recycle()
            out.toByteArray()
        }.getOrDefault(jpegBytes)
    }

    suspend fun getMessageById(messageId: String): ChatMessageEntity? =
        chatDao.getMessageById(messageId)

    suspend fun editChatMessage(messageId: String, newText: String) {
        val cleaned = newText.trim()
        if (cleaned.isEmpty()) return
        chatDao.editMessage(messageId, cleaned)
    }

    suspend fun softDeleteChatMessage(messageId: String) {
        chatDao.softDeleteMessage(messageId)
    }

    suspend fun setMessageContentHidden(messageId: String, hidden: Boolean) {
        chatDao.setMessageHidden(messageId, hidden)
    }

    suspend fun setAllMessagesHiddenForPeer(peerId: String, hidden: Boolean) {
        chatDao.setAllMessagesHiddenForPeer(peerId, hidden)
    }

    suspend fun pruneExpiredMessages(): Int = withContext(Dispatchers.IO) {
        val me = getOrCreateIdentity()
        val hours = me.autoDeleteHours
        if (hours <= 0) return@withContext 0
        val cutoffMillis = System.currentTimeMillis() - (hours.toLong() * 3_600_000L)
        val expired = chatDao.getMessagesOlderThan(cutoffMillis)
        if (expired.isEmpty()) return@withContext 0
        for (msg in expired) {
            msg.imagePath?.let { path ->
                runCatching { File(path).takeIf { it.exists() }?.delete() }
            }
        }
        chatDao.deleteMessagesOlderThan(cutoffMillis)
    }

    suspend fun toggleReaction(messageId: String, emoji: String, actorId: String): String? {
        val msg = chatDao.getMessageById(messageId) ?: return null
        val obj = runCatching { JSONObject(msg.reactionsJson) }.getOrElse { JSONObject() }
        val arr = obj.optJSONArray(emoji) ?: JSONArray()
        val list = mutableListOf<String>()
        var found = false
        for (i in 0 until arr.length()) {
            val v = arr.optString(i)
            if (v == actorId) found = true else if (v.isNotBlank()) list.add(v)
        }
        if (!found) list.add(actorId)
        if (list.isEmpty()) {
            obj.remove(emoji)
        } else {
            obj.put(emoji, JSONArray(list))
        }
        val updatedJson = obj.toString()
        chatDao.updateReactions(messageId, updatedJson)
        return updatedJson
    }

    suspend fun applyRemoteReaction(messageId: String, emoji: String, actorId: String, add: Boolean? = null) {
        val msg = chatDao.getMessageById(messageId) ?: return
        val obj = runCatching { JSONObject(msg.reactionsJson) }.getOrElse { JSONObject() }
        val arr = obj.optJSONArray(emoji) ?: JSONArray()
        val list = mutableListOf<String>()
        var found = false
        for (i in 0 until arr.length()) {
            val v = arr.optString(i)
            if (v == actorId) found = true else if (v.isNotBlank()) list.add(v)
        }
        val shouldHave = add ?: !found
        if (shouldHave) list.add(actorId)
        if (list.isEmpty()) obj.remove(emoji) else obj.put(emoji, JSONArray(list))
        chatDao.updateReactions(messageId, obj.toString())
    }

    /**
     * Updates daily flame streak for [peerId] upon photo activity.
     */
    suspend fun updateStreakForActivity(
        peerId: String,
        isFromMe: Boolean,
        timestampMillis: Long,
        isPhoto: Boolean = true
    ) {
        val peer = peerDao.getPeerById(peerId) ?: return
        val day = epochDayLocal(timestampMillis)
        var myDay = peer.lastMySnapDay
        var theirDay = peer.lastPeerSnapDay
        var streak = peer.streakCount
        var updatedDay = peer.streakUpdatedDay

        if (peer.streakUpdatedDay > 0L && day - peer.streakUpdatedDay > 1L) {
            // Streak expired because a full calendar day passed without mutual photo exchange
            streak = 0
        }

        if (isPhoto) {
            if (isFromMe) {
                myDay = maxOf(peer.lastMySnapDay, day)
            } else {
                theirDay = maxOf(peer.lastPeerSnapDay, day)
            }

            if (myDay == day && theirDay == day && updatedDay < day) {
                streak = if (updatedDay == day - 1L && streak > 0) streak + 1 else maxOf(1, streak)
                updatedDay = day
            }
        }

        if (streak != peer.streakCount ||
            myDay != peer.lastMySnapDay ||
            theirDay != peer.lastPeerSnapDay ||
            updatedDay != peer.streakUpdatedDay
        ) {
            peerDao.updatePeerStreak(peerId, streak, myDay, theirDay, updatedDay)
        }
    }

    suspend fun createOutgoingChatMessage(
        peer: PeerEntity,
        text: String,
        imageBytes: ByteArray? = null,
        replyToId: String? = null,
        replyPreview: String? = null,
        replyImagePath: String? = null
    ): Pair<ChatMessageEntity, OutboxPacketEntity> {
        val me = getOrCreateIdentity()
        val messageId = UUID.randomUUID().toString()
        val timestamp = System.currentTimeMillis()
        val sanitizedBytes = imageBytes?.let { stripImageMetadata(it) }
        val savedPath = sanitizedBytes?.let { saveMediaBytes(it, "chat") }
        val replyThumbBytes = prepareCompactReplyThumbnail(replyImagePath)

        val message = ChatMessageEntity(
            id = messageId,
            peerId = peer.peerId,
            senderId = me.peerId,
            senderName = me.displayName,
            text = text,
            imagePath = savedPath,
            timestamp = timestamp,
            isFromMe = true,
            deliveryStatus = DeliveryStatus.QUEUED,
            isEncrypted = true,
            replyToId = replyToId,
            replyPreview = replyPreview,
            replyImagePath = replyImagePath
        )
        val rowId = chatDao.insertMessage(message)
        if (rowId != -1L) {
            updateStreakForActivity(
                peerId = peer.peerId,
                isFromMe = true,
                timestampMillis = timestamp,
                isPhoto = imageBytes != null
            )
            if (imageBytes != null) {
                identityStore.recordScoreEvent(photosSentDelta = 1)
            } else {
                identityStore.recordScoreEvent(messagesSentDelta = 1)
            }
        }

        val innerJson = JSONObject().apply {
            put("id", messageId)
            put("text", text)
            put("timestamp", timestamp)
            put("senderName", me.displayName)
            if (replyToId != null) put("replyToId", replyToId)
            if (replyPreview != null) put("replyPreview", replyPreview)
            if (replyThumbBytes != null) {
                put("replyImg", Base64.encodeToString(replyThumbBytes, Base64.NO_WRAP))
            }
            if (sanitizedBytes != null) {
                put("imageBase64", Base64.encodeToString(sanitizedBytes, Base64.NO_WRAP))
            }
        }.toString()

        val sharedKey = CryptoManager.deriveSharedKey(me.privateKeyBase64, peer.publicKeyBase64)
        val encrypted = CryptoManager.encrypt(
            sharedKey = sharedKey,
            plaintext = innerJson.toByteArray(StandardCharsets.UTF_8),
            aad = "${me.peerId}->${peer.peerId}:$messageId"
        )

        val packet = OutboxPacketEntity(
            packetId = messageId,
            targetPeerId = peer.peerId,
            packetKind = PacketKind.CHAT,
            relatedEntityId = messageId,
            ivBase64 = encrypted.ivBase64,
            cipherBase64 = encrypted.cipherBase64,
            createdAt = timestamp,
            delivered = false
        )
        outboxDao.insertPacket(packet)
        return message to packet
    }

    suspend fun saveOutgoingServerChat(
        peer: PeerEntity,
        messageId: String,
        text: String,
        imageBytes: ByteArray?,
        timestampMillis: Long,
        delivered: Boolean,
        replyToId: String? = null,
        replyPreview: String? = null,
        replyImagePath: String? = null
    ) {
        val me = getOrCreateIdentity()
        val savedPath = imageBytes?.let { saveMediaBytes(it, "chat_srv") }
        val rowId = chatDao.insertMessage(
            ChatMessageEntity(
                id = messageId,
                peerId = peer.peerId,
                senderId = me.nostrPublicKeyHex,
                senderName = me.displayName,
                text = text,
                imagePath = savedPath,
                timestamp = timestampMillis,
                isFromMe = true,
                deliveryStatus = if (delivered) DeliveryStatus.DELIVERED else DeliveryStatus.QUEUED,
                isEncrypted = true,
                replyToId = replyToId,
                replyPreview = replyPreview,
                replyImagePath = replyImagePath
            )
        )
        if (rowId != -1L) {
            updateStreakForActivity(
                peerId = peer.peerId,
                isFromMe = true,
                timestampMillis = timestampMillis,
                isPhoto = imageBytes != null
            )
            if (imageBytes != null) {
                identityStore.recordScoreEvent(photosSentDelta = 1)
            } else {
                identityStore.recordScoreEvent(messagesSentDelta = 1)
            }
        }
    }

    suspend fun saveIncomingServerChat(
        eventId: String,
        senderPubHex: String,
        text: String,
        imageBytes: ByteArray?,
        timestampMillis: Long,
        targetPeerOverride: PeerEntity? = null,
        senderNameOverride: String? = null,
        replyToId: String? = null,
        replyPreview: String? = null,
        replyImagePath: String? = null
    ): Boolean {
        val peer = targetPeerOverride ?: peerDao.getPeerByNostrPubHex(senderPubHex.lowercase())
        if (peer == null || !peer.isApproved || peer.isBlocked) {
            return false
        }
        val me = getOrCreateIdentity()
        if (!peer.isGroup && me.nostrPublicKeyHex.isNotBlank() && senderPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)) {
            return false
        }
        val senderPeer = peerDao.getPeerByNostrPubHex(senderPubHex.lowercase())
        if (senderPeer?.isBlocked == true) {
            return false
        }
        if (chatDao.getMessageById(eventId) != null) {
            return false
        }
        val isChatCurrentlyOpen = activeChatPeerId == peer.peerId
        val latestReadTs = chatDao.getLatestReadIncomingTimestamp(peer.peerId) ?: 0L
        val isAlreadySeen = isChatCurrentlyOpen || (latestReadTs > 0L && timestampMillis <= latestReadTs)

        val finalSenderName = senderNameOverride?.takeIf { it.isNotBlank() }
            ?: senderPeer?.displayName
            ?: peer.displayName
        val savedPath = imageBytes?.let { saveMediaBytes(it, "chat_in") }
        val insertedRowId = chatDao.insertMessage(
            ChatMessageEntity(
                id = eventId,
                peerId = peer.peerId,
                senderId = senderPubHex,
                senderName = finalSenderName,
                text = text,
                imagePath = savedPath,
                timestamp = timestampMillis,
                isFromMe = false,
                deliveryStatus = if (isAlreadySeen) DeliveryStatus.READ else DeliveryStatus.DELIVERED,
                isEncrypted = true,
                replyToId = replyToId,
                replyPreview = replyPreview,
                replyImagePath = replyImagePath
            )
        )
        if (insertedRowId != -1L) {
            updateStreakForActivity(
                peerId = peer.peerId,
                isFromMe = false,
                timestampMillis = timestampMillis,
                isPhoto = imageBytes != null
            )
            if (imageBytes != null) {
                identityStore.recordScoreEvent(photosReceivedDelta = 1)
            } else {
                identityStore.recordScoreEvent(messagesReceivedDelta = 1)
            }
            if (!isAlreadySeen) {
                peerDao.incrementUnread(peer.peerId)
                val notifAllowed = me.notificationsEnabled &&
                    (if (peer.isGroup) me.notifyGroupChats else me.notifyDirectChats)
                if (notifAllowed) {
                    NexoNotificationHelper.notifyNewMessage(
                        context = context,
                        peerId = peer.peerId,
                        senderName = if (peer.isGroup) "${peer.displayName} • $finalSenderName" else peer.displayName,
                        preview = text,
                        hasPhoto = imageBytes != null
                    )
                }
            } else if (isChatCurrentlyOpen) {
                peerDao.clearUnread(peer.peerId)
                NexoNotificationHelper.cancelMessageNotification(context, peer.peerId)
                if (!peer.isGroup) {
                    _autoReadReceiptEvents.tryEmit(peer to timestampMillis)
                }
            }
            return true
        }
        return false
    }

    suspend fun saveSyncedOutgoingServerChat(
        eventId: String,
        recipientPubHex: String,
        text: String,
        imageBytes: ByteArray?,
        timestampMillis: Long,
        targetPeerOverride: PeerEntity? = null,
        replyToId: String? = null,
        replyPreview: String? = null,
        replyImagePath: String? = null
    ): Boolean {
        val peer = targetPeerOverride ?: peerDao.getPeerByNostrPubHex(recipientPubHex.lowercase())
        if (peer == null || !peer.isApproved) {
            return false
        }
        val me = getOrCreateIdentity()
        val savedPath = imageBytes?.let { saveMediaBytes(it, "chat_out") }
        val insertedRowId = chatDao.insertMessage(
            ChatMessageEntity(
                id = eventId,
                peerId = peer.peerId,
                senderId = me.nostrPublicKeyHex,
                senderName = me.displayName,
                text = text,
                imagePath = savedPath,
                timestamp = timestampMillis,
                isFromMe = true,
                deliveryStatus = DeliveryStatus.DELIVERED,
                isEncrypted = true,
                replyToId = replyToId,
                replyPreview = replyPreview,
                replyImagePath = replyImagePath
            )
        )
        if (insertedRowId != -1L) {
            updateStreakForActivity(
                peerId = peer.peerId,
                isFromMe = true,
                timestampMillis = timestampMillis,
                isPhoto = imageBytes != null
            )
        }
        return insertedRowId != -1L
    }

    suspend fun saveIncomingServerPost(
        postId: String,
        senderPubHex: String,
        authorName: String,
        caption: String,
        filterName: String?,
        imageBytes: ByteArray?,
        serverUrl: String,
        timestampMillis: Long,
        audiencePeerId: String? = null,
        audienceLabel: String = ""
    ): Boolean {
        val peer = peerDao.getPeerByNostrPubHex(senderPubHex.lowercase())
        val me = getOrCreateIdentity()
        val isMine = senderPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
        if (!isMine && peer?.isBlocked == true) {
            return false
        }
        val normGroupId = audiencePeerId?.trim()?.takeIf { it.startsWith("group_") }
        val groupPeer = normGroupId?.let { peerDao.getPeerById(it) }
        val isAllowedGroupMember = if (groupPeer != null && groupPeer.isGroup && groupPeer.isApproved && !groupPeer.isBlocked) {
            val memberHexes = resolveGroupMemberHexes(groupPeer)
            val memberPeerIds = extractGroupMemberPeerIds(groupPeer)
            senderPubHex.lowercase() in memberHexes || (peer != null && peer.peerId in memberPeerIds)
        } else {
            false
        }
        if (!isMine && (peer == null || !peer.isApproved) && !isAllowedGroupMember) {
            return false
        }
        val existing = feedDao.getPostById(postId)
        if (existing != null) return false

        val savedPath = imageBytes?.let { saveMediaBytes(it, "post_srv") }
        val resolvedAuthorId = if (isMine) me.peerId else (peer?.peerId ?: "nostr_${senderPubHex.lowercase().take(16)}")
        val candidateEditSenders = buildSet {
            add(senderPubHex.trim().lowercase())
            add(resolvedAuthorId.trim().lowercase())
            peer?.peerId?.trim()?.lowercase()?.let { add(it) }
            if (isMine) {
                add(me.peerId.trim().lowercase())
                me.nostrPublicKeyHex.trim().lowercase().takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }
        val pendingEditedCaption = consumePendingPostEdit(
            postId = postId,
            candidateSenderKeys = candidateEditSenders,
            hasImage = savedPath != null
        )
        val effectiveCaption = pendingEditedCaption ?: caption
        val isPreEdited = pendingEditedCaption != null
        val finalAuthorName = when {
            isMine -> me.displayName
            peer?.hasCustomNickname == true -> peer.displayName
            else -> authorName.ifBlank { peer?.displayName ?: (NostrCrypto.hexToNpub(senderPubHex).take(14) + "…") }
        }
        val rowId = feedDao.insertPost(
            FeedPostEntity(
                id = postId,
                authorId = resolvedAuthorId,
                authorName = finalAuthorName,
                caption = effectiveCaption,
                imagePath = savedPath,
                filterName = filterName,
                timestamp = timestampMillis,
                sourceType = PostSourceType.NOSTR,
                serverUrl = serverUrl,
                remoteId = postId,
                isEdited = isPreEdited,
                authorNostrPubHex = senderPubHex.lowercase(),
                audiencePeerId = audiencePeerId,
                audienceLabel = audienceLabel
            )
        )
        if (!isMine && rowId != -1L) {
            if (imageBytes != null) {
                identityStore.recordScoreEvent(photosReceivedDelta = 1)
                peer?.let {
                    updateStreakForActivity(
                        peerId = it.peerId,
                        isFromMe = false,
                        timestampMillis = timestampMillis,
                        isPhoto = true
                    )
                }
                if (!audiencePeerId.isNullOrBlank() && audiencePeerId.startsWith("group_")) {
                    updateStreakForActivity(
                        peerId = audiencePeerId,
                        isFromMe = false,
                        timestampMillis = timestampMillis,
                        isPhoto = true
                    )
                }
            } else {
                identityStore.recordScoreEvent(messagesReceivedDelta = 1)
            }
            val isPostAlreadySeen = me.lastSeenFeedTimestamp > 0L && timestampMillis <= me.lastSeenFeedTimestamp
            if (me.notificationsEnabled && me.notifyFriendPhotos && !isPostAlreadySeen) {
                NexoNotificationHelper.notifyNewFriendPhoto(
                    context = context,
                    postId = postId,
                    authorName = finalAuthorName,
                    caption = caption,
                    hasPhoto = imageBytes != null
                )
            }
        }
        return rowId != -1L
    }

    suspend fun createLocalOrP2pFeedPost(
        caption: String,
        imageBytes: ByteArray? = null,
        filterName: String? = null,
        sourceType: String = PostSourceType.P2P,
        serverUrl: String = "",
        targetAudiencePeers: List<PeerEntity> = emptyList()
    ): Pair<FeedPostEntity, List<OutboxPacketEntity>> {
        val me = getOrCreateIdentity()
        val postId = UUID.randomUUID().toString()
        val timestamp = System.currentTimeMillis()
        val sanitizedBytes = imageBytes?.let { stripImageMetadata(it) }
        val savedPath = sanitizedBytes?.let { saveMediaBytes(it, "post") }
        val distinctTargets = targetAudiencePeers.distinctBy { it.peerId }
        val audiencePeerId = if (distinctTargets.isNotEmpty()) {
            distinctTargets.joinToString(",") { it.peerId }
        } else {
            null
        }
        val audienceLabel = if (distinctTargets.isNotEmpty()) {
            distinctTargets.joinToString(", ") { it.displayName }
        } else {
            ""
        }

        val post = FeedPostEntity(
            id = postId,
            authorId = me.peerId,
            authorName = me.displayName,
            caption = caption,
            imagePath = savedPath,
            filterName = filterName,
            timestamp = timestamp,
            sourceType = sourceType,
            serverUrl = serverUrl,
            authorNostrPubHex = me.nostrPublicKeyHex,
            audiencePeerId = audiencePeerId,
            audienceLabel = audienceLabel
        )
        val rowId = feedDao.insertPost(post)
        if (rowId != -1L) {
            if (imageBytes != null) {
                identityStore.recordScoreEvent(photosSentDelta = 1)
                val streakTargetIds = if (distinctTargets.isNotEmpty()) {
                    distinctTargets.flatMap { target ->
                        if (target.isGroup) {
                            val memberIds = extractGroupMemberHexes(target)
                                .mapNotNull { hex -> peerDao.getPeerByNostrPubHex(hex)?.peerId }
                            listOf(target.peerId) + memberIds
                        } else {
                            listOf(target.peerId)
                        }
                    }.distinct()
                } else {
                    peerDao.getAllPeersOnce()
                        .filter { it.isApproved && !it.isBlocked && !it.isGroup && it.allowPhotos }
                        .map { it.peerId }
                }
                for (targetId in streakTargetIds) {
                    updateStreakForActivity(
                        peerId = targetId,
                        isFromMe = true,
                        timestampMillis = timestamp,
                        isPhoto = true
                    )
                }
            } else {
                identityStore.recordScoreEvent(messagesSentDelta = 1)
            }
        }

        val peers = if (distinctTargets.isEmpty()) {
            peerDao.getAllPeersOnce().filter {
                !it.isGroup &&
                    it.peerId != me.peerId &&
                    it.isApproved &&
                    !it.isBlocked &&
                    it.publicKeyBase64.isNotBlank() &&
                    (imageBytes == null || it.allowPhotos)
            }
        } else {
            distinctTargets
                .flatMap { target ->
                    when {
                        target.isBlocked || !target.isApproved -> emptyList()
                        target.isGroup -> resolveGroupMemberPeers(target)
                        else -> listOf(target)
                    }
                }
                .distinctBy { it.peerId }
                .filter {
                    !it.isGroup &&
                        it.peerId != me.peerId &&
                        it.isApproved &&
                        !it.isBlocked &&
                        it.publicKeyBase64.isNotBlank()
                }
        }
        val packets = peers.map { peer ->
            val innerJson = buildPostPayloadJson(post, imageBytes, forPeer = peer)
            val sharedKey = CryptoManager.deriveSharedKey(me.privateKeyBase64, peer.publicKeyBase64)
            val packetId = "$postId:${peer.peerId}"
            val encrypted = CryptoManager.encrypt(
                sharedKey = sharedKey,
                plaintext = innerJson.toByteArray(StandardCharsets.UTF_8),
                aad = "${me.peerId}->${peer.peerId}:$packetId"
            )
            OutboxPacketEntity(
                packetId = packetId,
                targetPeerId = peer.peerId,
                packetKind = PacketKind.POST,
                relatedEntityId = postId,
                ivBase64 = encrypted.ivBase64,
                cipherBase64 = encrypted.cipherBase64,
                createdAt = timestamp,
                delivered = false
            ).also { outboxDao.insertPacket(it) }
        }
        return post to packets
    }

    suspend fun encryptPostForPeer(post: FeedPostEntity, peer: PeerEntity): OutboxPacketEntity {
        val me = getOrCreateIdentity()
        val imageBytes = post.imagePath?.let { path ->
            val f = File(path)
            if (f.exists()) f.readBytes() else null
        }
        val innerJson = buildPostPayloadJson(post, imageBytes, forPeer = peer)
        val sharedKey = CryptoManager.deriveSharedKey(me.privateKeyBase64, peer.publicKeyBase64)
        val packetId = "${post.id}:${peer.peerId}"
        val encrypted = CryptoManager.encrypt(
            sharedKey = sharedKey,
            plaintext = innerJson.toByteArray(StandardCharsets.UTF_8),
            aad = "${me.peerId}->${peer.peerId}:$packetId"
        )
        return OutboxPacketEntity(
            packetId = packetId,
            targetPeerId = peer.peerId,
            packetKind = PacketKind.POST,
            relatedEntityId = post.id,
            ivBase64 = encrypted.ivBase64,
            cipherBase64 = encrypted.cipherBase64,
            createdAt = post.timestamp,
            delivered = false
        )
    }

    internal fun buildPostPayloadJson(
        post: FeedPostEntity,
        imageBytes: ByteArray?,
        forPeer: PeerEntity? = null
    ): String {
        return JSONObject().apply {
            put("id", post.id)
            put("authorName", post.authorName)
            put("caption", post.caption)
            put("filterName", post.filterName ?: "")
            put("timestamp", post.timestamp)
            val rawAudienceId = post.audiencePeerId?.trim().orEmpty()
            if (rawAudienceId.isNotBlank()) {
                put("exclusive", true)
                val audienceIds = rawAudienceId.split(",").map { it.trim() }.filter { it.isNotBlank() }
                val isSingleGroup = audienceIds.size == 1 && audienceIds.first().startsWith("group_")
                if (forPeer == null || isSingleGroup) {
                    val audienceType = when {
                        isSingleGroup -> "group"
                        audienceIds.size > 1 -> "multi"
                        else -> "peer"
                    }
                    put("audienceType", audienceType)
                    put("audienceId", rawAudienceId)
                    if (post.audienceLabel.isNotBlank()) {
                        put("audienceLabel", post.audienceLabel)
                    }
                } else {
                    // Never leak co-recipient names or IDs to individual recipients
                    put("audienceType", "peer")
                    put("audienceLabel", "Privé")
                }
            }
            if (post.isEdited) {
                put("isEdited", true)
            }
            val likers = parseLikedByList(post.likedByJson)
            if (likers.isNotEmpty()) {
                put("likedBy", JSONArray(likers))
            }
            if (imageBytes != null) {
                put("imageBase64", Base64.encodeToString(imageBytes, Base64.NO_WRAP))
            }
        }.toString()
    }

    suspend fun receiveEncryptedPacket(
        senderId: String,
        packetId: String,
        packetKind: String,
        ivBase64: String,
        cipherBase64: String,
        markUnread: Boolean = true
    ): Boolean {
        val me = getOrCreateIdentity()
        val peer = peerDao.getPeerById(senderId) ?: return false
        if (!peer.isApproved || peer.isBlocked) return false

        return try {
            val sharedKey = CryptoManager.deriveSharedKey(me.privateKeyBase64, peer.publicKeyBase64)
            val plaintext = CryptoManager.decrypt(
                sharedKey = sharedKey,
                ivBase64 = ivBase64,
                cipherBase64 = cipherBase64,
                aad = "$senderId->${me.peerId}:$packetId"
            )
            val json = JSONObject(String(plaintext, StandardCharsets.UTF_8))
            when (packetKind) {
                PacketKind.CHAT -> {
                    when (json.optString("ctrl")) {
                        "edit" -> {
                            editChatMessage(json.getString("targetId"), json.getString("newText"))
                            return true
                        }
                        "edit_post" -> {
                            val targetId = json.optString("targetId", "")
                            val newCaption = json.optString("newCaption", "")
                            val editTs = json.optLong("ts", System.currentTimeMillis())
                            if (targetId.isNotBlank()) {
                                val senderKeys = buildSet {
                                    add(senderId.trim().lowercase())
                                    peer.nostrPubHex?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }
                                applyOrQueueRemotePostEdit(
                                    postId = targetId,
                                    senderKeys = senderKeys,
                                    newCaption = newCaption,
                                    editTsMillis = editTs
                                )
                            }
                            return true
                        }
                        "delete" -> {
                            softDeleteChatMessage(json.getString("targetId"))
                            return true
                        }
                        "delete_post" -> {
                            val targetId = json.optString("targetId", "")
                            if (targetId.isNotBlank()) {
                                val existing = feedDao.getPostById(targetId)
                                if (existing != null && existing.authorId == senderId) {
                                    deletePost(targetId)
                                }
                            }
                            return true
                        }
                        "react" -> {
                            applyRemoteReaction(
                                messageId = json.getString("targetId"),
                                emoji = json.getString("emoji"),
                                actorId = senderId
                            )
                            return true
                        }
                        "like_post" -> {
                            val targetId = json.optString("targetId", "")
                            val liked = json.optBoolean("liked", true)
                            val actorKey = (peer.nostrPubHex?.takeIf { it.isNotBlank() } ?: peer.peerId).lowercase()
                            if (targetId.isNotBlank()) {
                                applyRemotePostLike(targetId, actorKey, liked)
                            }
                            return true
                        }
                        "presence" -> {
                            val actType = json.optString("activityType", "")
                            val ts = json.optLong("ts", System.currentTimeMillis())
                            val reportedOnline = json.optBoolean("online", false)
                            val fresh = (System.currentTimeMillis() - ts) < 180_000L
                            val effectiveOnline = reportedOnline && fresh
                            val effectiveStatus = if (effectiveOnline) "online" else "offline"
                            updatePeerPresence(
                                peerId = senderId,
                                isOnline = effectiveOnline,
                                type = actType,
                                detail = json.optString("activityDetail", ""),
                                updatedAt = ts,
                                seenAt = ts,
                                presenceStatus = effectiveStatus
                            )
                            return true
                        }
                        "profile" -> {
                            val newName = json.optString("name", "").trim().take(28)
                            val hasHandleKey = json.has("handle")
                            val newHandle = if (hasHandleKey) HandleCodec.normalizeHandle(json.optString("handle", "")) else peer.handle
                            val nextDisplayName = if (!peer.hasCustomNickname && newName.isNotBlank()) newName else peer.displayName
                            peerDao.upsertPeer(
                                peer.copy(
                                    displayName = nextDisplayName,
                                    handle = newHandle
                                )
                            )
                            val pubHex = peer.nostrPubHex
                            if (!pubHex.isNullOrBlank()) {
                                feedDao.updateNostrAuthorProfile(pubHex, nextDisplayName, peer.avatarPath)
                                postCommentDao.updateNostrAuthorName(pubHex, nextDisplayName)
                            }
                            return true
                        }
                        "comment_post" -> {
                            val commentId = json.optString("id", "")
                            val postId = json.optString("postId", "")
                            val text = json.optString("text", "")
                            val ts = json.optLong("ts", System.currentTimeMillis())
                            if (commentId.isNotBlank() && postId.isNotBlank() && text.isNotBlank()) {
                                saveIncomingFeedComment(
                                    commentId = commentId,
                                    postId = postId,
                                    senderId = senderId,
                                    senderName = peer.displayName,
                                    senderPubHex = peer.nostrPubHex,
                                    text = text,
                                    timestamp = ts
                                )
                            }
                            return true
                        }
                        "delete_comment_post" -> {
                            val commentId = json.optString("commentId", "")
                            if (commentId.isNotBlank()) {
                                val actorKeys = buildSet {
                                    add(senderId.trim().lowercase())
                                    peer.nostrPubHex?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }
                                deleteFeedCommentIfAuthorized(commentId, actorKeys)
                            }
                            return true
                        }
                        "comment_count_post" -> {
                            val targetId = json.optString("targetId", "")
                            val count = json.optInt("count", -1)
                            if (targetId.isNotBlank() && count >= 0) {
                                val senderKeys = buildSet {
                                    add(senderId.trim().lowercase())
                                    peer.nostrPubHex?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { add(it) }
                                }
                                applyRemoteCommentCount(targetId, count, senderKeys)
                            }
                            return true
                        }
                        "location" -> {
                            val ts = json.optLong("ts", System.currentTimeMillis())
                            val fresh = (System.currentTimeMillis() - ts) < LOCATION_TTL_MS
                            val hasCoords = fresh && json.has("lat") && json.has("lon") && !json.isNull("lat")
                            updatePeerLocation(
                                peerId = senderId,
                                lat = if (hasCoords) json.optDouble("lat") else null,
                                lon = if (hasCoords) json.optDouble("lon") else null,
                                label = if (hasCoords) json.optString("label", "") else "",
                                updatedAt = if (hasCoords) ts else 0L
                            )
                            return true
                        }
                        "read" -> {
                            val upToTs = json.optLong("upToTs", 0L)
                            markOutgoingMessagesRead(senderId, upToTs)
                            return true
                        }
                    }

                    val msgId = json.getString("id")
                    if (chatDao.getMessageById(msgId) != null) {
                        return true
                    }
                    val text = json.optString("text", "")
                    val timestamp = json.optLong("timestamp", System.currentTimeMillis())
                    val isChatCurrentlyOpen = activeChatPeerId == senderId
                    val latestReadTs = chatDao.getLatestReadIncomingTimestamp(senderId) ?: 0L
                    val isAlreadySeen = !markUnread ||
                        isChatCurrentlyOpen ||
                        (latestReadTs > 0L && timestamp <= latestReadTs)
                    val imgBase64 = json.optString("imageBase64", "")
                    val replyToId = json.optString("replyToId", "").ifBlank { null }
                    val replyPreview = json.optString("replyPreview", "").ifBlank { null }
                    val replyImgB64 = json.optString("replyImg", "")
                    val savedPath = if (imgBase64.isNotBlank()) {
                        saveMediaBytes(Base64.decode(imgBase64, Base64.DEFAULT), "chat")
                    } else null
                    val savedReplyImgPath = if (replyImgB64.isNotBlank()) {
                        runCatching { Base64.decode(replyImgB64, Base64.DEFAULT) }.getOrNull()
                            ?.let { saveMediaBytes(it, "reply") }
                    } else null
                    val rowId = chatDao.insertMessage(
                        ChatMessageEntity(
                            id = msgId,
                            peerId = senderId,
                            senderId = senderId,
                            senderName = peer.displayName,
                            text = text,
                            imagePath = savedPath,
                            timestamp = timestamp,
                            isFromMe = false,
                            deliveryStatus = if (isAlreadySeen) DeliveryStatus.READ else DeliveryStatus.DELIVERED,
                            isEncrypted = true,
                            replyToId = replyToId,
                            replyPreview = replyPreview,
                            replyImagePath = savedReplyImgPath
                        )
                    )
                    if (rowId != -1L) {
                        updateStreakForActivity(
                            peerId = senderId,
                            isFromMe = false,
                            timestampMillis = timestamp,
                            isPhoto = savedPath != null
                        )
                        if (savedPath != null) {
                            identityStore.recordScoreEvent(photosReceivedDelta = 1)
                        } else {
                            identityStore.recordScoreEvent(messagesReceivedDelta = 1)
                        }
                        if (!isAlreadySeen) {
                            peerDao.incrementUnread(senderId)
                            if (me.notificationsEnabled && me.notifyDirectChats) {
                                NexoNotificationHelper.notifyNewMessage(
                                    context = context,
                                    peerId = senderId,
                                    senderName = peer.displayName,
                                    preview = text,
                                    hasPhoto = savedPath != null
                                )
                            }
                        } else if (isChatCurrentlyOpen) {
                            peerDao.clearUnread(senderId)
                            NexoNotificationHelper.cancelMessageNotification(context, senderId)
                            if (!peer.isGroup) {
                                _autoReadReceiptEvents.tryEmit(peer to timestamp)
                            }
                        }
                    }
                    true
                }

                PacketKind.POST -> {
                    val postId = json.getString("id")
                    if (feedDao.getPostById(postId) != null) {
                        return true
                    }
                    val authorName = json.optString("authorName", peer.displayName)
                    val caption = json.optString("caption", "")
                    val filterName = json.optString("filterName", "").ifBlank { null }
                    val timestamp = json.optLong("timestamp", System.currentTimeMillis())
                    val isEdited = json.optBoolean("isEdited", false)
                    val isExclusive = json.optBoolean("exclusive", false)
                    val audienceType = json.optString("audienceType", "")
                    val audienceId = json.optString("audienceId", "")
                    val rawAudienceLabel = json.optString("audienceLabel", "")
                        .removePrefix("Uniquement : groupe ")
                        .removePrefix("Uniquement : ")
                        .trim()
                    val resolvedAudiencePeerId = when {
                        audienceType == "group" && audienceId.isNotBlank() ->
                            if (audienceId.startsWith("group_")) audienceId else "group_$audienceId"
                        isExclusive -> senderId
                        else -> null
                    }
                    val resolvedGroupPeer = if (resolvedAudiencePeerId != null && resolvedAudiencePeerId.startsWith("group_")) {
                        peerDao.getPeerById(resolvedAudiencePeerId)
                    } else null
                    val resolvedAudienceLabel = when {
                        audienceType == "group" -> resolvedGroupPeer?.displayName
                            ?: rawAudienceLabel.ifBlank { "Groupe" }
                        isExclusive -> "Privé"
                        else -> ""
                    }
                    val likedByArr = json.optJSONArray("likedBy")
                    val likedByList = buildList {
                        if (likedByArr != null) {
                            for (i in 0 until likedByArr.length()) {
                                val v = likedByArr.optString(i).trim().lowercase()
                                if (v.isNotBlank() && v !in this) add(v)
                            }
                        }
                    }
                    val myActorKey = me.nostrPublicKeyHex.ifBlank { me.peerId }.lowercase()
                    val imgBase64 = json.optString("imageBase64", "")
                    val savedPath = if (imgBase64.isNotBlank()) {
                        saveMediaBytes(Base64.decode(imgBase64, Base64.DEFAULT), "post")
                    } else null
                    val candidateEditSenders = buildSet {
                        add(senderId.trim().lowercase())
                        peer.nostrPubHex?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                    val pendingEditedCaption = consumePendingPostEdit(
                        postId = postId,
                        candidateSenderKeys = candidateEditSenders,
                        hasImage = savedPath != null
                    )
                    val effectiveCaption = pendingEditedCaption ?: caption
                    val effectiveEdited = isEdited || pendingEditedCaption != null

                    val rowId = feedDao.insertPost(
                        FeedPostEntity(
                            id = postId,
                            authorId = senderId,
                            authorName = authorName,
                            caption = effectiveCaption,
                            imagePath = savedPath,
                            filterName = filterName,
                            timestamp = timestamp,
                            likesCount = likedByList.size,
                            isLikedByMe = myActorKey in likedByList,
                            sourceType = PostSourceType.P2P,
                            isEdited = effectiveEdited,
                            audiencePeerId = resolvedAudiencePeerId,
                            audienceLabel = resolvedAudienceLabel,
                            likedByJson = JSONArray(likedByList).toString()
                        )
                    )
                    if (rowId != -1L) {
                        if (savedPath != null) {
                            identityStore.recordScoreEvent(photosReceivedDelta = 1)
                            updateStreakForActivity(
                                peerId = senderId,
                                isFromMe = false,
                                timestampMillis = timestamp,
                                isPhoto = true
                            )
                            if (!resolvedAudiencePeerId.isNullOrBlank() && resolvedAudiencePeerId.startsWith("group_")) {
                                updateStreakForActivity(
                                    peerId = resolvedAudiencePeerId,
                                    isFromMe = false,
                                    timestampMillis = timestamp,
                                    isPhoto = true
                                )
                            }
                        } else {
                            identityStore.recordScoreEvent(messagesReceivedDelta = 1)
                        }
                        val isPostAlreadySeen = me.lastSeenFeedTimestamp > 0L && timestamp <= me.lastSeenFeedTimestamp
                        if (me.notificationsEnabled && me.notifyFriendPhotos && !isPostAlreadySeen) {
                            NexoNotificationHelper.notifyNewFriendPhoto(
                                context = context,
                                postId = postId,
                                authorName = authorName,
                                caption = caption,
                                hasPhoto = savedPath != null
                            )
                        }
                    }
                    peerDao.updateFeedSyncAt(senderId, maxOf(peer.lastFeedSyncAt, timestamp))
                    true
                }

                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun upsertFederatedPosts(posts: List<FeedPostEntity>) {
        if (posts.isEmpty()) return
        for (incoming in posts) {
            val existing = feedDao.getPostById(incoming.id)
            if (existing == null) {
                feedDao.insertPost(incoming)
            } else {
                val mergedLikers = (parseLikedByList(existing.likedByJson) + parseLikedByList(incoming.likedByJson)).distinct()
                feedDao.upsertPosts(
                    listOf(
                        incoming.copy(
                            isLikedByMe = existing.isLikedByMe || incoming.isLikedByMe,
                            likesCount = maxOf(existing.likesCount, incoming.likesCount, mergedLikers.size),
                            imagePath = existing.imagePath ?: incoming.imagePath,
                            isEdited = existing.isEdited || incoming.isEdited,
                            likedByJson = JSONArray(mergedLikers).toString()
                        )
                    )
                )
            }
        }
    }

    suspend fun saveOutboxPacket(packet: OutboxPacketEntity) {
        outboxDao.insertPacket(packet)
    }

    suspend fun getPendingPacketsForPeer(peerId: String): List<OutboxPacketEntity> =
        outboxDao.getPendingPacketsForPeer(peerId)

    suspend fun getMyPostsMissingForPeer(
        peer: PeerEntity,
        sinceTimestamp: Long,
        knownPostIds: Set<String>
    ): List<OutboxPacketEntity> {
        if (!peer.allowPhotos || peer.isGroup || peer.isBlocked) return emptyList()
        val me = getOrCreateIdentity()
        val allPeersById = peerDao.getAllPeersOnce().associateBy { it.peerId }
        val myPosts = if (sinceTimestamp <= 0L) {
            feedDao.getAllMyPosts(me.peerId)
        } else {
            feedDao.getMyPostsSince(me.peerId, sinceTimestamp)
        }
        return myPosts
            .filter { post ->
                post.id !in knownPostIds &&
                    isPostAudienceMatchForPeer(
                        audiencePeerId = post.audiencePeerId,
                        targetPeerId = peer.peerId,
                        targetNostrPubHex = peer.nostrPubHex,
                        groupsById = allPeersById
                    )
            }
            .map { encryptPostForPeer(it, peer) }
    }

    suspend fun getKnownPostIdsForAuthor(authorId: String): List<String> =
        feedDao.getKnownPostIdsForAuthor(authorId)

    suspend fun markPacketsAcked(packetIds: List<String>) {
        for (packetId in packetIds) {
            val packet = outboxDao.getPacketById(packetId)
            outboxDao.markPacketDelivered(packetId)
            if (packet != null && packet.packetKind == PacketKind.CHAT) {
                chatDao.updateDeliveryStatus(packet.relatedEntityId, DeliveryStatus.DELIVERED)
            }
        }
    }

    private fun parseLikedByList(jsonStr: String): MutableList<String> {
        if (jsonStr.isBlank()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(jsonStr)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim().lowercase()
                    if (v.isNotBlank() && v !in this) add(v)
                }
            }.toMutableList()
        }.getOrDefault(mutableListOf())
    }

    suspend fun toggleLike(postId: String): Pair<FeedPostEntity, Boolean>? {
        val post = feedDao.getPostById(postId) ?: return null
        val me = getOrCreateIdentity()
        val myActorKey = me.nostrPublicKeyHex.ifBlank { me.peerId }.lowercase()
        val likers = parseLikedByList(post.likedByJson)
        val externalDelta = (post.likesCount - likers.size - (if (post.isLikedByMe && myActorKey !in likers) 1 else 0))
            .coerceAtLeast(0)
        val newLiked = !post.isLikedByMe
        if (newLiked) {
            if (myActorKey !in likers) likers.add(myActorKey)
        } else {
            likers.removeAll { it == myActorKey || it == me.peerId.lowercase() }
        }
        val newCount = externalDelta + likers.size
        val updatedJson = JSONArray(likers).toString()
        feedDao.updateLikeState(postId, newLiked, newCount, updatedJson)
        return post.copy(
            isLikedByMe = newLiked,
            likesCount = newCount,
            likedByJson = updatedJson
        ) to newLiked
    }

    suspend fun applyRemotePostLike(postId: String, actorKey: String, liked: Boolean) {
        val post = feedDao.getPostById(postId) ?: return
        val normalizedActor = actorKey.trim().lowercase()
        if (normalizedActor.isBlank()) return
        val me = getOrCreateIdentity()
        val myActorKey = me.nostrPublicKeyHex.ifBlank { me.peerId }.lowercase()
        val likers = parseLikedByList(post.likedByJson)
        val externalDelta = (post.likesCount - likers.size - (if (post.isLikedByMe && myActorKey !in likers) 1 else 0))
            .coerceAtLeast(0)
        if (liked) {
            if (normalizedActor !in likers) likers.add(normalizedActor)
        } else {
            likers.removeAll { it == normalizedActor }
        }
        val isFromMyOtherDevice = normalizedActor == myActorKey || normalizedActor == me.peerId.lowercase()
        val newLikedByMe = if (isFromMyOtherDevice) liked else post.isLikedByMe
        val newCount = externalDelta + likers.size + (if (newLikedByMe && myActorKey !in likers) 1 else 0)
        val updatedJson = JSONArray(likers).toString()
        feedDao.updateLikeState(postId, newLikedByMe, newCount, updatedJson)
    }

    suspend fun getPostById(postId: String): FeedPostEntity? =
        feedDao.getPostById(postId)

    suspend fun editFeedPost(postId: String, newCaption: String): FeedPostEntity? {
        val existing = feedDao.getPostById(postId) ?: return null
        val cleaned = newCaption.trim()
        val hasImage = !existing.imagePath.isNullOrBlank() || !existing.remoteImageUrl.isNullOrBlank()
        if (cleaned.isEmpty() && !hasImage) return null
        feedDao.editPost(postId, cleaned)
        return existing.copy(caption = cleaned, isEdited = true)
    }

    suspend fun applyOrQueueRemotePostEdit(
        postId: String,
        senderKeys: Set<String>,
        newCaption: String,
        editTsMillis: Long
    ): Boolean {
        val normalizedSenders = senderKeys.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        if (postId.isBlank() || normalizedSenders.isEmpty()) return false
        val existing = feedDao.getPostById(postId)
        if (existing != null) {
            val authorMatches = existing.authorId.trim().lowercase() in normalizedSenders ||
                (existing.authorNostrPubHex?.trim()?.lowercase()?.let { it in normalizedSenders } == true)
            if (!authorMatches) return false
            editFeedPost(postId, newCaption)
            synchronized(pendingPostEditsLock) {
                pendingPostEditsPrefs.edit().remove("${identityStore.currentDbName}:$postId").apply()
            }
            return true
        }
        val cleaned = newCaption.trim()
        val prefKey = "${identityStore.currentDbName}:$postId"
        synchronized(pendingPostEditsLock) {
            val currentRaw = pendingPostEditsPrefs.getString(prefKey, null)
            val currentTs = currentRaw?.let { runCatching { JSONObject(it).optLong("ts", 0L) }.getOrNull() } ?: 0L
            if (editTsMillis >= currentTs) {
                val payload = JSONObject().apply {
                    put("caption", cleaned)
                    put("ts", editTsMillis)
                    put("senders", JSONArray(normalizedSenders.toList()))
                }.toString()
                pendingPostEditsPrefs.edit().putString(prefKey, payload).apply()
            }
        }
        return true
    }

    private fun consumePendingPostEdit(
        postId: String,
        candidateSenderKeys: Set<String>,
        hasImage: Boolean
    ): String? {
        if (postId.isBlank()) return null
        val normalizedCandidates = candidateSenderKeys.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        val prefKey = "${identityStore.currentDbName}:$postId"
        val raw = synchronized(pendingPostEditsLock) {
            val v = pendingPostEditsPrefs.getString(prefKey, null) ?: return null
            pendingPostEditsPrefs.edit().remove(prefKey).apply()
            v
        }
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val sendersArr = json.optJSONArray("senders") ?: return null
        var authorized = false
        for (i in 0 until sendersArr.length()) {
            val s = sendersArr.optString(i).trim().lowercase()
            if (s.isNotBlank() && s in normalizedCandidates) {
                authorized = true
                break
            }
        }
        if (!authorized) return null
        val caption = json.optString("caption", "").trim()
        return if (caption.isNotEmpty() || hasImage) caption else null
    }

    private fun isPostAuthoredByMe(post: FeedPostEntity, me: LocalIdentity): Boolean {
        return post.authorId == me.peerId ||
            (!post.authorNostrPubHex.isNullOrBlank() &&
                post.authorNostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true))
    }

    private fun isPostAuthoredBy(post: FeedPostEntity, actorKeys: Set<String>): Boolean {
        val normalized = actorKeys.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        if (normalized.isEmpty()) return false
        return post.authorId.trim().lowercase() in normalized ||
            (post.authorNostrPubHex?.trim()?.lowercase()?.let { it in normalized } == true)
    }

    suspend fun addLocalFeedComment(postId: String, rawText: String): Pair<FeedPostEntity, PostCommentEntity>? {
        val post = feedDao.getPostById(postId) ?: return null
        val cleaned = rawText.trim().take(280)
        if (cleaned.isEmpty()) return null
        val me = getOrCreateIdentity()
        val comment = PostCommentEntity(
            id = UUID.randomUUID().toString(),
            postId = postId,
            authorId = me.peerId,
            authorName = me.displayName,
            authorNostrPubHex = me.nostrPublicKeyHex.ifBlank { null },
            text = cleaned,
            timestamp = System.currentTimeMillis()
        )
        postCommentDao.insertComment(comment)
        val localCount = postCommentDao.getCommentCountForPost(postId)
        val nextCount = if (isPostAuthoredByMe(post, me)) {
            localCount
        } else {
            maxOf(post.commentsCount + 1, localCount)
        }
        feedDao.updateCommentsCount(postId, nextCount)
        return post.copy(commentsCount = nextCount) to comment
    }

    suspend fun saveIncomingFeedComment(
        commentId: String,
        postId: String,
        senderId: String,
        senderName: String,
        senderPubHex: String?,
        text: String,
        timestamp: Long
    ): Boolean {
        val cleaned = text.trim().take(280)
        if (commentId.isBlank() || postId.isBlank() || cleaned.isEmpty()) return false
        val post = feedDao.getPostById(postId) ?: return false
        val me = getOrCreateIdentity()
        val isFromMe = senderId == me.peerId ||
            (!senderPubHex.isNullOrBlank() && senderPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true))
        val isPostAuthor = isPostAuthoredByMe(post, me)
        // Only the post author and the comment author are allowed to store/read comment contents
        if (!isPostAuthor && !isFromMe) {
            return false
        }
        val comment = PostCommentEntity(
            id = commentId,
            postId = postId,
            authorId = if (isFromMe) me.peerId else senderId,
            authorName = if (isFromMe) me.displayName else senderName.ifBlank { "Ami" },
            authorNostrPubHex = senderPubHex?.trim()?.lowercase()?.takeIf { it.isNotBlank() },
            text = cleaned,
            timestamp = timestamp
        )
        val rowId = postCommentDao.insertComment(comment)
        if (rowId == -1L) return false
        val localCount = postCommentDao.getCommentCountForPost(postId)
        if (isPostAuthor) {
            feedDao.updateCommentsCount(postId, localCount)
            _authorCommentCountEvents.tryEmit(postId to localCount)
        } else {
            feedDao.updateCommentsCount(postId, maxOf(post.commentsCount, localCount))
        }
        return true
    }

    suspend fun deleteFeedCommentIfAuthorized(commentId: String, actorKeys: Set<String>): Boolean {
        val comment = postCommentDao.getCommentById(commentId) ?: return false
        val post = feedDao.getPostById(comment.postId)
        val normalizedActors = actorKeys.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        val isCommentAuthor = comment.authorId.trim().lowercase() in normalizedActors ||
            (comment.authorNostrPubHex?.trim()?.lowercase()?.let { it in normalizedActors } == true)
        val isPostAuthor = post != null && isPostAuthoredBy(post, normalizedActors)
        if (!isCommentAuthor && !isPostAuthor) return false
        postCommentDao.deleteCommentById(commentId)
        if (post != null) {
            val me = getOrCreateIdentity()
            val localCount = postCommentDao.getCommentCountForPost(post.id)
            if (isPostAuthoredByMe(post, me)) {
                feedDao.updateCommentsCount(post.id, localCount)
                _authorCommentCountEvents.tryEmit(post.id to localCount)
            } else {
                val decremented = maxOf(localCount, (post.commentsCount - 1).coerceAtLeast(0))
                feedDao.updateCommentsCount(post.id, decremented)
            }
        }
        return true
    }

    suspend fun applyRemoteCommentCount(postId: String, count: Int, senderKeys: Set<String>): Boolean {
        if (postId.isBlank() || count < 0) return false
        val post = feedDao.getPostById(postId) ?: return false
        if (!isPostAuthoredBy(post, senderKeys)) return false
        val localCount = postCommentDao.getCommentCountForPost(postId)
        val safeCount = maxOf(count.coerceAtLeast(0), localCount)
        feedDao.updateCommentsCount(postId, safeCount)
        return true
    }

    suspend fun getCommentById(commentId: String): PostCommentEntity? =
        postCommentDao.getCommentById(commentId)

    suspend fun deletePost(postId: String) {
        synchronized(pendingPostEditsLock) {
            pendingPostEditsPrefs.edit().remove("${identityStore.currentDbName}:$postId").apply()
        }
        postCommentDao.deleteCommentsForPost(postId)
        feedDao.deletePostById(postId)
    }

    // --- Private Federated Servers (Nostr Private Relays / Mastodon Private Instances) ---
    suspend fun getAllServersOnce(): List<ServerEntity> = serverDao.getAllServersOnce()

    suspend fun getEnabledServersOnce(): List<ServerEntity> = serverDao.getEnabledServersOnce()

    suspend fun getServerById(id: String): ServerEntity? = serverDao.getServerById(id)

    suspend fun getServerByUrl(url: String): ServerEntity? = serverDao.getServerByUrl(url)

    suspend fun upsertServer(server: ServerEntity) = serverDao.upsertServer(server)

    suspend fun setServerEnabled(id: String, enabled: Boolean) = serverDao.setServerEnabled(id, enabled)

    suspend fun updateServerStatus(id: String, status: String, lastError: String? = null) {
        serverDao.updateServerStatus(id, status, lastError, System.currentTimeMillis())
    }

    suspend fun updateServerAuth(
        id: String,
        token: String?,
        handle: String?,
        clientId: String?,
        clientSecret: String?
    ) {
        serverDao.updateServerAuth(id, token, handle, clientId, clientSecret)
    }

    private fun normalizeRelayUrlKey(url: String): String =
        url.trim().trimEnd('/').lowercase()

    suspend fun ensureDefaultFreeEncryptedServersSeeded() = serverSeedMutex.withLock {
        val dbName = identityStore.currentDbName
        val needsInitialSeed = !identityStore.hasSeededDefaultServers()
        val needsPrimalClean = !identityStore.hasMigratedPrimalCleanServers()
        val needsThreeRelaysV2 = !identityStore.hasMigratedThreeDefaultRelaysV2(dbName)
        if (!needsInitialSeed && !needsPrimalClean && !needsThreeRelaysV2) {
            return@withLock
        }

        val now = System.currentTimeMillis()
        val existing = serverDao.getAllServersOnce()

        for (srv in existing) {
            val cleanedName = srv.name
                .replace(" (Gratuit • E2EE)", "", ignoreCase = true)
                .replace("(Gratuit • E2EE)", "", ignoreCase = true)
                .trim()
                .let { base ->
                    if (normalizeRelayUrlKey(srv.url) == "wss://relay.primal.net" &&
                        base.equals("relay.primal.net", ignoreCase = true)
                    ) {
                        "Primal Public Relay"
                    } else {
                        base
                    }
                }
            val cleanedDesc = if (srv.description.contains("gratuit", ignoreCase = true)) {
                "Serveur relais Nostr pour synchroniser tes messages et photos."
            } else {
                srv.description
            }
            if (cleanedName != srv.name || cleanedDesc != srv.description) {
                serverDao.upsertServer(srv.copy(name = cleanedName, description = cleanedDesc))
            }
        }

        val existingUrls = existing.map { normalizeRelayUrlKey(it.url) }.toMutableSet()
        val defaults = listOf(
            ServerEntity(
                id = "default_nos_lol",
                type = ServerType.NOSTR,
                url = "wss://nos.lol",
                name = "nos.lol",
                description = "Serveur relais Nostr pour synchroniser tes messages et photos.",
                enabled = true,
                status = ServerStatus.IDLE,
                addedAt = now
            ),
            ServerEntity(
                id = "default_damus_io",
                type = ServerType.NOSTR,
                url = "wss://relay.damus.io",
                name = "relay.damus.io",
                description = "Serveur relais Nostr pour synchroniser tes messages et photos.",
                enabled = true,
                status = ServerStatus.IDLE,
                addedAt = now + 1
            ),
            ServerEntity(
                id = "default_primal_net",
                type = ServerType.NOSTR,
                url = "wss://relay.primal.net",
                name = "Primal Public Relay",
                description = "Serveur relais Nostr pour synchroniser tes messages et photos.",
                enabled = true,
                status = ServerStatus.IDLE,
                addedAt = now + 2
            )
        )
        for (def in defaults) {
            val key = normalizeRelayUrlKey(def.url)
            if (key !in existingUrls) {
                serverDao.upsertServer(def)
                existingUrls.add(key)
            }
        }

        identityStore.markDefaultServersSeeded()
        identityStore.markThreeDefaultRelaysV2Migrated(dbName)
    }

    suspend fun deleteServer(server: ServerEntity) {
        feedDao.deletePostsByServer(server.url)
        serverDao.deleteServer(server.id)
    }

    /**
     * Serializes account profile, settings, friends (including nicknames, block state, permissions),
     * and groups into a compact JSON vault for NIP-44 encrypted cross-device backup/restore.
     */
    suspend fun buildEncryptedVaultPayloadJson(): String = withContext(Dispatchers.IO) {
        val me = getOrCreateIdentity()
        val allPeers = peerDao.getAllPeersOnce()
        val friends = allPeers.filter { !it.isGroup }
        val groups = allPeers.filter { it.isGroup }

        val myAvatarB64 = getMyCompactAvatarBytes()
            ?.takeIf { it.size <= 10_000 }
            ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
            ?: ""

        val groupAvatars = groups.associate { g ->
            g.peerId to runBlockingOrNullAvatar(g.avatarPath)
        }

        fun buildJson(includeAvatars: Boolean): String {
            val root = JSONObject()
            root.put("v", 1)
            root.put("ts", System.currentTimeMillis() / 1000L)

            val prof = JSONObject().apply {
                put("displayName", me.displayName)
                put("handle", me.handle)
                put("useHandle", me.useHandle)
                put("publicDirectoryEnabled", me.publicDirectoryEnabled)
                if (includeAvatars && myAvatarB64.isNotBlank()) put("avatarB64", myAvatarB64)
            }
            root.put("profile", prof)

            val settings = JSONObject().apply {
                put("notificationsEnabled", me.notificationsEnabled)
                put("notifyDirectChats", me.notifyDirectChats)
                put("notifyGroupChats", me.notifyGroupChats)
                put("notifyFriendPhotos", me.notifyFriendPhotos)
                put("notifyFriendRequests", me.notifyFriendRequests)
                put("groupAutoAddPolicy", me.groupAutoAddPolicy)
                put("autoDeleteHours", me.autoDeleteHours)
                put("shareActivityStatus", me.shareActivityStatus)
                put("showStreaksAndScore", me.showStreaksAndScore)
                put("shareLocation", me.shareLocation)
                put("sharePreciseLocation", me.sharePreciseLocation)
                put("showMapFeature", me.showMapFeature)
                put("enableExternalFilters", me.enableExternalFilters)
            }
            root.put("settings", settings)

            val peersArr = JSONArray()
            for (p in friends) {
                peersArr.put(JSONObject().apply {
                    put("peerId", p.peerId)
                    put("displayName", p.displayName)
                    put("nostrPubHex", p.nostrPubHex ?: "")
                    put("publicKeyBase64", p.publicKeyBase64)
                    put("handle", p.handle)
                    put("protocol", p.protocol)
                    put("isApproved", p.isApproved)
                    put("allowPhotos", p.allowPhotos)
                    put("isBlocked", p.isBlocked)
                    put("allowGroupAutoAdd", p.allowGroupAutoAdd)
                    put("hasCustomNickname", p.hasCustomNickname)
                    put("streakCount", p.streakCount)
                    put("lastMySnapDay", p.lastMySnapDay)
                    put("lastPeerSnapDay", p.lastPeerSnapDay)
                    put("streakUpdatedDay", p.streakUpdatedDay)
                })
            }
            root.put("peers", peersArr)

            val groupsArr = JSONArray()
            for (g in groups) {
                val gAvB64 = if (includeAvatars) groupAvatars[g.peerId].orEmpty() else ""
                groupsArr.put(JSONObject().apply {
                    put("peerId", g.peerId)
                    put("displayName", g.displayName)
                    put("members", JSONArray(extractGroupMemberHexes(g)))
                    if (gAvB64.isNotBlank()) put("avatarB64", gAvB64)
                })
            }
            root.put("groups", groupsArr)
            return root.toString()
        }

        val full = buildJson(includeAvatars = true)
        if (full.toByteArray(StandardCharsets.UTF_8).size <= 48_000) full else buildJson(includeAvatars = false)
    }

    private suspend fun runBlockingOrNullAvatar(path: String?): String {
        val bytes = getCompactAvatarBytesForPath(path) ?: return ""
        return if (bytes.size <= 6_000) Base64.encodeToString(bytes, Base64.NO_WRAP) else ""
    }

    suspend fun applyEncryptedVaultPayloadJson(rawJson: String, eventCreatedAtSec: Long): Boolean =
        withContext(Dispatchers.IO) {
            val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return@withContext false
            val me = getOrCreateIdentity()
            val prof = root.optJSONObject("profile")
            val settings = root.optJSONObject("settings")

            var restoredAvatarPath: String? = null
            val avB64 = prof?.optString("avatarB64", "").orEmpty()
            if (avB64.isNotBlank() && me.avatarPath.isNullOrBlank()) {
                val bytes = runCatching { Base64.decode(avB64, Base64.DEFAULT) }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    restoredAvatarPath = saveMediaBytes(bytes, "avatar_me_restored")
                }
            }

            identityStore.applyRestoredVaultIdentitySettings(
                displayName = prof?.optString("displayName", "")?.takeIf { it.isNotBlank() },
                handle = prof?.optString("handle", ""),
                useHandle = if (prof?.has("useHandle") == true) prof.optBoolean("useHandle", true) else null,
                publicDirectoryEnabled = if (prof?.has("publicDirectoryEnabled") == true) prof.optBoolean("publicDirectoryEnabled", true) else null,
                avatarPath = restoredAvatarPath,
                notificationsEnabled = if (settings?.has("notificationsEnabled") == true) settings.optBoolean("notificationsEnabled", true) else null,
                notifyDirectChats = if (settings?.has("notifyDirectChats") == true) settings.optBoolean("notifyDirectChats", true) else null,
                notifyGroupChats = if (settings?.has("notifyGroupChats") == true) settings.optBoolean("notifyGroupChats", true) else null,
                notifyFriendPhotos = if (settings?.has("notifyFriendPhotos") == true) settings.optBoolean("notifyFriendPhotos", true) else null,
                notifyFriendRequests = if (settings?.has("notifyFriendRequests") == true) settings.optBoolean("notifyFriendRequests", true) else null,
                groupAutoAddPolicy = settings?.optString("groupAutoAddPolicy", "")?.takeIf { it.isNotBlank() },
                autoDeleteHours = if (settings?.has("autoDeleteHours") == true) settings.optInt("autoDeleteHours", 0) else null,
                shareActivityStatus = if (settings?.has("shareActivityStatus") == true) settings.optBoolean("shareActivityStatus", false) else null,
                showStreaksAndScore = if (settings?.has("showStreaksAndScore") == true) settings.optBoolean("showStreaksAndScore", true) else null,
                shareLocation = if (settings?.has("shareLocation") == true) settings.optBoolean("shareLocation", false) else null,
                sharePreciseLocation = if (settings?.has("sharePreciseLocation") == true) settings.optBoolean("sharePreciseLocation", false) else null,
                showMapFeature = if (settings?.has("showMapFeature") == true) settings.optBoolean("showMapFeature", true) else null,
                enableExternalFilters = if (settings?.has("enableExternalFilters") == true) settings.optBoolean("enableExternalFilters", true) else null,
                vaultTsSeconds = eventCreatedAtSec
            )

            val peersArr = root.optJSONArray("peers") ?: JSONArray()
            for (i in 0 until peersArr.length()) {
                val pObj = peersArr.optJSONObject(i) ?: continue
                val pubHex = pObj.optString("nostrPubHex", "").trim().lowercase()
                val rawPeerId = pObj.optString("peerId", "").trim()
                if (pubHex.isBlank() && rawPeerId.isBlank()) continue
                val existing = (if (pubHex.isNotBlank()) peerDao.getPeerByNostrPubHex(pubHex) else null)
                    ?: (if (rawPeerId.isNotBlank()) peerDao.getPeerById(rawPeerId) else null)
                val targetId = existing?.peerId ?: rawPeerId.ifBlank { "nostr_${pubHex.take(16)}" }
                val peer = PeerEntity(
                    peerId = targetId,
                    displayName = pObj.optString("displayName", existing?.displayName ?: "Ami"),
                    publicKeyBase64 = pObj.optString("publicKeyBase64", existing?.publicKeyBase64 ?: ""),
                    lastHost = existing?.lastHost ?: "Serveur privé",
                    lastPort = existing?.lastPort ?: 443,
                    isOnline = existing?.isOnline ?: false,
                    lastSeenAt = existing?.lastSeenAt ?: 0L,
                    lastFeedSyncAt = existing?.lastFeedSyncAt ?: 0L,
                    addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                    unreadCount = existing?.unreadCount ?: 0,
                    protocol = pObj.optString("protocol", existing?.protocol ?: PeerProtocol.NOSTR),
                    nostrPubHex = pubHex.ifBlank { existing?.nostrPubHex },
                    isApproved = pObj.optBoolean("isApproved", existing?.isApproved ?: true),
                    handle = pObj.optString("handle", existing?.handle ?: ""),
                    avatarPath = existing?.avatarPath,
                    allowPhotos = pObj.optBoolean("allowPhotos", existing?.allowPhotos ?: true),
                    streakCount = maxOf(existing?.streakCount ?: 0, pObj.optInt("streakCount", 0)),
                    lastMySnapDay = maxOf(existing?.lastMySnapDay ?: 0L, pObj.optLong("lastMySnapDay", 0L)),
                    lastPeerSnapDay = maxOf(existing?.lastPeerSnapDay ?: 0L, pObj.optLong("lastPeerSnapDay", 0L)),
                    streakUpdatedDay = maxOf(existing?.streakUpdatedDay ?: 0L, pObj.optLong("streakUpdatedDay", 0L)),
                    isGroup = false,
                    hasCustomNickname = pObj.optBoolean("hasCustomNickname", existing?.hasCustomNickname ?: false),
                    isBlocked = pObj.optBoolean("isBlocked", existing?.isBlocked ?: false),
                    allowGroupAutoAdd = pObj.optBoolean("allowGroupAutoAdd", existing?.allowGroupAutoAdd ?: true)
                )
                peerDao.upsertPeer(peer)
            }

            val groupsArr = root.optJSONArray("groups") ?: JSONArray()
            for (i in 0 until groupsArr.length()) {
                val gObj = groupsArr.optJSONObject(i) ?: continue
                val gId = gObj.optString("peerId", "").trim()
                if (gId.isBlank()) continue
                val gName = gObj.optString("displayName", "Groupe")
                val mArr = gObj.optJSONArray("members") ?: JSONArray()
                val hexes = buildList {
                    for (m in 0 until mArr.length()) {
                        val h = mArr.optString(m).trim().lowercase()
                        if (h.isNotBlank()) add(h)
                    }
                }
                val gAvB64 = gObj.optString("avatarB64", "")
                val gAvBytes = if (gAvB64.isNotBlank()) runCatching { Base64.decode(gAvB64, Base64.DEFAULT) }.getOrNull() else null
                ensureIncomingGroupExists(
                    groupId = gId,
                    groupName = gName,
                    memberHexes = hexes,
                    avatarBytes = gAvBytes
                )
            }
            true
        }

    private fun scaleSquareAvatar(source: Bitmap, sizePx: Int): Bitmap {
        val minSide = minOf(source.width, source.height).coerceAtLeast(1)
        val xOffset = (source.width - minSide) / 2
        val yOffset = (source.height - minSide) / 2
        val cropped = Bitmap.createBitmap(source, xOffset, yOffset, minSide, minSide)
        return Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true).also {
            if (cropped != source) cropped.recycle()
        }
    }

    companion object {
        const val LOCATION_TTL_MS: Long = 24L * 60L * 60L * 1000L

        fun epochDayLocal(timestampMillis: Long): Long {
            val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
            val year = cal.get(Calendar.YEAR)
            val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
            return (year.toLong() * 366L) + dayOfYear.toLong()
        }

        private fun extractJsonStringArrayField(json: String, key: String): List<String> {
            val keyIdx = json.indexOf("\"$key\"")
            if (keyIdx < 0) return emptyList()
            val openIdx = json.indexOf('[', keyIdx)
            val closeIdx = json.indexOf(']', openIdx.coerceAtLeast(0))
            if (openIdx < 0 || closeIdx <= openIdx) return emptyList()
            return json.substring(openIdx + 1, closeIdx)
                .split(",")
                .mapNotNull { token ->
                    val trimmed = token.trim()
                    if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
                        trimmed.substring(1, trimmed.length - 1).trim().takeIf { it.isNotBlank() }
                    } else null
                }
        }

        fun extractGroupMemberPeerIdsStatic(group: PeerEntity): List<String> {
            if (!group.isGroup || group.groupMembersJson.isBlank()) return emptyList()
            return runCatching {
                val obj = JSONObject(group.groupMembersJson)
                val arr = obj.optJSONArray("peerIds") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotBlank()) add(v)
                    }
                }
            }.getOrElse { extractJsonStringArrayField(group.groupMembersJson, "peerIds") }
        }

        fun extractGroupMemberHexesStatic(group: PeerEntity): List<String> {
            if (!group.isGroup || group.groupMembersJson.isBlank()) return emptyList()
            return runCatching {
                val obj = JSONObject(group.groupMembersJson)
                val arr = obj.optJSONArray("hexes") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim().lowercase()
                        if (v.isNotBlank()) add(v)
                    }
                }
            }.getOrElse {
                extractJsonStringArrayField(group.groupMembersJson, "hexes")
                    .map { it.lowercase() }
            }
        }

        fun isPostAudienceMatchForPeer(
            audiencePeerId: String?,
            targetPeerId: String,
            targetNostrPubHex: String?,
            groupsById: Map<String, PeerEntity>
        ): Boolean {
            if (audiencePeerId.isNullOrBlank()) return true
            val tokens = audiencePeerId.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (tokens.isEmpty()) return true
            if (targetPeerId in tokens) return true
            val cleanHex = targetNostrPubHex?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
            if (cleanHex != null && tokens.any { it.equals(cleanHex, ignoreCase = true) }) return true
            return tokens.any { token ->
                val group = groupsById[token]
                if (group != null && group.isGroup && group.isApproved && !group.isBlocked) {
                    targetPeerId in extractGroupMemberPeerIdsStatic(group) ||
                        (cleanHex != null && cleanHex in extractGroupMemberHexesStatic(group))
                } else {
                    false
                }
            }
        }
    }
}
