package fr.galaxie.quarrel.ui

import android.app.Application
import android.graphics.Bitmap
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.galaxie.quarrel.calls.CallManager
import fr.galaxie.quarrel.calls.CallUiState
import fr.galaxie.quarrel.camera.PhotoFilter
import fr.galaxie.quarrel.camera.PhotoProcessor
import fr.galaxie.quarrel.crypto.HandleCodec
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.data.identity.BiometricLockHelper
import fr.galaxie.quarrel.data.identity.IdentityStore
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.identity.SavedAccountSummary
import fr.galaxie.quarrel.data.local.ActivityType
import fr.galaxie.quarrel.data.local.ChatMessageEntity
import fr.galaxie.quarrel.data.local.FeedPostEntity
import fr.galaxie.quarrel.data.local.NexoDatabase
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.PeerProtocol
import fr.galaxie.quarrel.data.local.PostCommentEntity
import fr.galaxie.quarrel.data.local.PostSourceType
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.data.local.ServerType
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.federation.AudioPlaybackDetector
import fr.galaxie.quarrel.federation.DiscordClient
import fr.galaxie.quarrel.federation.FederationManager
import fr.galaxie.quarrel.federation.FederationSyncState
import fr.galaxie.quarrel.federation.NostrDirectoryProfile
import fr.galaxie.quarrel.notifications.NexoNotificationHelper
import fr.galaxie.quarrel.notifications.NexoNotificationListenerService
import fr.galaxie.quarrel.p2p.InviteLinkCodec
import fr.galaxie.quarrel.p2p.P2pEngine
import fr.galaxie.quarrel.p2p.P2pStatus
import fr.galaxie.quarrel.p2p.PeerInvitePayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class HandleSearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val results: List<NostrDirectoryProfile> = emptyList(),
    val errorMessage: String? = null,
    val hasSearched: Boolean = false
)

data class PendingChatReply(
    val peerId: String,
    val replyToId: String? = null,
    val previewText: String = "",
    val imagePath: String? = null
)

data class DiscordSyncUiState(
    val isSyncing: Boolean = false,
    val isSyncedWithLanyard: Boolean = false,
    val needsLanyardJoin: Boolean = false,
    val statusMessage: String? = null
)

class NexoViewModel(application: Application) : AndroidViewModel(application) {
    private val database = NexoDatabase.getInstance(application)
    private val identityStore = IdentityStore(application)
    private val repository = NexoRepository(application, database, identityStore)
    private val p2pEngine = P2pEngine(application, repository)
    private val federationManager = FederationManager(repository)
    private val callManager = CallManager(application, repository, federationManager, p2pEngine)

    val callState: StateFlow<CallUiState> = callManager.state

    val identity: StateFlow<LocalIdentity?> = repository.identityFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val savedAccounts: StateFlow<List<SavedAccountSummary>> = repository.savedAccountsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val canCancelAddAccount: StateFlow<Boolean> = repository.canCancelAddAccountFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val peers: StateFlow<List<PeerEntity>> = repository.approvedPeersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val isPeersLoaded: StateFlow<Boolean> = repository.approvedPeersFlow
        .map { true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val pendingServerPeers: StateFlow<List<PeerEntity>> = repository.pendingPeersFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val blockedPeers: StateFlow<List<PeerEntity>> = repository.blockedPeersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val servers: StateFlow<List<ServerEntity>> = repository.serversFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val feedPosts: StateFlow<List<FeedPostEntity>> = repository.identityFlow
        .filterNotNull()
        .flatMapLatest { me ->
            repository.observeApprovedFriendsFeed(me.peerId, me.nostrPublicKeyHex)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val isFeedLoaded: StateFlow<Boolean> = repository.identityFlow
        .filterNotNull()
        .flatMapLatest { me ->
            repository.observeApprovedFriendsFeed(me.peerId, me.nostrPublicKeyHex).map { true }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val feedComments: StateFlow<Map<String, List<PostCommentEntity>>> = repository.allFeedCommentsFlow
        .map { comments -> comments.groupBy { it.postId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val latestMessages: StateFlow<List<ChatMessageEntity>> = repository.latestMessagesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val isMessagesLoaded: StateFlow<Boolean> = repository.latestMessagesFlow
        .map { true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val pendingOutboxCount: StateFlow<Int> = repository.pendingOutboxCountFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val p2pStatus: StateFlow<P2pStatus> = p2pEngine.status
    val federationSyncState: StateFlow<FederationSyncState> = federationManager.syncState

    private val _isAppForeground = MutableStateFlow(false)
    private val _isMediaPlaying = MutableStateFlow(false)

    val isSelfOnline: StateFlow<Boolean> = combine(
        identity,
        _isAppForeground
    ) { me, fg ->
        fg && (me?.isOnboarded == true)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _discordSyncState = MutableStateFlow(DiscordSyncUiState())
    val discordSyncState: StateFlow<DiscordSyncUiState> = _discordSyncState.asStateFlow()

    private val _handleSearchState = MutableStateFlow(HandleSearchUiState())
    val handleSearchState: StateFlow<HandleSearchUiState> = _handleSearchState.asStateFlow()

    private val _pendingChatReply = MutableStateFlow<PendingChatReply?>(null)
    val pendingChatReply: StateFlow<PendingChatReply?> = _pendingChatReply.asStateFlow()

    private var serverPollJob: Job? = null
    private var handleSearchJob: Job? = null
    private var discordOAuthJob: Job? = null
    private var pendingDiscordVerifier: String = ""
    private var pendingDiscordState: String = ""
    private var lastActivityFromDiscord: Boolean = false
    private var lastActivityFromAutoAudio: Boolean = false
    private var lastAutoDetectedDetail: String = ""
    private var lastObservedPeerId: String? = null
    private var lastPresenceBroadcastAtMs: Long = 0L
    private var lastPresenceSignature: String = ""

    init {
        NexoNotificationHelper.ensureChannels(application)
        federationManager.onCallPacketReceived = { senderPubHex, json ->
            callManager.onRemoteCallPacketFromNostr(senderPubHex, json)
        }
        p2pEngine.onCallPacketReceived = { senderPeerId, json ->
            callManager.onRemoteCallPacketFromP2p(senderPeerId, json)
        }
        viewModelScope.launch {
            repository.getOrCreateIdentity()
            repository.ensureShareActivityDefaultMigrated()
            repository.ensureDefaultFreeEncryptedServersSeeded()
            repository.pruneExpiredMessages()
            repository.pruneExpiredLocations()
        }
        viewModelScope.launch {
            NexoNotificationListenerService.mediaUpdateEvents
                .collectLatest { tick ->
                    if (tick == 0L) return@collectLatest
                    delay(350L)
                    if (identity.value?.autoDetectAudioActivity == true) {
                        refreshDiscordAndAudioActivity()
                    }
                }
        }
        viewModelScope.launch {
            isSelfOnline
                .collectLatest { onlineNow ->
                    val me = repository.getOrCreateIdentity()
                    if (me.isOnboarded && (onlineNow || lastPresenceBroadcastAtMs > 0L)) {
                        broadcastCurrentPresence(
                            type = me.activityType,
                            detail = me.activityDetail,
                            isOnline = onlineNow,
                            force = true
                        )
                    }
                }
        }
        viewModelScope.launch {
            combine(
                repository.identityFlow.map { it?.isOnboarded == true }.distinctUntilChanged(),
                repository.serversFlow
                    .map { list ->
                        list.filter { it.enabled && it.type == ServerType.NOSTR }.map { it.url }.sorted()
                    }
                    .distinctUntilChanged()
            ) { onboarded, relayUrls ->
                onboarded && relayUrls.isNotEmpty()
            }.collectLatest { shouldListen ->
                if (shouldListen) {
                    federationManager.startLiveListening()
                } else {
                    federationManager.stopLiveListening()
                }
            }
        }
        viewModelScope.launch {
            repository.identityFlow
                .filterNotNull()
                .map { it.peerId to it.dbName }
                .distinctUntilChanged()
                .collectLatest { (peerId, _) ->
                    val switched = lastObservedPeerId != null && lastObservedPeerId != peerId
                    lastObservedPeerId = peerId
                    if (switched) {
                        repository.ensureDefaultFreeEncryptedServersSeeded()
                        repository.pruneExpiredMessages()
                        repository.pruneExpiredLocations()
                        p2pEngine.stop()
                        p2pEngine.start()
                        federationManager.startLiveListening()
                        federationManager.syncAllServers()
                    }
                }
        }
        viewModelScope.launch {
            repository.authorCommentCountEvents.collect { (postId, count) ->
                val post = repository.getPostById(postId) ?: return@collect
                val ctrlPayload = JSONObject().apply {
                    put("ctrl", "comment_count_post")
                    put("targetId", postId)
                    put("count", count.coerceAtLeast(0))
                }
                for (peer in resolveP2pTargetsForFeedAction(post)) {
                    p2pEngine.sendControlPacketToPeer(peer.peerId, ctrlPayload, queueIfOffline = true)
                }
                federationManager.broadcastCommentCountToServers(post, count)
            }
        }
        viewModelScope.launch {
            repository.autoReadReceiptEvents.collect { (peer, upToTs) ->
                sendReadReceipt(peer.peerId, upToTs)
            }
        }
    }

    fun onAppForeground() {
        _isAppForeground.value = true
        startP2p()
        viewModelScope.launch {
            val me = repository.getOrCreateIdentity()
            if (me.isOnboarded) {
                if (repository.pruneExpiredLocations()) {
                    broadcastClearedLocation()
                }
                federationManager.startLiveListening()
            }
        }
    }

    fun onAppBackground() {
        _isAppForeground.value = false
        _isMediaPlaying.value = false
        viewModelScope.launch {
            val me = repository.getOrCreateIdentity()
            if (me.isOnboarded) {
                broadcastCurrentPresence(
                    type = me.activityType,
                    detail = me.activityDetail,
                    isOnline = false,
                    force = true
                )
            }
            stopP2p()
        }
    }

    fun startP2p() {
        p2pEngine.start()
        serverPollJob?.cancel()
        serverPollJob = viewModelScope.launch {
            while (isActive) {
                if (identity.value?.isOnboarded == true) {
                    repository.pruneExpiredMessages()
                    if (repository.pruneExpiredLocations()) {
                        broadcastClearedLocation()
                    }
                    refreshDiscordAndAudioActivity()
                    federationManager.syncAllServers()
                }
                delay(18_000L)
            }
        }
    }

    fun stopP2p() {
        serverPollJob?.cancel()
        serverPollJob = null
        p2pEngine.stop()
    }

    fun syncNow() {
        p2pEngine.triggerSyncNow()
        viewModelScope.launch {
            repository.pruneExpiredMessages()
            if (repository.pruneExpiredLocations()) {
                broadcastClearedLocation()
            }
            federationManager.startLiveListening()
            federationManager.syncAllServers(forceAllRelays = true)
        }
    }

    fun clearFeedback() {
        _feedbackMessage.value = null
    }

    fun setActiveChatPeer(peerId: String?) {
        repository.activeChatPeerId = peerId
    }

    fun showFeedback(msg: String) {
        _feedbackMessage.value = msg
    }

    // --- Onboarding & Account Lifecycle ---
    fun checkHandleAvailability(rawHandle: String, onResult: (Result<String>) -> Unit) {
        viewModelScope.launch {
            val res = federationManager.checkHandleAvailability(rawHandle)
            onResult(res)
        }
    }

    fun saveDraftDisplayName(name: String, handle: String? = null) {
        val cleaned = name.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            repository.updateDisplayName(cleaned)
            val normHandle = handle?.let { HandleCodec.normalizeHandle(it) }
                ?: HandleCodec.defaultHandleFromDisplayName(cleaned)
            if (normHandle.isNotBlank()) {
                repository.updateHandle(normHandle)
            }
        }
    }

    fun completeAccountCreation(
        displayName: String,
        optionalHandle: String? = null,
        useHandle: Boolean = true
    ) {
        viewModelScope.launch {
            if (displayName.isNotBlank()) {
                repository.updateDisplayName(displayName.trim())
            }
            repository.setUseHandle(useHandle)
            if (useHandle) {
                val desiredHandle = optionalHandle?.takeIf { it.isNotBlank() }
                    ?: displayName.takeIf { it.isNotBlank() }
                if (desiredHandle != null) {
                    val availability = federationManager.checkHandleAvailability(desiredHandle)
                    if (availability.isSuccess) {
                        repository.updateHandle(availability.getOrThrow())
                    } else {
                        val me = repository.getOrCreateIdentity()
                        val fallback = HandleCodec.defaultHandleFromDisplayName(displayName, me.peerId)
                        repository.updateHandle(fallback)
                    }
                }
            }
            repository.setOnboarded(true)
            if (useHandle) {
                federationManager.publishMyHandleToServers(force = true)
            }
            broadcastMyProfileToPeers()
            federationManager.publishCloudVault()
            federationManager.startLiveListening()
            federationManager.syncAllServers()
            _feedbackMessage.value = "Compte créé et connecté !"
        }
    }

    fun reconnectWithPrivateKey(
        rawKeyOrFileContent: String,
        optionalDisplayName: String?,
        optionalHandle: String? = null,
        useHandle: Boolean = true,
        onResult: (Result<Unit>) -> Unit = {}
    ) {
        viewModelScope.launch {
            val res = repository.importNostrPrivateKey(
                raw = rawKeyOrFileContent,
                newDisplayName = optionalDisplayName,
                newHandle = if (useHandle) optionalHandle else null
            )
            res.onSuccess { updated ->
                if (!useHandle) {
                    repository.setUseHandle(false)
                }
                repository.setOnboarded(true)
                federationManager.syncCloudVault()
                val refreshed = repository.getOrCreateIdentity()
                if (refreshed.useHandle && refreshed.publicDirectoryEnabled) {
                    federationManager.publishMyHandleToServers(force = true)
                } else if (!refreshed.useHandle) {
                    federationManager.removeMyHandleFromPublicDirectory()
                }
                broadcastMyProfileToPeers()
                federationManager.startLiveListening()
                federationManager.syncAllServers()
                val afterSync = repository.getOrCreateIdentity()
                val suffix = if (afterSync.displayHandle.isNotBlank()) " (${afterSync.displayHandle})" else ""
                _feedbackMessage.value = "Reconnecté : ${afterSync.displayName}$suffix"
                onResult(Result.success(Unit))
            }.onFailure { err ->
                _feedbackMessage.value = err.message ?: "Code secret invalide"
                onResult(Result.failure(err))
            }
        }
    }

    fun switchAccount(accountId: String) {
        viewModelScope.launch {
            val ok = repository.switchToAccount(accountId)
            if (ok) {
                val active = repository.getOrCreateIdentity()
                _feedbackMessage.value = "Compte actif : ${active.displayName}"
            }
        }
    }

    fun startAddNewAccount() {
        viewModelScope.launch {
            repository.startAddNewAccountFlow()
        }
    }

    fun cancelAddNewAccount() {
        viewModelScope.launch {
            repository.cancelAddNewAccountFlow()
        }
    }

    fun removeSavedAccount(accountId: String) {
        viewModelScope.launch {
            repository.removeSavedAccount(accountId)
            _feedbackMessage.value = "Compte retiré de l'appareil"
        }
    }

    fun logoutToWelcome() {
        viewModelScope.launch {
            repository.logoutToWelcome()
            _feedbackMessage.value = "Déconnecté. Connectez-vous ou créez un nouveau compte."
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNotificationsEnabled(enabled)
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (enabled) {
                "Notifications activées"
            } else {
                "Notifications désactivées"
            }
        }
    }

    fun setNotifyDirectChats(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNotifyDirectChats(enabled)
            federationManager.publishCloudVault()
        }
    }

    fun setNotifyGroupChats(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNotifyGroupChats(enabled)
            federationManager.publishCloudVault()
        }
    }

    fun setNotifyFriendPhotos(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNotifyFriendPhotos(enabled)
            federationManager.publishCloudVault()
        }
    }

    fun setNotifyFriendRequests(enabled: Boolean) {
        viewModelScope.launch {
            repository.setNotifyFriendRequests(enabled)
            federationManager.publishCloudVault()
        }
    }

    fun setGroupAutoAddPolicy(policy: String) {
        viewModelScope.launch {
            repository.setGroupAutoAddPolicy(policy)
            federationManager.publishCloudVault()
            val label = when (policy) {
                fr.galaxie.quarrel.data.local.GroupAutoAddPolicy.NOBODY -> "Personne"
                fr.galaxie.quarrel.data.local.GroupAutoAddPolicy.EVERYONE -> "Tout le monde"
                else -> "Amis uniquement"
            }
            _feedbackMessage.value = "Ajout automatique aux groupes : $label"
        }
    }

    fun setAutoDeleteHours(hours: Int) {
        viewModelScope.launch {
            repository.setAutoDeleteHours(hours)
            val deleted = repository.pruneExpiredMessages()
            federationManager.publishCloudVault()
            val label = formatAutoDeleteDuration(hours)
            _feedbackMessage.value = if (hours <= 0) {
                "Suppression automatique désactivée"
            } else if (deleted > 0) {
                "Suppression auto : $label ($deleted ancien(s) supprimé(s))"
            } else {
                "Suppression auto activée : $label"
            }
        }
    }

    fun setUseHandle(enabled: Boolean) {
        viewModelScope.launch {
            repository.setUseHandle(enabled)
            if (!enabled) {
                federationManager.removeMyHandleFromPublicDirectory()
                broadcastMyProfileToPeers()
                federationManager.publishCloudVault()
                _feedbackMessage.value = "Nom d’utilisateur désactivé et libéré"
            } else {
                val me = repository.getOrCreateIdentity()
                val availability = if (me.normalizedHandle.isNotBlank()) {
                    federationManager.checkHandleAvailability(me.normalizedHandle)
                } else {
                    Result.failure(IllegalStateException("Nom d'utilisateur vide"))
                }
                if (availability.isFailure) {
                    val fallback = HandleCodec.defaultHandleFromDisplayName(me.displayName, me.peerId)
                    repository.updateHandle(fallback)
                }
                val refreshed = repository.getOrCreateIdentity()
                federationManager.publishMyHandleToServers(force = true)
                broadcastMyProfileToPeers()
                federationManager.publishCloudVault()
                _feedbackMessage.value = "Nom d’utilisateur activé (${refreshed.normalizedHandle}) — profil trouvable"
            }
        }
    }

    fun observeMessagesForPeer(peerId: String): Flow<List<ChatMessageEntity>> =
        repository.observeMessagesForPeer(peerId)

    fun observePeer(peerId: String): Flow<PeerEntity?> =
        repository.observePeer(peerId)

    fun clearUnread(peerId: String) {
        viewModelScope.launch {
            val readUpToTs = repository.clearUnread(peerId)
            if (readUpToTs != null && readUpToTs > 0L) {
                sendReadReceipt(peerId, readUpToTs)
            }
        }
    }

    private suspend fun sendReadReceipt(peerId: String, readUpToTs: Long) {
        if (readUpToTs <= 0L) return
        val peer = repository.getPeerById(peerId) ?: return
        if (!peer.isGroup && peer.isApproved && !peer.isBlocked) {
            if (!peer.nostrPubHex.isNullOrBlank()) {
                federationManager.sendEncryptedControlToPeerOrGroup(
                    peer,
                    JSONObject().apply {
                        put("nx", "read")
                        put("upToTs", readUpToTs)
                    }
                )
            } else if (peer.publicKeyBase64.isNotBlank()) {
                p2pEngine.sendControlPacketToPeer(
                    peerId,
                    JSONObject().apply {
                        put("ctrl", "read")
                        put("upToTs", readUpToTs)
                    }
                )
            }
        }
    }

    fun updateDisplayName(name: String) {
        viewModelScope.launch {
            repository.updateDisplayName(name)
            federationManager.publishMyHandleToServers(force = true)
            broadcastMyProfileToPeers()
            federationManager.publishCloudVault()
            _feedbackMessage.value = "Pseudo mis à jour : ${name.trim()}"
        }
    }

    fun updateHandle(rawHandle: String, onResult: (Result<String>) -> Unit = {}) {
        viewModelScope.launch {
            val availability = federationManager.checkHandleAvailability(rawHandle)
            availability.onFailure { err ->
                _feedbackMessage.value = err.message ?: "Ce nom d'utilisateur est déjà pris."
                onResult(Result.failure(err))
            }.onSuccess { uniqueNorm ->
                // Clear current directory entry first so relays stop serving old handle immediately, then publish new one
                federationManager.removeMyHandleFromPublicDirectory()
                repository.updateHandle(uniqueNorm)
                val publishedCount = federationManager.publishMyHandleToServers(force = true)
                broadcastMyProfileToPeers()
                federationManager.publishCloudVault()
                _feedbackMessage.value = if (publishedCount > 0) {
                    "Nom d'utilisateur \"$uniqueNorm\" enregistré et ancien libéré !"
                } else {
                    "Nom d'utilisateur enregistré : $uniqueNorm"
                }
                onResult(Result.success(uniqueNorm))
            }
        }
    }

    // --- Profile Photo, Activity Status, Location & Feature Toggles ---
    fun saveMyProfilePhoto(bitmap: Bitmap) {
        viewModelScope.launch {
            repository.saveMyProfilePhoto(bitmap)
            broadcastMyProfileToPeers()
            federationManager.publishMyHandleToServers(force = true)
            federationManager.publishCloudVault()
            _feedbackMessage.value = "Photo de profil mise à jour !"
        }
    }

    private suspend fun broadcastMyProfileToPeers() {
        val me = repository.getOrCreateIdentity()
        if (!me.isOnboarded) return
        federationManager.broadcastMyProfileToApprovedPeers()
        val compactBytes = repository.getMyCompactAvatarBytes()
        val avB64 = compactBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) } ?: ""
        broadcastP2pControl(
            JSONObject().apply {
                put("ctrl", "profile")
                put("name", me.displayName)
                put("handle", if (me.useHandle) me.normalizedHandle else "")
                if (avB64.isNotBlank()) {
                    put("avatar", avB64)
                }
                put("ts", System.currentTimeMillis())
            }
        )
    }

    private suspend fun broadcastClearedLocation() {
        federationManager.broadcastLocationToApprovedPeers(null, null, "")
        broadcastP2pControl(
            JSONObject().apply {
                put("ctrl", "location")
                put("label", "")
                put("ts", System.currentTimeMillis())
            }
        )
    }

    fun markFeedSeenUpTo(timestampMillis: Long) {
        if (timestampMillis <= 0L) return
        viewModelScope.launch {
            repository.setLastSeenFeedTimestamp(timestampMillis)
        }
    }

    fun setActivityStatus(type: String, detail: String) {
        viewModelScope.launch {
            if (type.isNotBlank() && !repository.getOrCreateIdentity().shareActivityStatus) {
                repository.setShareActivityStatus(true)
            }
            lastActivityFromDiscord = false
            lastActivityFromAutoAudio = false
            lastAutoDetectedDetail = ""
            val src = if (type.isBlank()) "" else "manual"
            repository.setActivityStatus(type, detail, source = src)
            broadcastCurrentPresence(type, detail, force = true)
            _feedbackMessage.value = if (type.isBlank()) {
                "Statut d’activité effacé"
            } else {
                "Statut d’activité mis à jour"
            }
        }
    }

    fun setRichActivityStatus(
        type: String,
        appName: String,
        details: String,
        state: String,
        withTimer: Boolean
    ) {
        val encoded = if (type.isBlank()) {
            ""
        } else {
            ActivityType.encodeRichDetail(
                appName = appName,
                details = details,
                state = state,
                startedAt = if (withTimer) System.currentTimeMillis() else 0L
            )
        }
        setActivityStatus(type, encoded)
    }

    private suspend fun broadcastCurrentPresence(
        type: String,
        detail: String,
        isOnline: Boolean = isSelfOnline.value,
        force: Boolean = false,
        explicitShareActivity: Boolean? = null
    ) {
        val me = repository.getOrCreateIdentity()
        if (!me.isOnboarded) return
        val shareAct = explicitShareActivity ?: me.shareActivityStatus
        val finalType = if (shareAct) type else ""
        val finalDetail = if (shareAct) detail else ""
        val effectiveStatus = if (isOnline) "online" else "offline"
        val signature = "$isOnline|$effectiveStatus|$finalType|$finalDetail"
        val now = System.currentTimeMillis()
        val elapsed = now - lastPresenceBroadcastAtMs
        if (!force && signature == lastPresenceSignature) {
            if ((!isOnline && finalType.isBlank()) || elapsed < 60_000L) {
                return
            }
        }
        lastPresenceSignature = signature
        lastPresenceBroadcastAtMs = now
        federationManager.broadcastPresenceToApprovedPeers(
            activityType = finalType,
            activityDetail = finalDetail,
            isOnline = isOnline,
            presenceStatus = effectiveStatus
        )
        broadcastP2pControl(
            JSONObject().apply {
                put("ctrl", "presence")
                put("online", isOnline)
                put("status", effectiveStatus)
                put("activityType", finalType)
                put("activityDetail", finalDetail)
                put("ts", now)
            }
        )
    }

    fun setShareActivityStatus(enabled: Boolean) {
        viewModelScope.launch {
            repository.setShareActivityStatus(enabled)
            val me = repository.getOrCreateIdentity()
            broadcastCurrentPresence(
                type = me.activityType,
                detail = me.activityDetail,
                isOnline = isSelfOnline.value,
                force = true,
                explicitShareActivity = enabled
            )
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (enabled) "Statut d’activité visible par tes amis" else "Statut d’activité masqué pour tes amis"
        }
    }

    private fun isAutoAudioPlaceholder(rawDetail: String): Boolean {
        val parts = ActivityType.parseRichDetail(rawDetail)
        return rawDetail in setOf("Lecture média en cours", "Session de jeu en cours", "Lecture en cours") ||
            (parts.appName in setOf("Jeu mobile", "Lecteur vidéo", "Lecteur audio") && parts.details.isBlank())
    }

    fun setAutoDetectAudioActivity(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAutoDetectAudioActivity(enabled)
            if (enabled) {
                if (!repository.getOrCreateIdentity().shareActivityStatus) {
                    repository.setShareActivityStatus(true)
                }
                refreshDiscordAndAudioActivity(showNotice = true)
            } else {
                val cur = repository.getOrCreateIdentity()
                val curDetail = cur.activityDetail
                if (cur.activitySource == "auto_audio" ||
                    isAutoAudioPlaceholder(curDetail) ||
                    (lastActivityFromAutoAudio && curDetail == lastAutoDetectedDetail)
                ) {
                    lastActivityFromAutoAudio = false
                    lastAutoDetectedDetail = ""
                    repository.setActivityStatus(ActivityType.NONE, "", source = "")
                    broadcastCurrentPresence(ActivityType.NONE, "", force = true)
                }
            }
            _feedbackMessage.value = if (enabled) {
                "Détection automatique média & jeux activée"
            } else {
                "Détection automatique désactivée"
            }
        }
    }

    fun refreshDiscordAndAudioActivity(
        showNotice: Boolean = false,
        explicitDiscordUserId: String? = null,
        explicitDiscordUsername: String? = null,
        explicitDiscordAccessToken: String? = null
    ) {
        viewModelScope.launch {
            val me = identity.value ?: return@launch
            val discordId = explicitDiscordUserId?.takeIf { it.isNotBlank() } ?: me.discordUserId
            val discordToken = explicitDiscordAccessToken ?: me.discordAccessToken
            val discordHandle = explicitDiscordUsername?.takeIf { it.isNotBlank() } ?: me.discordUsername

            var updatedType: String? = null
            var updatedDetail: String? = null
            var updatedSource = me.activitySource
            val playback = AudioPlaybackDetector.detectPlayback(getApplication())
            _isMediaPlaying.value = playback.isPlaying

            if (discordId.isNotBlank() || discordHandle.isNotBlank()) {
                if (showNotice) {
                    _discordSyncState.value = _discordSyncState.value.copy(isSyncing = true)
                }
                val res = if (discordId.isNotBlank()) {
                    DiscordClient.fetchLanyardPresence(discordId)
                } else {
                    DiscordClient.findLanyardPresenceByUsername(discordHandle)
                }
                res.onSuccess { (profile, presence) ->
                    repository.setDiscordAccount(
                        userId = profile.userId,
                        username = profile.username.ifBlank { discordHandle },
                        accessToken = discordToken,
                        status = presence.discordStatus
                    )
                    val statusLabel = DiscordClient.formatStatusLabel(presence.discordStatus)
                    _discordSyncState.value = DiscordSyncUiState(
                        isSyncing = false,
                        isSyncedWithLanyard = true,
                        needsLanyardJoin = false,
                        statusMessage = if (presence.activityType.isNotBlank()) {
                            "Discord ($statusLabel) • ${ActivityType.formatDisplay(presence.activityType, presence.activityDetail)}"
                        } else {
                            "Discord ($statusLabel) • Aucune activité en cours"
                        }
                    )
                    if (presence.activityType.isNotBlank()) {
                        updatedType = presence.activityType
                        updatedDetail = presence.activityDetail
                        updatedSource = "discord"
                        lastActivityFromDiscord = true
                    } else if (
                        me.activitySource == "discord" ||
                        lastActivityFromDiscord ||
                        (me.activitySource.isBlank() && me.activityType.isNotBlank() && !lastActivityFromAutoAudio)
                    ) {
                        updatedType = ActivityType.NONE
                        updatedDetail = ""
                        updatedSource = ""
                        lastActivityFromDiscord = false
                    } else if (showNotice) {
                        _feedbackMessage.value = "Statut Discord synchronisé : $statusLabel"
                    }
                }.onFailure { err ->
                    _discordSyncState.value = DiscordSyncUiState(
                        isSyncing = false,
                        isSyncedWithLanyard = false,
                        needsLanyardJoin = true,
                        statusMessage = err.localizedMessage
                            ?: "Rejoins discord.gg/lanyard avec ce compte Discord pour synchroniser ton statut en direct."
                    )
                    if (showNotice) {
                        val label = discordHandle.ifBlank { discordId }
                        _feedbackMessage.value = "Discord relié (@$label). Rejoins discord.gg/lanyard pour afficher ton statut en direct."
                    }
                }
            }

            if (updatedType == null && me.autoDetectAudioActivity) {
                val mediaSession = NexoNotificationListenerService.detectActiveMediaSession(getApplication())
                val wasAuto = me.activitySource == "auto_audio" ||
                    isAutoAudioPlaceholder(me.activityDetail) ||
                    (lastActivityFromAutoAudio && me.activityDetail == lastAutoDetectedDetail)

                if (mediaSession != null) {
                    _isMediaPlaying.value = true
                    updatedType = mediaSession.activityType
                    updatedDetail = ActivityType.encodeRichDetail(
                        appName = mediaSession.appName,
                        details = mediaSession.title,
                        state = mediaSession.artist,
                        startedAt = mediaSession.startedAt
                    )
                    updatedSource = "auto_audio"
                    lastActivityFromAutoAudio = true
                    lastAutoDetectedDetail = updatedDetail.orEmpty()
                } else if (playback.isPlaying) {
                    updatedType = playback.suggestedActivityType
                    updatedDetail = ActivityType.encodeRichDetail(
                        appName = playback.suggestedAppLabel,
                        details = "",
                        state = "",
                        startedAt = playback.sessionStartedAt
                    )
                    updatedSource = "auto_audio"
                    lastActivityFromAutoAudio = true
                    lastAutoDetectedDetail = updatedDetail.orEmpty()
                } else if (wasAuto || me.activitySource == "manual") {
                    updatedType = ActivityType.NONE
                    updatedDetail = ""
                    updatedSource = ""
                    lastActivityFromAutoAudio = false
                    lastAutoDetectedDetail = ""
                }
            } else if (updatedType == null && me.activitySource == "manual") {
                updatedType = ActivityType.NONE
                updatedDetail = ""
                updatedSource = ""
            }

            val currentMe = repository.getOrCreateIdentity()
            if (updatedType != null &&
                (updatedType != currentMe.activityType ||
                    (updatedDetail ?: "") != currentMe.activityDetail ||
                    updatedSource != currentMe.activitySource)
            ) {
                repository.setActivityStatus(updatedType!!, updatedDetail.orEmpty(), source = updatedSource)
                broadcastCurrentPresence(updatedType!!, updatedDetail.orEmpty(), force = true)
                if (showNotice) {
                    _feedbackMessage.value = if (updatedType!!.isBlank()) {
                        "Statut Discord mis à jour (aucune activité en cours)"
                    } else {
                        "Activité Rich Presence synchronisée"
                    }
                }
            } else if (currentMe.isOnboarded &&
                (isSelfOnline.value || (currentMe.shareActivityStatus && currentMe.activityType.isNotBlank()))
            ) {
                broadcastCurrentPresence(currentMe.activityType, currentMe.activityDetail, force = showNotice)
            }
        }
    }

    fun prepareDiscordWebViewOAuth(): String? {
        discordOAuthJob?.cancel()
        DiscordClient.closeLoopbackServer()
        val verifier = DiscordClient.generateCodeVerifier()
        val challenge = DiscordClient.computeCodeChallenge(verifier)
        val state = DiscordClient.generateState()
        val authUrl = DiscordClient.buildAuthorizeUrl(
            codeChallenge = challenge,
            state = state
        )
        if (authUrl == null) {
            _feedbackMessage.value = "DISCORD_CLIENT_ID non configuré"
            return null
        }
        pendingDiscordVerifier = verifier
        pendingDiscordState = state
        return authUrl
    }

    fun completeDiscordWebViewOAuth(redirectUrl: String) {
        val uri = android.net.Uri.parse(redirectUrl)
        val err = uri.getQueryParameter("error")
        val errDesc = uri.getQueryParameter("error_description")
        if (!err.isNullOrBlank()) {
            _feedbackMessage.value = "Erreur Discord : ${errDesc?.ifBlank { err } ?: err}"
            return
        }
        val state = uri.getQueryParameter("state").orEmpty()
        if (pendingDiscordState.isBlank() || state != pendingDiscordState) {
            _feedbackMessage.value = "Erreur Discord : état OAuth invalide"
            return
        }
        val code = uri.getQueryParameter("code").orEmpty()
        if (code.isBlank()) {
            val fragment = uri.fragment.orEmpty()
            if (fragment.contains("access_token=")) {
                handleDiscordOAuthFragment(fragment)
            } else {
                _feedbackMessage.value = "Code d'autorisation Discord manquant"
            }
            return
        }
        val verifier = pendingDiscordVerifier
        pendingDiscordVerifier = ""
        pendingDiscordState = ""
        discordOAuthJob?.cancel()
        discordOAuthJob = viewModelScope.launch {
            _feedbackMessage.value = "Finalisation de la connexion Discord..."
            val token = DiscordClient.exchangeCodeForToken(code, verifier).getOrElse { ex ->
                _feedbackMessage.value = "Erreur jeton Discord : ${ex.localizedMessage ?: "échange impossible"}"
                return@launch
            }
            val res = DiscordClient.fetchAuthenticatedUser(token)
            res.onSuccess { profile ->
                if (!repository.getOrCreateIdentity().shareActivityStatus) {
                    repository.setShareActivityStatus(true)
                }
                repository.setDiscordAccount(
                    userId = profile.userId,
                    username = profile.username,
                    accessToken = token,
                    status = "online"
                )
                _feedbackMessage.value = "Discord connecté : ${profile.displayName}"
                refreshDiscordAndAudioActivity(
                    showNotice = true,
                    explicitDiscordUserId = profile.userId,
                    explicitDiscordUsername = profile.username,
                    explicitDiscordAccessToken = token
                )
            }.onFailure { ex ->
                _feedbackMessage.value = "Erreur Discord : ${ex.localizedMessage ?: "connexion impossible"}"
            }
        }
    }

    fun startDiscordOAuth(onAuthorizeUrl: (String) -> Unit) {
        discordOAuthJob?.cancel()
        DiscordClient.closeLoopbackServer()
        val verifier = DiscordClient.generateCodeVerifier()
        val challenge = DiscordClient.computeCodeChallenge(verifier)
        val state = DiscordClient.generateState()
        val authUrl = DiscordClient.buildAuthorizeUrl(
            codeChallenge = challenge,
            state = state
        )
        if (authUrl == null) {
            _feedbackMessage.value = "DISCORD_CLIENT_ID non configuré"
            return
        }
        discordOAuthJob = viewModelScope.launch {
            val serverResult = withContext(Dispatchers.IO) {
                runCatching { DiscordClient.openLoopbackServer() }
            }
            val server = serverResult.getOrElse { err ->
                _feedbackMessage.value = "Impossible de démarrer le retour Discord : ${err.localizedMessage ?: "port occupé"}"
                return@launch
            }
            onAuthorizeUrl(authUrl)

            val code = DiscordClient.awaitLoopbackCode(server, state).getOrElse { err ->
                _feedbackMessage.value = "Erreur Discord : ${err.localizedMessage ?: "autorisation annulée"}"
                return@launch
            }
            val token = DiscordClient.exchangeCodeForToken(code, verifier).getOrElse { err ->
                _feedbackMessage.value = "Erreur jeton Discord : ${err.localizedMessage ?: "échange impossible"}"
                return@launch
            }
            val res = DiscordClient.fetchAuthenticatedUser(token)
            res.onSuccess { profile ->
                if (!repository.getOrCreateIdentity().shareActivityStatus) {
                    repository.setShareActivityStatus(true)
                }
                repository.setDiscordAccount(
                    userId = profile.userId,
                    username = profile.username,
                    accessToken = token,
                    status = "online"
                )
                _feedbackMessage.value = "Discord connecté : ${profile.displayName}"
                refreshDiscordAndAudioActivity(
                    showNotice = true,
                    explicitDiscordUserId = profile.userId,
                    explicitDiscordUsername = profile.username,
                    explicitDiscordAccessToken = token
                )
            }.onFailure { err ->
                _feedbackMessage.value = "Erreur Discord : ${err.localizedMessage ?: "connexion impossible"}"
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        callManager.release()
        federationManager.stopLiveListening()
        DiscordClient.closeLoopbackServer()
    }

    fun handleDiscordOAuthFragment(fragment: String) {
        val params = fragment.split("&").mapNotNull { part ->
            val eq = part.indexOf('=')
            if (eq > 0) part.substring(0, eq) to android.net.Uri.decode(part.substring(eq + 1)) else null
        }.toMap()
        val token = params["access_token"] ?: return
        viewModelScope.launch {
            val res = DiscordClient.fetchAuthenticatedUser(token)
            res.onSuccess { profile ->
                repository.setDiscordAccount(
                    userId = profile.userId,
                    username = profile.username,
                    accessToken = token,
                    status = "online"
                )
                _feedbackMessage.value = "Discord connecté : ${profile.displayName}"
                refreshDiscordAndAudioActivity()
            }.onFailure { err ->
                _feedbackMessage.value = "Erreur Discord : ${err.localizedMessage ?: "connexion impossible"}"
            }
        }
    }

    fun connectDiscordByUserId(userIdOrUsername: String) {
        val clean = userIdOrUsername.trim().removePrefix("@").trim()
        if (clean.isBlank()) return
        val isNumericId = clean.matches(Regex("^\\d{15,22}$"))
        if (!isNumericId && (clean.length < 2 || clean.length > 32)) {
            _feedbackMessage.value = "Nom d'utilisateur ou ID Discord invalide"
            return
        }
        viewModelScope.launch {
            _discordSyncState.value = _discordSyncState.value.copy(
                isSyncing = true,
                statusMessage = if (isNumericId) "Synchronisation Discord..." else "Recherche de @$clean sur Lanyard..."
            )
            val res = if (isNumericId) {
                DiscordClient.fetchLanyardPresence(clean)
            } else {
                DiscordClient.findLanyardPresenceByUsername(clean)
            }
            res.onSuccess { (profile, presence) ->
                if (!repository.getOrCreateIdentity().shareActivityStatus) {
                    repository.setShareActivityStatus(true)
                }
                val finalUsername = profile.username.ifBlank { if (!isNumericId) clean else "" }
                repository.setDiscordAccount(
                    userId = profile.userId,
                    username = finalUsername,
                    accessToken = "",
                    status = presence.discordStatus
                )
                if (presence.activityType.isNotBlank()) {
                    lastActivityFromDiscord = true
                    repository.setActivityStatus(presence.activityType, presence.activityDetail, source = "discord")
                    broadcastCurrentPresence(presence.activityType, presence.activityDetail, force = true)
                } else {
                    val cur = repository.getOrCreateIdentity()
                    if (cur.activitySource == "discord" || lastActivityFromDiscord) {
                        lastActivityFromDiscord = false
                        repository.setActivityStatus(ActivityType.NONE, "", source = "")
                        broadcastCurrentPresence(ActivityType.NONE, "", force = true)
                    } else {
                        broadcastCurrentPresence(cur.activityType, cur.activityDetail, force = true)
                    }
                }
                _feedbackMessage.value = "Discord relié : @${finalUsername.ifBlank { profile.userId }}"
                _discordSyncState.value = DiscordSyncUiState(
                    isSyncing = false,
                    isSyncedWithLanyard = true,
                    needsLanyardJoin = false,
                    statusMessage = if (presence.activityType.isNotBlank()) {
                        "Discord (${DiscordClient.formatStatusLabel(presence.discordStatus)}) • ${ActivityType.formatShortTitle(presence.activityType, presence.activityDetail)}"
                    } else {
                        "Discord (${DiscordClient.formatStatusLabel(presence.discordStatus)})"
                    }
                )
            }.onFailure { err ->
                val cur = repository.getOrCreateIdentity()
                val resolvedUsername = if (isNumericId) {
                    cur.discordUsername.ifBlank { "ID $clean" }
                } else {
                    clean
                }
                val resolvedUserId = if (isNumericId) clean else ""
                repository.setDiscordAccount(
                    userId = resolvedUserId,
                    username = resolvedUsername,
                    accessToken = "",
                    status = "online"
                )
                if (cur.activitySource == "discord" || lastActivityFromDiscord) {
                    lastActivityFromDiscord = false
                    repository.setActivityStatus(ActivityType.NONE, "", source = "")
                    broadcastCurrentPresence(ActivityType.NONE, "", force = true)
                }
                _discordSyncState.value = DiscordSyncUiState(
                    isSyncing = false,
                    isSyncedWithLanyard = false,
                    needsLanyardJoin = true,
                    statusMessage = if (isNumericId) {
                        "Rejoins discord.gg/lanyard avec ce compte Discord pour synchroniser ton statut en direct."
                    } else {
                        err.localizedMessage ?: "Compte @$clean introuvable sur Lanyard. Rejoins discord.gg/lanyard puis Synchroniser."
                    }
                )
                _feedbackMessage.value = if (isNumericId) {
                    "ID Discord enregistré (rejoins discord.gg/lanyard pour le statut en direct)"
                } else {
                    "Pseudo @$clean enregistré • Rejoins discord.gg/lanyard puis appuie sur Synchroniser"
                }
            }
        }
    }

    fun disconnectDiscord() {
        viewModelScope.launch {
            val cur = repository.getOrCreateIdentity()
            val shouldClearActivity = cur.activitySource == "discord" || lastActivityFromDiscord
            repository.clearDiscordAccount()
            lastActivityFromDiscord = false
            if (shouldClearActivity) {
                repository.setActivityStatus(ActivityType.NONE, "", source = "")
                broadcastCurrentPresence(ActivityType.NONE, "", force = true)
            }
            _discordSyncState.value = DiscordSyncUiState()
            _feedbackMessage.value = "Compte Discord déconnecté"
        }
    }

    fun setAppLockPin(pin: String) {
        if (pin.length < 4) return
        viewModelScope.launch {
            repository.setAppLockPin(pin)
            _feedbackMessage.value = "Code de verrouillage enregistré"
        }
    }

    fun setAppLockBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAppLockBiometricEnabled(enabled)
            _feedbackMessage.value = if (enabled) {
                "Déverrouillage biométrique activé"
            } else {
                "Déverrouillage biométrique désactivé"
            }
        }
    }

    fun disableAppLock() {
        viewModelScope.launch {
            repository.disableAppLock()
            _feedbackMessage.value = "Verrouillage désactivé"
        }
    }

    fun verifyAppLockPin(pin: String): Boolean {
        val me = identity.value ?: return false
        if (me.appLockPinHash.isBlank()) return true
        return BiometricLockHelper.hashPin(me.peerId, pin) == me.appLockPinHash
    }

    fun setShowStreaksAndScore(enabled: Boolean) {
        viewModelScope.launch {
            repository.setShowStreaksAndScore(enabled)
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (enabled) "Flammes & Score affichés" else "Flammes & Score masqués"
        }
    }

    fun setShareLocation(enabled: Boolean) {
        viewModelScope.launch {
            repository.setShareLocation(enabled)
            if (!enabled) {
                federationManager.broadcastLocationToApprovedPeers(null, null, "")
                broadcastP2pControl(
                    JSONObject().apply {
                        put("ctrl", "location")
                        put("label", "")
                        put("ts", System.currentTimeMillis())
                    }
                )
                _feedbackMessage.value = "Position masquée pour tes amis"
            } else {
                val me = identity.value
                if (me?.myLatitude != null && me.myLongitude != null) {
                    federationManager.broadcastLocationToApprovedPeers(
                        me.myLatitude,
                        me.myLongitude,
                        me.myLocationLabel
                    )
                }
                _feedbackMessage.value = "Partage de position activé"
            }
            federationManager.publishCloudVault()
        }
    }

    fun setSharePreciseLocation(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSharePreciseLocation(enabled)
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (enabled) {
                "Mode localisation précise activé — actualise ta position sur la carte"
            } else {
                "Mode localisation approximative (ville) activé"
            }
        }
    }

    fun setShowMapFeature(enabled: Boolean) {
        viewModelScope.launch {
            repository.setShowMapFeature(enabled)
            if (!enabled) {
                federationManager.broadcastLocationToApprovedPeers(null, null, "")
            }
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (enabled) "Onglet Carte activé" else "Onglet Carte masqué"
        }
    }

    fun setEnableExternalFilters(enabled: Boolean) {
        viewModelScope.launch {
            repository.setEnableExternalFilters(enabled)
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (enabled) "Filtres & Météo activés" else "Filtres & Météo désactivés"
        }
    }

    fun setPublicDirectoryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setPublicDirectoryEnabled(enabled)
            if (enabled) {
                val count = federationManager.publishMyHandleToServers(force = true)
                _feedbackMessage.value = if (count > 0) {
                    "Profil trouvable par nom d'utilisateur"
                } else {
                    "Nom d'utilisateur activé"
                }
            } else {
                federationManager.removeMyHandleFromPublicDirectory()
                _feedbackMessage.value = "Profil discret : ajout par QR code ou lien uniquement"
            }
            federationManager.publishCloudVault()
        }
    }

    fun updateMyLocation(lat: Double?, lon: Double?, label: String) {
        viewModelScope.launch {
            repository.updateMyLocation(lat, lon, label)
            if (identity.value?.shareLocation == true) {
                federationManager.broadcastLocationToApprovedPeers(lat, lon, label)
                broadcastP2pControl(
                    JSONObject().apply {
                        put("ctrl", "location")
                        if (lat != null && lon != null) {
                            put("lat", lat)
                            put("lon", lon)
                        }
                        put("label", label)
                        put("ts", System.currentTimeMillis())
                    }
                )
            }
        }
    }

    private suspend fun broadcastP2pControl(payload: JSONObject) {
        val p2pPeers = repository.getAllPeersOnce()
        for (peer in p2pPeers) {
            if (peer.publicKeyBase64.isNotBlank()) {
                p2pEngine.sendControlPacketToPeer(peer.peerId, payload)
            }
        }
    }

    // --- Friend Search & Directory ---
    fun searchFriendsByHandle(rawQuery: String) {
        val cleaned = rawQuery.trim()
        handleSearchJob?.cancel()
        handleSearchJob = viewModelScope.launch {
            _handleSearchState.value = HandleSearchUiState(
                query = cleaned,
                isSearching = true,
                results = _handleSearchState.value.results,
                errorMessage = null,
                hasSearched = false
            )
            val res = federationManager.searchFriendsByHandle(cleaned)
            res.onSuccess { list ->
                _handleSearchState.value = HandleSearchUiState(
                    query = cleaned,
                    isSearching = false,
                    results = list,
                    errorMessage = null,
                    hasSearched = true
                )
            }.onFailure { err ->
                _handleSearchState.value = HandleSearchUiState(
                    query = cleaned,
                    isSearching = false,
                    results = emptyList(),
                    errorMessage = err.message ?: "Recherche impossible pour le moment.",
                    hasSearched = true
                )
            }
        }
    }

    fun clearHandleSearch() {
        handleSearchJob?.cancel()
        _handleSearchState.value = HandleSearchUiState()
    }

    fun importNostrPrivateKey(rawNsec: String) {
        viewModelScope.launch {
            val res = repository.importNostrPrivateKey(rawNsec)
            res.onSuccess { updated ->
                federationManager.syncCloudVault()
                val refreshed = repository.getOrCreateIdentity()
                _feedbackMessage.value = "Compte restauré (${refreshed.displayName})"
                if (refreshed.useHandle && refreshed.publicDirectoryEnabled) {
                    federationManager.publishMyHandleToServers(force = true)
                }
                federationManager.syncAllServers(forceAllRelays = true)
            }.onFailure { err ->
                _feedbackMessage.value = err.message ?: "Code invalide"
            }
        }
    }

    // --- Private Storage Servers ---
    fun addNostrRelay(rawUrl: String) {
        if (rawUrl.isBlank()) return
        viewModelScope.launch {
            val res = federationManager.addNostrRelay(rawUrl)
            res.onSuccess { server ->
                _feedbackMessage.value = "Serveur privé ajouté : ${server.name}"
            }.onFailure { err ->
                _feedbackMessage.value = err.message ?: "Impossible d'ajouter ce serveur."
            }
        }
    }

    fun addMastodonServer(rawUrl: String) {
        if (rawUrl.isBlank()) return
        viewModelScope.launch {
            val res = federationManager.addMastodonServer(rawUrl)
            res.onSuccess { server ->
                _feedbackMessage.value = "Serveur Mastodon privé ajouté : ${server.name}"
            }.onFailure { err ->
                _feedbackMessage.value = err.message ?: "Impossible d'ajouter ce serveur."
            }
        }
    }

    fun toggleServerEnabled(server: ServerEntity) {
        viewModelScope.launch {
            repository.setServerEnabled(server.id, !server.enabled)
            if (!server.enabled) {
                federationManager.syncAllServers(forceAllRelays = true)
            }
        }
    }

    fun testServerConnection(server: ServerEntity) {
        viewModelScope.launch {
            val res = federationManager.testServerConnection(server)
            res.onSuccess { title ->
                _feedbackMessage.value = "Connecté à $title"
            }.onFailure { err ->
                _feedbackMessage.value = "Échec connexion : ${err.localizedMessage ?: "erreur"}"
            }
        }
    }

    fun deleteServer(server: ServerEntity) {
        viewModelScope.launch {
            repository.deleteServer(server)
            _feedbackMessage.value = "Serveur supprimé : ${server.name}"
        }
    }

    fun startMastodonOAuth(server: ServerEntity, onAuthorizeUrl: (String) -> Unit) {
        viewModelScope.launch {
            val res = federationManager.startMastodonOAuth(server)
            res.onSuccess { url ->
                onAuthorizeUrl(url)
            }.onFailure { err ->
                _feedbackMessage.value = err.localizedMessage ?: "Erreur OAuth Mastodon"
            }
        }
    }

    fun handleOAuthCallbackCode(code: String) {
        viewModelScope.launch {
            val res = federationManager.completeMastodonOAuth(code)
            res.onSuccess { handle ->
                _feedbackMessage.value = "Connecté à Mastodon : $handle"
            }.onFailure { err ->
                _feedbackMessage.value = "Erreur OAuth : ${err.localizedMessage ?: "code invalide"}"
            }
        }
    }

    fun connectMastodonToken(server: ServerEntity, token: String) {
        if (token.isBlank()) return
        viewModelScope.launch {
            val res = federationManager.connectMastodonToken(server, token)
            res.onSuccess { handle ->
                _feedbackMessage.value = "Compte connecté : $handle"
            }.onFailure { err ->
                _feedbackMessage.value = "Jeton refusé : ${err.localizedMessage ?: "erreur"}"
            }
        }
    }

    fun disconnectMastodonAccount(server: ServerEntity) {
        viewModelScope.launch {
            federationManager.disconnectMastodonAccount(server)
            _feedbackMessage.value = "Compte déconnecté de ${server.name}"
        }
    }

    // --- Friends, Groups & Access Validation ---
    fun buildMyInviteUri(): String? {
        val me = identity.value ?: return null
        val status = p2pStatus.value
        val host = status.localIp.ifBlank { InviteLinkCodec.getLocalIpv4Address() }
        return InviteLinkCodec.encodeUri(
            PeerInvitePayload(
                peerId = me.peerId,
                displayName = me.displayName,
                publicKeyBase64 = me.publicKeyBase64,
                host = host,
                port = status.listenPort,
                nostrPubHex = me.nostrPublicKeyHex
            )
        )
    }

    fun buildMyCompactCode(): String? {
        val me = identity.value ?: return null
        val status = p2pStatus.value
        val host = status.localIp.ifBlank { InviteLinkCodec.getLocalIpv4Address() }
        return InviteLinkCodec.encodeCompactCode(
            PeerInvitePayload(
                peerId = me.peerId,
                displayName = me.displayName,
                publicKeyBase64 = me.publicKeyBase64,
                host = host,
                port = status.listenPort,
                nostrPubHex = me.nostrPublicKeyHex
            )
        )
    }

    fun addPeerFromRawInput(
        rawInput: String,
        customNickname: String? = null,
        onSuccess: (PeerEntity) -> Unit = {}
    ) {
        val cleanNickname = customNickname?.trim()?.take(28)?.takeIf { it.isNotBlank() }
        val nostrHex = NostrCrypto.decodeNpubToHex(rawInput)
        if (nostrHex != null) {
            addNostrContact(
                npubOrHex = nostrHex,
                displayName = cleanNickname,
                handle = null,
                isCustomNickname = cleanNickname != null,
                onReady = onSuccess
            )
            return
        }

        val parsed = InviteLinkCodec.decode(rawInput)
        if (parsed == null) {
            _feedbackMessage.value = "Lien ou code d’invitation invalide."
            return
        }
        viewModelScope.launch {
            val result = p2pEngine.addPeerAndSync(parsed)
            result.onSuccess { peer ->
                val finalPeer = if (cleanNickname != null) {
                    repository.updatePeerNickname(peer.peerId, cleanNickname) ?: peer
                } else {
                    peer
                }
                if (!finalPeer.nostrPubHex.isNullOrBlank()) {
                    federationManager.sendFriendHandshakeOverServers(finalPeer.nostrPubHex)
                    federationManager.syncAllServers()
                }
                federationManager.publishCloudVault()
                _feedbackMessage.value = "${finalPeer.displayName} ajouté à tes amis !"
                onSuccess(finalPeer)
            }.onFailure { err ->
                _feedbackMessage.value = err.message ?: "Impossible d’ajouter cet ami."
            }
        }
    }

    fun addNostrContact(
        npubOrHex: String,
        displayName: String? = null,
        handle: String? = null,
        isCustomNickname: Boolean = false,
        onReady: (PeerEntity) -> Unit = {}
    ) {
        val hex = NostrCrypto.decodeNpubToHex(npubOrHex)
        if (hex == null) {
            _feedbackMessage.value = "Code ami invalide."
            return
        }
        viewModelScope.launch {
            val me = repository.getOrCreateIdentity()
            if (hex.equals(me.nostrPublicKeyHex, ignoreCase = true)) {
                _feedbackMessage.value = "C’est ton propre code."
                return@launch
            }
            val peer = repository.addOrUpdateNostrContact(
                pubHex = hex,
                displayName = displayName,
                handle = handle,
                isApproved = true,
                isCustomNickname = isCustomNickname
            )
            federationManager.sendFriendHandshakeOverServers(hex)
            federationManager.publishCloudVault()
            federationManager.syncAllServers()
            _feedbackMessage.value = "Accès privé validé pour ${peer.displayName} !"
            onReady(peer)
        }
    }

    fun updatePeerNickname(peerId: String, nickname: String) {
        viewModelScope.launch {
            val updated = repository.updatePeerNickname(peerId, nickname) ?: return@launch
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (nickname.isNotBlank()) {
                "Pseudo mis à jour : ${updated.displayName}"
            } else {
                "Pseudo réinitialisé"
            }
        }
    }

    fun acceptPendingRequest(payload: PeerInvitePayload) {
        viewModelScope.launch {
            val result = p2pEngine.addPeerAndSync(payload)
            result.onSuccess { peer ->
                if (!peer.nostrPubHex.isNullOrBlank()) {
                    federationManager.sendFriendHandshakeOverServers(peer.nostrPubHex)
                }
                federationManager.publishCloudVault()
                _feedbackMessage.value = "Accès validé pour ${peer.displayName} !"
            }
        }
    }

    fun dismissPendingRequest(peerId: String) {
        p2pEngine.dismissPendingRequest(peerId)
    }

    fun approveServerPeer(peerId: String) {
        viewModelScope.launch {
            val peer = repository.getPeerById(peerId)
            repository.approvePeer(peerId)
            if (peer?.nostrPubHex != null) {
                federationManager.sendFriendHandshakeOverServers(peer.nostrPubHex)
            }
            federationManager.publishCloudVault()
            federationManager.syncAllServers()
            _feedbackMessage.value = "Accès autorisé pour ${peer?.displayName ?: "cet ami"}"
        }
    }

    /**
     * Toggles whether a friend can see our Feed photos, WITHOUT blocking private chat messages.
     */
    fun setPeerAllowPhotos(peerId: String, allowPhotos: Boolean) {
        viewModelScope.launch {
            repository.setPeerAllowPhotos(peerId, allowPhotos)
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (!allowPhotos) {
                "Photos masquées pour cet ami. Le chat reste actif !"
            } else {
                "Cet ami peut à nouveau voir vos photos."
            }
        }
    }

    fun blockPeer(peerId: String) {
        viewModelScope.launch {
            val peer = repository.getPeerById(peerId)
            repository.blockPeer(peerId)
            federationManager.publishCloudVault()
            _feedbackMessage.value = "${peer?.displayName ?: "Utilisateur"} bloqué"
        }
    }

    fun unblockPeer(peerId: String) {
        viewModelScope.launch {
            val peer = repository.getPeerById(peerId)
            repository.unblockPeer(peerId)
            federationManager.publishCloudVault()
            _feedbackMessage.value = "${peer?.displayName ?: "Utilisateur"} débloqué"
        }
    }

    fun setPeerAllowGroupAutoAdd(peerId: String, allow: Boolean) {
        viewModelScope.launch {
            repository.setPeerAllowGroupAutoAdd(peerId, allow)
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (allow) {
                "Ajout automatique au groupe autorisé pour cet ami"
            } else {
                "Cet ami ne peut plus t'ajouter automatiquement à un groupe"
            }
        }
    }

    fun createGroup(
        groupName: String,
        memberPeers: List<PeerEntity>,
        avatarBitmap: Bitmap? = null,
        onCreated: (PeerEntity) -> Unit = {}
    ) {
        if (memberPeers.size < 2) {
            _feedbackMessage.value = "Sélectionne au moins 2 amis pour créer un groupe."
            return
        }
        viewModelScope.launch {
            val group = repository.createGroup(groupName, memberPeers, avatarBitmap)
            federationManager.sendGroupUpdateToMembers(group)
            federationManager.publishCloudVault()
            _feedbackMessage.value = "Groupe « ${group.displayName} » créé !"
            onCreated(group)
        }
    }

    fun updateGroup(
        groupId: String,
        newName: String,
        memberPeers: List<PeerEntity>,
        newAvatarBitmap: Bitmap? = null,
        onUpdated: (PeerEntity) -> Unit = {}
    ) {
        if (memberPeers.size < 2) {
            _feedbackMessage.value = "Un groupe doit contenir au moins 2 amis."
            return
        }
        viewModelScope.launch {
            val prev = repository.getPeerById(groupId)
            val prevHexes = prev?.let { repository.extractGroupMemberHexes(it) }.orEmpty()
            val updated = repository.updateGroup(groupId, newName, memberPeers, newAvatarBitmap)
            if (updated != null) {
                federationManager.sendGroupUpdateToMembers(updated, extraRecipientHexes = prevHexes)
                federationManager.publishCloudVault()
                _feedbackMessage.value = "Groupe « ${updated.displayName} » mis à jour !"
                onUpdated(updated)
            }
        }
    }

    fun removePeer(peerId: String) {
        viewModelScope.launch {
            repository.removePeer(peerId)
            federationManager.publishCloudVault()
            _feedbackMessage.value = "Ami et conversation supprimés."
        }
    }

    fun leaveGroup(groupId: String, onLeft: () -> Unit = {}) {
        viewModelScope.launch {
            val group = repository.getPeerById(groupId)
            if (group != null && group.isGroup) {
                federationManager.leaveGroupAndNotifyMembers(group)
                repository.removePeer(groupId)
                federationManager.publishCloudVault()
                _feedbackMessage.value = "Tu as quitté le groupe « ${group.displayName} »"
            }
            onLeft()
        }
    }

    fun clearPendingChatReply() {
        _pendingChatReply.value = null
    }

    // --- Messaging & Message Actions (Send, Reply, Edit, Delete, React) ---
    fun sendChatMessage(
        peerId: String,
        text: String,
        imageBytes: ByteArray? = null,
        replyToId: String? = null,
        replyPreview: String? = null,
        replyImagePath: String? = null
    ) {
        if (text.isBlank() && imageBytes == null) return
        viewModelScope.launch {
            val peer = repository.getPeerById(peerId) ?: return@launch
            if (!peer.isApproved) {
                _feedbackMessage.value = "Valide d'abord la demande de ${peer.displayName}."
                return@launch
            }
            val cleaned = text.trim()
            val hasServers = repository.getEnabledServersOnce().isNotEmpty()
            if (peer.isGroup || peer.protocol == PeerProtocol.NOSTR || (hasServers && !peer.nostrPubHex.isNullOrBlank())) {
                val res = federationManager.sendEncryptedServerChat(
                    peer = peer,
                    plaintext = cleaned,
                    imageBytes = imageBytes,
                    replyToId = replyToId,
                    replyPreview = replyPreview,
                    replyImagePath = replyImagePath
                )
                res.onFailure { err ->
                    _feedbackMessage.value = err.message ?: "Impossible d’envoyer le message"
                }
            } else {
                p2pEngine.sendChatMessage(
                    peerId = peerId,
                    text = cleaned,
                    imageBytes = imageBytes,
                    replyToId = replyToId,
                    replyPreview = replyPreview,
                    replyImagePath = replyImagePath
                )
            }
        }
    }

    fun sendChatPhotoFromUri(peerId: String, jpegBytes: ByteArray) {
        sendChatMessage(peerId = peerId, text = "", imageBytes = jpegBytes)
    }

    fun editChatMessage(peerId: String, messageId: String, newText: String) {
        val cleaned = newText.trim()
        if (cleaned.isBlank()) return
        viewModelScope.launch {
            repository.editChatMessage(messageId, cleaned)
            val peer = repository.getPeerById(peerId) ?: return@launch
            if (peer.isGroup || !peer.nostrPubHex.isNullOrBlank()) {
                federationManager.sendEncryptedControlToPeerOrGroup(
                    peer,
                    JSONObject().apply {
                        put("nx", "edit")
                        put("targetId", messageId)
                        put("newText", cleaned)
                    }
                )
            } else if (peer.publicKeyBase64.isNotBlank()) {
                p2pEngine.sendControlPacketToPeer(
                    peerId,
                    JSONObject().apply {
                        put("ctrl", "edit")
                        put("targetId", messageId)
                        put("newText", cleaned)
                    }
                )
            }
            _feedbackMessage.value = "Message modifié"
        }
    }

    fun deleteChatMessage(peerId: String, messageId: String) {
        viewModelScope.launch {
            repository.softDeleteChatMessage(messageId)
            val peer = repository.getPeerById(peerId) ?: return@launch
            if (peer.isGroup || !peer.nostrPubHex.isNullOrBlank()) {
                federationManager.sendEncryptedControlToPeerOrGroup(
                    peer,
                    JSONObject().apply {
                        put("nx", "delete")
                        put("targetId", messageId)
                    }
                )
            } else if (peer.publicKeyBase64.isNotBlank()) {
                p2pEngine.sendControlPacketToPeer(
                    peerId,
                    JSONObject().apply {
                        put("ctrl", "delete")
                        put("targetId", messageId)
                    }
                )
            }
            _feedbackMessage.value = "Message supprimé"
        }
    }

    fun setMessageContentHidden(messageId: String, hidden: Boolean) {
        viewModelScope.launch {
            repository.setMessageContentHidden(messageId, hidden)
        }
    }

    fun setAllMessagesHiddenForPeer(peerId: String, hidden: Boolean) {
        viewModelScope.launch {
            repository.setAllMessagesHiddenForPeer(peerId, hidden)
            _feedbackMessage.value = if (hidden) {
                "Contenu des messages masqué"
            } else {
                "Contenu des messages affiché"
            }
        }
    }

    fun toggleMessageReaction(peerId: String, messageId: String, emoji: String) {
        viewModelScope.launch {
            val before = repository.getMessageById(messageId)?.reactionsJson ?: "{}"
            repository.toggleReaction(messageId, emoji, "me")
            val after = repository.getMessageById(messageId)?.reactionsJson ?: "{}"
            val added = after.length >= before.length
            val peer = repository.getPeerById(peerId) ?: return@launch
            if (peer.isGroup || !peer.nostrPubHex.isNullOrBlank()) {
                federationManager.sendEncryptedControlToPeerOrGroup(
                    peer,
                    JSONObject().apply {
                        put("nx", "react")
                        put("targetId", messageId)
                        put("emoji", emoji)
                        put("add", added)
                    }
                )
            } else if (peer.publicKeyBase64.isNotBlank()) {
                p2pEngine.sendControlPacketToPeer(
                    peerId,
                    JSONObject().apply {
                        put("ctrl", "react")
                        put("targetId", messageId)
                        put("emoji", emoji)
                    }
                )
            }
        }
    }

    fun publishTextPost(
        caption: String,
        targetAudiencePeerIds: List<String> = emptyList()
    ) {
        if (caption.isBlank()) return
        viewModelScope.launch {
            val cleaned = caption.trim()
            val hasServers = repository.getEnabledServersOnce().isNotEmpty()
            val targetPeers = targetAudiencePeerIds.distinct().mapNotNull { repository.getPeerById(it) }
            val (post, packets) = repository.createLocalOrP2pFeedPost(
                caption = cleaned,
                imageBytes = null,
                filterName = null,
                sourceType = if (hasServers) PostSourceType.NOSTR else PostSourceType.P2P,
                targetAudiencePeers = targetPeers
            )
            if (packets.isNotEmpty()) {
                p2pEngine.pushPacketsForPost(packets)
            }
            p2pEngine.triggerSyncNow()
            val srvCount = if (hasServers) {
                federationManager.publishPrivatePostToServers(
                    postId = post.id,
                    caption = cleaned,
                    imageBytes = null,
                    filterName = null,
                    targetAudiencePeers = targetPeers
                )
            } else 0
            _feedbackMessage.value = when {
                targetPeers.isNotEmpty() -> "Partagé pour ${targetPeers.joinToString(", ") { it.displayName }}"
                srvCount > 0 -> "Partagé avec tes amis !"
                else -> "Partagé pour tes amis"
            }
        }
    }

    fun publishGalleryPhotoPost(
        jpegBytes: ByteArray,
        caption: String,
        targetAudiencePeerIds: List<String> = emptyList()
    ) {
        if (jpegBytes.isEmpty()) return
        viewModelScope.launch {
            val cleaned = caption.trim()
            val hasServers = repository.getEnabledServersOnce().isNotEmpty()
            val targetPeers = targetAudiencePeerIds.distinct().mapNotNull { repository.getPeerById(it) }
            val (post, packets) = repository.createLocalOrP2pFeedPost(
                caption = cleaned,
                imageBytes = jpegBytes,
                filterName = null,
                sourceType = if (hasServers) PostSourceType.NOSTR else PostSourceType.P2P,
                targetAudiencePeers = targetPeers
            )
            if (packets.isNotEmpty()) {
                p2pEngine.pushPacketsForPost(packets)
            }
            p2pEngine.triggerSyncNow()
            val srvCount = if (hasServers) {
                federationManager.publishPrivatePostToServers(
                    postId = post.id,
                    caption = cleaned,
                    imageBytes = jpegBytes,
                    filterName = null,
                    targetAudiencePeers = targetPeers
                )
            } else 0
            _feedbackMessage.value = when {
                targetPeers.isNotEmpty() -> "Photo partagée pour ${targetPeers.joinToString(", ") { it.displayName }} !"
                srvCount > 0 -> "Photo partagée avec tes amis !"
                else -> "Photo partagée pour tes amis !"
            }
        }
    }

    fun publishFilteredPhotoPost(
        bitmap: Bitmap,
        filter: PhotoFilter,
        caption: String,
        includeTimestampSticker: Boolean,
        weatherBadgeText: String? = null,
        lensStickerBitmap: Bitmap? = null,
        targetAudiencePeerIds: List<String> = emptyList(),
        onPublished: () -> Unit
    ) {
        viewModelScope.launch {
            val jpegBytes = withContext(Dispatchers.Default) {
                PhotoProcessor.applyFilterAndEncodeJpeg(
                    source = bitmap,
                    filter = filter,
                    includeSnapTimeStamp = includeTimestampSticker,
                    weatherBadgeText = weatherBadgeText,
                    lensStickerBitmap = lensStickerBitmap
                )
            }
            val filterLabel = if (filter == PhotoFilter.ORIGINAL) null else filter.label
            val cleaned = caption.trim()
            val hasServers = repository.getEnabledServersOnce().isNotEmpty()
            val targetPeers = targetAudiencePeerIds.distinct().mapNotNull { repository.getPeerById(it) }
            val (post, packets) = repository.createLocalOrP2pFeedPost(
                caption = cleaned,
                imageBytes = jpegBytes,
                filterName = filterLabel,
                sourceType = if (hasServers) PostSourceType.NOSTR else PostSourceType.P2P,
                targetAudiencePeers = targetPeers
            )
            if (packets.isNotEmpty()) {
                p2pEngine.pushPacketsForPost(packets)
            }
            p2pEngine.triggerSyncNow()
            val srvCount = if (hasServers) {
                federationManager.publishPrivatePostToServers(
                    postId = post.id,
                    caption = cleaned,
                    imageBytes = jpegBytes,
                    filterName = filterLabel,
                    targetAudiencePeers = targetPeers
                )
            } else 0

            _feedbackMessage.value = when {
                targetPeers.isNotEmpty() -> "Photo partagée pour ${targetPeers.joinToString(", ") { it.displayName }} !"
                srvCount > 0 -> "Photo partagée avec tes amis !"
                else -> "Photo partagée pour tes amis !"
            }
            onPublished()
        }
    }

    fun sendFilteredPhotoToChat(
        peerId: String,
        bitmap: Bitmap,
        filter: PhotoFilter,
        caption: String,
        includeTimestampSticker: Boolean,
        weatherBadgeText: String? = null,
        lensStickerBitmap: Bitmap? = null,
        onSent: () -> Unit
    ) {
        viewModelScope.launch {
            val jpegBytes = withContext(Dispatchers.Default) {
                PhotoProcessor.applyFilterAndEncodeJpeg(
                    source = bitmap,
                    filter = filter,
                    includeSnapTimeStamp = includeTimestampSticker,
                    weatherBadgeText = weatherBadgeText,
                    lensStickerBitmap = lensStickerBitmap
                )
            }
            sendChatMessage(peerId = peerId, text = caption.trim(), imageBytes = jpegBytes)
            _feedbackMessage.value = "Photo envoyée !"
            onSent()
        }
    }

    fun toggleLike(postId: String) {
        viewModelScope.launch {
            val (updatedPost, liked) = repository.toggleLike(postId) ?: return@launch
            val ctrlPayload = JSONObject().apply {
                put("ctrl", "like_post")
                put("targetId", postId)
                put("liked", liked)
            }
            val audienceIds = updatedPost.audiencePeerId
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
            val p2pPeers = repository.getAllPeersOnce()
            for (peer in p2pPeers) {
                if (peer.isApproved && !peer.isBlocked && !peer.isGroup && peer.publicKeyBase64.isNotBlank()) {
                    val allowed = audienceIds.isEmpty() ||
                        peer.peerId in audienceIds ||
                        peer.peerId == updatedPost.authorId
                    if (allowed) {
                        p2pEngine.sendControlPacketToPeer(peer.peerId, ctrlPayload)
                    }
                }
            }
            federationManager.broadcastPostLikeToServers(updatedPost, liked)
        }
    }

    fun editPost(postId: String, newCaption: String) {
        viewModelScope.launch {
            val updated = repository.editFeedPost(postId, newCaption) ?: return@launch
            val ctrlPayload = JSONObject().apply {
                put("ctrl", "edit_post")
                put("targetId", postId)
                put("newCaption", updated.caption)
                put("ts", System.currentTimeMillis())
            }
            val audienceIds = updated.audiencePeerId
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
            val allPeers = repository.getAllPeersOnce()
            val p2pTargets = if (audienceIds.isEmpty()) {
                val hasImage = !updated.imagePath.isNullOrBlank() || !updated.remoteImageUrl.isNullOrBlank()
                allPeers.filter {
                    it.isApproved && !it.isBlocked && !it.isGroup &&
                        it.publicKeyBase64.isNotBlank() &&
                        (!hasImage || it.allowPhotos)
                }
            } else {
                audienceIds.flatMap { id ->
                    val target = allPeers.find { it.peerId == id } ?: repository.getPeerById(id)
                    when {
                        target == null || target.isBlocked || !target.isApproved -> emptyList()
                        target.isGroup -> repository.resolveGroupMemberPeers(target)
                        else -> listOf(target)
                    }
                }.distinctBy { it.peerId }
                    .filter { !it.isGroup && it.isApproved && !it.isBlocked && it.publicKeyBase64.isNotBlank() }
            }
            for (peer in p2pTargets) {
                p2pEngine.sendControlPacketToPeer(peer.peerId, ctrlPayload, queueIfOffline = true)
            }
            federationManager.broadcastEditPostToServers(updated)
            _feedbackMessage.value = "Publication modifiée"
        }
    }

    fun deletePost(postId: String) {
        viewModelScope.launch {
            val existing = repository.getPostById(postId)
            repository.deletePost(postId)
            val ctrlPayload = JSONObject().apply {
                put("ctrl", "delete_post")
                put("targetId", postId)
            }
            val p2pPeers = repository.getAllPeersOnce()
            for (peer in p2pPeers) {
                if (peer.isApproved && peer.allowPhotos && !peer.isGroup && peer.publicKeyBase64.isNotBlank()) {
                    p2pEngine.sendControlPacketToPeer(peer.peerId, ctrlPayload)
                }
            }
            val audiencePeers = existing?.audiencePeerId
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.mapNotNull { repository.getPeerById(it) }
                .orEmpty()
            federationManager.broadcastDeletePostToServers(postId, audiencePeers)
            _feedbackMessage.value = "Publication supprimée"
        }
    }

    private suspend fun resolveP2pTargetsForFeedAction(post: FeedPostEntity): List<PeerEntity> {
        val me = repository.getOrCreateIdentity()
        val allPeers = repository.getAllPeersOnce()
        val audienceIds = post.audiencePeerId
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val hasImage = !post.imagePath.isNullOrBlank() || !post.remoteImageUrl.isNullOrBlank()
        if (audienceIds.isEmpty()) {
            return allPeers.filter {
                it.isApproved && !it.isBlocked && !it.isGroup &&
                    it.publicKeyBase64.isNotBlank() &&
                    (!hasImage || it.allowPhotos)
            }
        }
        val isMine = post.authorId == me.peerId ||
            post.authorNostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
        return if (isMine) {
            audienceIds.flatMap { id ->
                val target = allPeers.find { it.peerId == id } ?: repository.getPeerById(id)
                when {
                    target == null || target.isBlocked || !target.isApproved -> emptyList()
                    target.isGroup -> repository.resolveGroupMemberPeers(target)
                    else -> listOf(target)
                }
            }.distinctBy { it.peerId }
                .filter { !it.isGroup && it.isApproved && !it.isBlocked && it.publicKeyBase64.isNotBlank() }
        } else {
            val firstPeer = allPeers.find { it.peerId == audienceIds.first() }
                ?: repository.getPeerById(audienceIds.first())
            if (firstPeer != null && firstPeer.isGroup && !firstPeer.isBlocked) {
                repository.resolveGroupMemberPeers(firstPeer)
                    .filter { !it.isGroup && it.isApproved && !it.isBlocked && it.publicKeyBase64.isNotBlank() }
            } else {
                allPeers.filter {
                    !it.isGroup && it.isApproved && !it.isBlocked &&
                        it.publicKeyBase64.isNotBlank() &&
                        (it.peerId == post.authorId ||
                            (!post.authorNostrPubHex.isNullOrBlank() &&
                                it.nostrPubHex.equals(post.authorNostrPubHex, ignoreCase = true)))
                }
            }
        }
    }

    private suspend fun resolvePrivateP2pTargetsForComment(
        post: FeedPostEntity,
        comment: PostCommentEntity? = null
    ): List<PeerEntity> {
        val me = repository.getOrCreateIdentity()
        val allPeers = repository.getAllPeersOnce()
        return allPeers.filter { peer ->
            if (peer.isGroup || !peer.isApproved || peer.isBlocked || peer.publicKeyBase64.isBlank()) {
                return@filter false
            }
            val matchesPostAuthor = peer.peerId == post.authorId ||
                (!post.authorNostrPubHex.isNullOrBlank() &&
                    peer.nostrPubHex.equals(post.authorNostrPubHex, ignoreCase = true))
            val matchesCommentAuthor = comment != null && (
                peer.peerId == comment.authorId ||
                    (!comment.authorNostrPubHex.isNullOrBlank() &&
                        peer.nostrPubHex.equals(comment.authorNostrPubHex, ignoreCase = true))
                )
            val isSelf = peer.peerId == me.peerId ||
                (me.nostrPublicKeyHex.isNotBlank() && peer.nostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true))
            !isSelf && (matchesPostAuthor || matchesCommentAuthor)
        }
    }

    fun addCommentToPost(postId: String, rawText: String) {
        if (rawText.isBlank()) return
        viewModelScope.launch {
            val me = repository.getOrCreateIdentity()
            val (post, comment) = repository.addLocalFeedComment(postId, rawText) ?: return@launch
            val isMyPost = post.authorId == me.peerId ||
                (!post.authorNostrPubHex.isNullOrBlank() &&
                    post.authorNostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true))

            if (isMyPost) {
                // Only sync full comment to my own other Nostr devices; broadcast count-only to audience
                federationManager.broadcastPostCommentToServers(post, comment)
                val countPayload = JSONObject().apply {
                    put("ctrl", "comment_count_post")
                    put("targetId", post.id)
                    put("count", post.commentsCount.coerceAtLeast(0))
                }
                for (peer in resolveP2pTargetsForFeedAction(post)) {
                    p2pEngine.sendControlPacketToPeer(peer.peerId, countPayload, queueIfOffline = true)
                }
                federationManager.broadcastCommentCountToServers(post, post.commentsCount)
            } else {
                // Private comment: send full content ONLY to the post author (+ my own Nostr devices)
                val ctrlPayload = JSONObject().apply {
                    put("ctrl", "comment_post")
                    put("id", comment.id)
                    put("postId", post.id)
                    put("text", comment.text)
                    put("ts", comment.timestamp)
                }
                for (peer in resolvePrivateP2pTargetsForComment(post)) {
                    p2pEngine.sendControlPacketToPeer(peer.peerId, ctrlPayload, queueIfOffline = true)
                }
                federationManager.broadcastPostCommentToServers(post, comment)
            }
        }
    }

    fun deleteCommentFromPost(postId: String, commentId: String) {
        viewModelScope.launch {
            val me = repository.getOrCreateIdentity()
            val post = repository.getPostById(postId) ?: return@launch
            val existingComment = repository.getCommentById(commentId)
            val actorKeys = buildSet {
                add(me.peerId)
                me.nostrPublicKeyHex.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            val deleted = repository.deleteFeedCommentIfAuthorized(commentId, actorKeys)
            if (!deleted) return@launch
            val ctrlPayload = JSONObject().apply {
                put("ctrl", "delete_comment_post")
                put("commentId", commentId)
                put("postId", postId)
            }
            for (peer in resolvePrivateP2pTargetsForComment(post, existingComment)) {
                p2pEngine.sendControlPacketToPeer(peer.peerId, ctrlPayload, queueIfOffline = true)
            }
            federationManager.broadcastDeleteCommentToServers(post, commentId, existingComment)
            _feedbackMessage.value = "Commentaire supprimé"
        }
    }

    // --- Voice Calls ---
    fun startCall(peer: PeerEntity) = callManager.startCall(peer)

    fun startMultiCall(peers: List<PeerEntity>, title: String? = null) =
        callManager.startMultiCall(peers, title)

    fun invitePeersToCall(peers: List<PeerEntity>) =
        callManager.invitePeersToCall(peers)

    fun startCallByPeerId(peerId: String) {
        viewModelScope.launch {
            val peer = repository.getPeerById(peerId)
            if (peer != null) {
                callManager.startCall(peer)
            }
        }
    }

    fun acceptCall(callId: String? = null) = callManager.acceptCall(callId)

    fun rejectCall(callId: String? = null) = callManager.rejectCall(callId)

    fun hangupCall(reason: String? = null) = callManager.hangupCall(reason)

    fun toggleCallMute() = callManager.toggleMute()

    fun toggleCallSpeaker() = callManager.toggleSpeaker()

    fun clearCallNotice() = callManager.clearNotice()

    companion object {
        fun formatAutoDeleteDuration(hours: Int): String = when (hours) {
            0 -> "Désactivé"
            24 -> "24 heures"
            48 -> "48 heures"
            168 -> "1 semaine"
            720 -> "1 mois"
            4320 -> "6 mois"
            8760 -> "1 an"
            else -> "$hours h"
        }
    }
}
