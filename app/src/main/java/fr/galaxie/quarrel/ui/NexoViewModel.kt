package fr.galaxie.quarrel.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import fr.galaxie.quarrel.data.local.PostSourceType
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.federation.AudioPlaybackDetector
import fr.galaxie.quarrel.federation.DiscordClient
import fr.galaxie.quarrel.federation.FederationManager
import fr.galaxie.quarrel.federation.FederationSyncState
import fr.galaxie.quarrel.federation.NostrDirectoryProfile
import fr.galaxie.quarrel.notifications.NexoNotificationHelper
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

class NexoViewModel(application: Application) : AndroidViewModel(application) {
    private val database = NexoDatabase.getInstance(application)
    private val identityStore = IdentityStore(application)
    private val repository = NexoRepository(application, database, identityStore)
    private val p2pEngine = P2pEngine(application, repository)
    private val federationManager = FederationManager(repository)

    val identity: StateFlow<LocalIdentity?> = repository.identityFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val savedAccounts: StateFlow<List<SavedAccountSummary>> = repository.savedAccountsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val canCancelAddAccount: StateFlow<Boolean> = repository.canCancelAddAccountFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val peers: StateFlow<List<PeerEntity>> = repository.approvedPeersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingServerPeers: StateFlow<List<PeerEntity>> = repository.pendingPeersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val blockedPeers: StateFlow<List<PeerEntity>> = repository.blockedPeersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val servers: StateFlow<List<ServerEntity>> = repository.serversFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val feedPosts: StateFlow<List<FeedPostEntity>> = repository.identityFlow
        .filterNotNull()
        .flatMapLatest { me ->
            repository.observeApprovedFriendsFeed(me.peerId, me.nostrPublicKeyHex)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allMessages: StateFlow<List<ChatMessageEntity>> = repository.allMessagesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingOutboxCount: StateFlow<Int> = repository.pendingOutboxCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val p2pStatus: StateFlow<P2pStatus> = p2pEngine.status
    val federationSyncState: StateFlow<FederationSyncState> = federationManager.syncState

    private val _isAppForeground = MutableStateFlow(false)
    private val _isMediaPlaying = MutableStateFlow(false)

    val isSelfOnline: StateFlow<Boolean> = combine(
        identity,
        _isAppForeground,
        p2pStatus,
        federationSyncState,
        _isMediaPlaying
    ) { me, fg, p2p, fed, media ->
        if (me?.isOnboarded != true) {
            false
        } else {
            val connectedInApp = fg && (fed.activeServerCount > 0 || p2p.isListening)
            connectedInApp || media
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _feedbackMessage = MutableStateFlow<String?>(null)
    val feedbackMessage: StateFlow<String?> = _feedbackMessage.asStateFlow()

    private val _handleSearchState = MutableStateFlow(HandleSearchUiState())
    val handleSearchState: StateFlow<HandleSearchUiState> = _handleSearchState.asStateFlow()

    private val _pendingChatReply = MutableStateFlow<PendingChatReply?>(null)
    val pendingChatReply: StateFlow<PendingChatReply?> = _pendingChatReply.asStateFlow()

    private var serverPollJob: Job? = null
    private var handleSearchJob: Job? = null
    private var lastObservedPeerId: String? = null

    init {
        NexoNotificationHelper.ensureChannels(application)
        viewModelScope.launch {
            repository.getOrCreateIdentity()
            repository.ensureDefaultFreeEncryptedServersSeeded()
            repository.pruneExpiredMessages()
        }
        viewModelScope.launch {
            isSelfOnline
                .collectLatest { onlineNow ->
                    val me = identity.value ?: return@collectLatest
                    if (me.isOnboarded && me.shareActivityStatus) {
                        broadcastCurrentPresence(me.activityType, me.activityDetail, onlineNow)
                    } else if (me.isOnboarded) {
                        broadcastCurrentPresence("", "", onlineNow)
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
                        p2pEngine.stop()
                        p2pEngine.start()
                        federationManager.syncAllServers()
                    }
                }
        }
    }

    fun onAppForeground() {
        _isAppForeground.value = true
        startP2p()
    }

    fun onAppBackground() {
        _isAppForeground.value = false
        val playback = AudioPlaybackDetector.detectPlayback(getApplication())
        _isMediaPlaying.value = playback.isPlaying
        viewModelScope.launch {
            val me = identity.value
            if (me?.isOnboarded == true) {
                if (playback.isPlaying && me.autoDetectAudioActivity) {
                    val encoded = ActivityType.encodeRichDetail(
                        appName = playback.suggestedAppLabel,
                        details = "",
                        state = "",
                        startedAt = playback.sessionStartedAt
                    )
                    repository.setActivityStatus(playback.suggestedActivityType, encoded)
                    broadcastCurrentPresence(playback.suggestedActivityType, encoded, true)
                } else {
                    broadcastCurrentPresence(
                        type = if (me.shareActivityStatus) me.activityType else "",
                        detail = if (me.shareActivityStatus) me.activityDetail else "",
                        isOnline = playback.isPlaying
                    )
                }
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
            federationManager.syncAllServers()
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
            federationManager.publishCloudVault()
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
                val peer = repository.getPeerById(peerId) ?: return@launch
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
        }
    }

    fun updateDisplayName(name: String) {
        viewModelScope.launch {
            repository.updateDisplayName(name)
            federationManager.publishMyHandleToServers(force = true)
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
            val compactBytes = repository.getMyCompactAvatarBytes()
            if (compactBytes != null) {
                federationManager.broadcastMyAvatarToApprovedPeers(compactBytes)
            }
            federationManager.publishMyHandleToServers(force = true)
            federationManager.publishCloudVault()
            _feedbackMessage.value = "Photo de profil mise à jour !"
        }
    }

    fun setActivityStatus(type: String, detail: String) {
        viewModelScope.launch {
            repository.setActivityStatus(type, detail)
            broadcastCurrentPresence(type, detail)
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
        isOnline: Boolean = isSelfOnline.value
    ) {
        val me = identity.value ?: return
        val shareAct = me.shareActivityStatus
        val finalType = if (shareAct) type else ""
        val finalDetail = if (shareAct) detail else ""
        federationManager.broadcastPresenceToApprovedPeers(finalType, finalDetail, isOnline)
        broadcastP2pControl(
            JSONObject().apply {
                put("ctrl", "presence")
                put("online", isOnline)
                put("activityType", finalType)
                put("activityDetail", finalDetail)
                put("ts", System.currentTimeMillis())
            }
        )
    }

    fun setShareActivityStatus(enabled: Boolean) {
        viewModelScope.launch {
            repository.setShareActivityStatus(enabled)
            val me = identity.value
            val type = if (enabled) (me?.activityType ?: "") else ""
            val detail = if (enabled) (me?.activityDetail ?: "") else ""
            val onlineNow = isSelfOnline.value
            federationManager.broadcastPresenceToApprovedPeers(type, detail, onlineNow)
            broadcastP2pControl(
                JSONObject().apply {
                    put("ctrl", "presence")
                    put("online", onlineNow)
                    put("activityType", type)
                    put("activityDetail", detail)
                    put("ts", System.currentTimeMillis())
                }
            )
            federationManager.publishCloudVault()
            _feedbackMessage.value = if (enabled) "Statut d’activité activé" else "Statut d’activité désactivé"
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
                refreshDiscordAndAudioActivity(showNotice = true)
            } else if (isAutoAudioPlaceholder(identity.value?.activityDetail.orEmpty())) {
                repository.setActivityStatus(ActivityType.NONE, "")
                broadcastCurrentPresence(ActivityType.NONE, "")
            }
            _feedbackMessage.value = if (enabled) {
                "Détection média Kizzy activée"
            } else {
                "Détection média désactivée"
            }
        }
    }

    fun refreshDiscordAndAudioActivity(showNotice: Boolean = false) {
        viewModelScope.launch {
            val me = identity.value ?: return@launch
            var updatedType: String? = null
            var updatedDetail: String? = null
            val playback = AudioPlaybackDetector.detectPlayback(getApplication())
            _isMediaPlaying.value = playback.isPlaying

            if (me.discordUserId.isNotBlank()) {
                val res = DiscordClient.fetchLanyardPresence(me.discordUserId)
                res.onSuccess { (profile, presence) ->
                    repository.setDiscordAccount(
                        userId = profile.userId,
                        username = profile.username,
                        accessToken = me.discordAccessToken,
                        status = presence.discordStatus
                    )
                    if (presence.activityType.isNotBlank()) {
                        updatedType = presence.activityType
                        updatedDetail = presence.activityDetail
                        if (ActivityType.isMediaActivity(presence.activityType) &&
                            presence.discordStatus != "offline"
                        ) {
                            _isMediaPlaying.value = true
                        }
                    }
                }
            }

            if (updatedType == null && me.autoDetectAudioActivity) {
                if (playback.isPlaying) {
                    val existingParts = ActivityType.parseRichDetail(me.activityDetail)
                    val hasManual = !isAutoAudioPlaceholder(me.activityDetail) &&
                        (existingParts.details.isNotBlank() || existingParts.appName.isNotBlank())
                    updatedType = if (hasManual && me.activityType.isNotBlank()) me.activityType else playback.suggestedActivityType
                    updatedDetail = if (hasManual) {
                        me.activityDetail
                    } else {
                        ActivityType.encodeRichDetail(
                            appName = playback.suggestedAppLabel,
                            details = "",
                            state = "",
                            startedAt = playback.sessionStartedAt
                        )
                    }
                } else if (isAutoAudioPlaceholder(me.activityDetail)) {
                    updatedType = ActivityType.NONE
                    updatedDetail = ""
                }
            }

            if (updatedType != null &&
                (updatedType != me.activityType || (updatedDetail ?: "") != me.activityDetail)
            ) {
                repository.setActivityStatus(updatedType!!, updatedDetail.orEmpty())
                broadcastCurrentPresence(updatedType!!, updatedDetail.orEmpty())
                if (showNotice) {
                    _feedbackMessage.value = if (updatedType!!.isBlank()) {
                        "Aucune lecture en cours"
                    } else {
                        "Activité Rich Presence synchronisée"
                    }
                }
            }
        }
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

    fun connectDiscordByUserId(userId: String) {
        val clean = userId.trim()
        if (clean.isBlank()) return
        viewModelScope.launch {
            val res = DiscordClient.fetchLanyardPresence(clean)
            res.onSuccess { (profile, presence) ->
                repository.setDiscordAccount(
                    userId = profile.userId,
                    username = profile.username,
                    accessToken = "",
                    status = presence.discordStatus
                )
                if (presence.activityType.isNotBlank()) {
                    repository.setActivityStatus(presence.activityType, presence.activityDetail)
                    broadcastCurrentPresence(presence.activityType, presence.activityDetail)
                }
                _feedbackMessage.value = "Discord relié : @${profile.username}"
            }.onFailure { err ->
                if (clean.matches(Regex("^\\d{15,22}$"))) {
                    repository.setDiscordAccount(
                        userId = clean,
                        username = "ID $clean",
                        accessToken = "",
                        status = "online"
                    )
                    _feedbackMessage.value = "ID Discord enregistré (synchro auto si ton profil est public sur Lanyard)"
                } else {
                    _feedbackMessage.value = err.message ?: "Identifiant Discord invalide"
                }
            }
        }
    }

    fun disconnectDiscord() {
        viewModelScope.launch {
            repository.clearDiscordAccount()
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
                federationManager.syncAllServers()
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
                federationManager.syncAllServers()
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

    fun openReplyFromFeedPost(
        post: FeedPostEntity,
        existingPeer: PeerEntity?,
        onNavigateToChat: (String) -> Unit
    ) {
        viewModelScope.launch {
            val targetPeerId = when {
                existingPeer != null -> existingPeer.peerId
                !post.authorNostrPubHex.isNullOrBlank() -> {
                    repository.addOrUpdateNostrContact(
                        pubHex = post.authorNostrPubHex,
                        displayName = post.authorName.takeIf { it.isNotBlank() },
                        handle = null,
                        isApproved = true
                    ).peerId
                }
                else -> post.authorId
            }

            val localImg = post.imagePath
                ?.takeIf { java.io.File(it).exists() }
                ?: repository.downloadUrlToMediaFile(post.remoteImageUrl)

            val preview = post.caption.trim()
                .ifBlank { if (localImg != null) "📷 Photo" else "Moment partagé" }
                .take(64)

            _pendingChatReply.value = PendingChatReply(
                peerId = targetPeerId,
                replyToId = post.id,
                previewText = preview,
                imagePath = localImg
            )
            onNavigateToChat(targetPeerId)
        }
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
            val (post, _) = repository.createLocalOrP2pFeedPost(
                caption = cleaned,
                imageBytes = null,
                filterName = null,
                sourceType = if (hasServers) PostSourceType.NOSTR else PostSourceType.P2P,
                targetAudiencePeers = targetPeers
            )
            p2pEngine.syncWithAllPeers()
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
            val (post, _) = repository.createLocalOrP2pFeedPost(
                caption = cleaned,
                imageBytes = jpegBytes,
                filterName = filterLabel,
                sourceType = if (hasServers) PostSourceType.NOSTR else PostSourceType.P2P,
                targetAudiencePeers = targetPeers
            )
            p2pEngine.syncWithAllPeers()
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
            }
            val p2pPeers = repository.getAllPeersOnce()
            for (peer in p2pPeers) {
                if (peer.isApproved && peer.allowPhotos && !peer.isGroup && peer.publicKeyBase64.isNotBlank()) {
                    p2pEngine.sendControlPacketToPeer(peer.peerId, ctrlPayload)
                }
            }
            federationManager.broadcastEditPostToServers(postId, updated.caption)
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
