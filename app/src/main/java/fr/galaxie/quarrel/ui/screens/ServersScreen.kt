package fr.galaxie.quarrel.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import fr.galaxie.quarrel.BuildConfig
import fr.galaxie.quarrel.R
import fr.galaxie.quarrel.camera.PhotoProcessor
import fr.galaxie.quarrel.crypto.KeyBackupCodec
import fr.galaxie.quarrel.data.identity.BiometricLockHelper
import fr.galaxie.quarrel.data.identity.CredentialManagerHelper
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.identity.SavedAccountSummary
import fr.galaxie.quarrel.data.local.ActivityType
import fr.galaxie.quarrel.data.local.GroupAutoAddPolicy
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.data.local.ServerStatus
import fr.galaxie.quarrel.data.local.ServerType
import fr.galaxie.quarrel.federation.DiscordClient
import fr.galaxie.quarrel.federation.FederationSyncState
import fr.galaxie.quarrel.notifications.NexoNotificationHelper
import fr.galaxie.quarrel.notifications.NexoNotificationListenerService
import fr.galaxie.quarrel.p2p.P2pStatus
import fr.galaxie.quarrel.ui.DiscordSyncUiState
import fr.galaxie.quarrel.ui.NexoViewModel
import fr.galaxie.quarrel.ui.components.ActivityCustomIcon
import fr.galaxie.quarrel.ui.components.ActivityRichCard
import fr.galaxie.quarrel.ui.components.ActivityStatusPill
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.components.StreakBadge
import fr.galaxie.quarrel.ui.components.activityAccentColor
import fr.galaxie.quarrel.ui.theme.AmberPulse
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.DiscordGreen
import fr.galaxie.quarrel.ui.theme.OlivePrimaryLight
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

private val SETTINGS_ACTIVITY_TYPES = listOf(
    ActivityType.NONE,
    ActivityType.GAMING,
    ActivityType.MUSIC,
    ActivityType.VIDEO,
    ActivityType.STREAMING,
    ActivityType.COMPETING,
    ActivityType.CHILL,
    ActivityType.WORK
)

private enum class SettingsSubMenu(val title: String) {
    HUB("Paramètres"),
    IDENTITE("Identité & Pseudo"),
    PROFIL("Profil & Activité"),
    CONFIDENTIALITE("Confidentialité"),
    NOTIFICATION("Notifications"),
    COMPTE("Compte")
}

@Composable
fun ServersScreen(
    identity: LocalIdentity?,
    isSelfOnline: Boolean,
    initialSubMenuName: String = "HUB",
    savedAccounts: List<SavedAccountSummary>,
    servers: List<ServerEntity>,
    approvedPeers: List<PeerEntity>,
    blockedPeers: List<PeerEntity>,
    pendingServerPeers: List<PeerEntity>,
    syncState: FederationSyncState,
    discordSyncState: DiscordSyncUiState = DiscordSyncUiState(),
    p2pStatus: P2pStatus,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onCheckHandleAvailability: (rawHandle: String, onResult: (Result<String>) -> Unit) -> Unit,
    onUpdateHandle: (rawHandle: String, onResult: (Result<String>) -> Unit) -> Unit,
    onSaveProfilePhoto: (Bitmap) -> Unit,
    onSwitchAccount: (String) -> Unit,
    onAddNewAccount: () -> Unit,
    onRemoveSavedAccount: (String) -> Unit,
    onLogoutToWelcome: () -> Unit,
    onSetAutoDeleteHours: (Int) -> Unit,
    onSetGroupAutoAddPolicy: (String) -> Unit,
    onToggleUseHandle: (Boolean) -> Unit,
    onSetAppLockPin: (String) -> Unit,
    onToggleAppLockBiometric: (Boolean) -> Unit,
    onDisableAppLock: () -> Unit,
    onToggleShareActivityStatus: (Boolean) -> Unit,
    onToggleShowStreaksAndScore: (Boolean) -> Unit,
    onToggleShareLocation: (Boolean) -> Unit,
    onToggleSharePreciseLocation: (Boolean) -> Unit,
    onToggleShowMapFeature: (Boolean) -> Unit,
    onToggleEnableExternalFilters: (Boolean) -> Unit,
    onTogglePublicDirectory: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleNotifyDirectChats: (Boolean) -> Unit,
    onToggleNotifyGroupChats: (Boolean) -> Unit,
    onToggleNotifyFriendPhotos: (Boolean) -> Unit,
    onToggleNotifyFriendRequests: (Boolean) -> Unit,
    onShowFeedback: (String) -> Unit,
    onAddNostrRelay: (String) -> Unit,
    onAddMastodonServer: (String) -> Unit,
    onToggleServerEnabled: (ServerEntity) -> Unit,
    onTestServer: (ServerEntity) -> Unit,
    onDeleteServer: (ServerEntity) -> Unit,
    onSyncAll: () -> Unit,
    onStartMastodonOAuth: (ServerEntity, (String) -> Unit) -> Unit,
    onConnectMastodonToken: (ServerEntity, String) -> Unit,
    onDisconnectMastodonAccount: (ServerEntity) -> Unit,
    onOpenAddFriend: () -> Unit,
    onOpenPeerProfile: (PeerEntity) -> Unit,
    onApproveServerPeer: (String) -> Unit,
    onRejectServerPeer: (String) -> Unit,
    onTogglePeerAllowPhotos: (peerId: String, allowPhotos: Boolean) -> Unit,
    onUnblockPeer: (peerId: String) -> Unit,
    onRemovePeer: (peerId: String) -> Unit,
    onSetActivityStatus: (type: String, detail: String) -> Unit = { _, _ -> },
    onSetRichActivityStatus: (type: String, appName: String, details: String, state: String, withTimer: Boolean) -> Unit = { _, _, _, _, _ -> },
    onToggleAutoDetectAudio: (Boolean) -> Unit = {},
    onConnectDiscordByUserId: (String) -> Unit = {},
    onRefreshDiscordAndAudio: () -> Unit = {},
    onDisconnectDiscord: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val resolvedInitialMenu = remember(initialSubMenuName) {
        SettingsSubMenu.entries.firstOrNull { it.name == initialSubMenuName } ?: SettingsSubMenu.HUB
    }
    var currentMenu by rememberSaveable(initialSubMenuName) { mutableStateOf(resolvedInitialMenu) }
    LaunchedEffect(resolvedInitialMenu) {
        currentMenu = resolvedInitialMenu
    }

    fun navigateUp() {
        val openedDirectly = resolvedInitialMenu != SettingsSubMenu.HUB && currentMenu == resolvedInitialMenu
        if (currentMenu != SettingsSubMenu.HUB && !openedDirectly) {
            currentMenu = SettingsSubMenu.HUB
        } else {
            onBack()
        }
    }

    BackHandler(onBack = ::navigateUp)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedType by remember { mutableStateOf(ServerType.NOSTR) }
    var serverUrlInput by remember { mutableStateOf("") }
    var authDialogServer by remember { mutableStateOf<ServerEntity?>(null) }
    var peerToRemove by remember { mutableStateOf<PeerEntity?>(null) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showDiscordDialog by remember { mutableStateOf(false) }
    var showAdvancedServers by remember { mutableStateOf(false) }
    var showNsec by remember { mutableStateOf(false) }
    var hasSystemNotifPerm by remember {
        mutableStateOf(NexoNotificationHelper.hasNotificationPermission(context))
    }
    var hasMediaListenerAccess by remember {
        mutableStateOf(NexoNotificationListenerService.isEnabled(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasSystemNotifPerm = NexoNotificationHelper.hasNotificationPermission(context)
                hasMediaListenerAccess = NexoNotificationListenerService.isEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var selectedActivityType by remember(identity?.activityType) {
        mutableStateOf(identity?.activityType ?: ActivityType.NONE)
    }
    var activityAppEdit by remember(identity?.activityDetail) {
        mutableStateOf(identity?.activityParts?.appName ?: "")
    }
    var activityDetailEdit by remember(identity?.activityDetail) {
        mutableStateOf(identity?.activityParts?.details ?: "")
    }
    var activityStateEdit by remember(identity?.activityDetail) {
        mutableStateOf(identity?.activityParts?.state ?: "")
    }
    var activityWithTimer by remember(identity?.activityDetail) {
        mutableStateOf((identity?.activityParts?.startedAt ?: 0L) > 0L || identity?.activityType == ActivityType.NONE)
    }

    val biometricAvailable = remember { BiometricLockHelper.isBiometricAvailable(context) }
    val friendPeers = remember(approvedPeers) { approvedPeers.filter { !it.isGroup } }
    val groupPeers = remember(approvedPeers) { approvedPeers.filter { it.isGroup } }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasSystemNotifPerm = granted || NexoNotificationHelper.hasNotificationPermission(context)
        if (granted) {
            onToggleNotifications(true)
        } else {
            onShowFeedback("Permission notification refusée dans les réglages Android.")
        }
    }

    val mediaNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasSystemNotifPerm = granted || NexoNotificationHelper.hasNotificationPermission(context)
        if (granted) {
            onToggleAutoDetectAudio(true)
            onRefreshDiscordAndAudio()
            onShowFeedback("Accès notifications autorisé • Détection audio activée")
        } else {
            onShowFeedback("Permission notification refusée. Tu peux l’activer dans les réglages Android.")
        }
    }

    val avatarGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching {
                        PhotoProcessor.decodeSampledBitmapFromUri(context, uri, 480, preferRgb565 = false)
                    }.getOrNull()
                }
                if (bmp != null) onSaveProfilePhoto(bmp)
                else onShowFeedback("Impossible de lire cette image.")
            }
        }
    }

    val avatarCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null) onSaveProfilePhoto(bmp)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) avatarCameraLauncher.launch(null)
        else onShowFeedback("Permission caméra requise pour prendre un selfie.")
    }

    val downloadKeyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val me = identity ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            runCatching {
                val content = KeyBackupCodec.formatBackupContent(
                    displayName = me.displayName,
                    nostrNsec = me.nostrNsec,
                    nostrNpub = me.nostrNpub,
                    handle = me.normalizedHandle
                )
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(StandardCharsets.UTF_8))
                }
            }.onSuccess {
                onShowFeedback("Fichier de clé téléchargé !")
            }.onFailure {
                onShowFeedback("Échec de l’enregistrement du fichier.")
            }
        }
    }

    val quickSuggestions = remember(selectedType) {
        if (selectedType == ServerType.NOSTR) {
            listOf("wss://nos.lol", "wss://relay.damus.io", "wss://relay.primal.net")
        } else {
            listOf("https://mastodon.social", "https://piaille.fr", "https://mamot.fr")
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "servers_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = ::navigateUp,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("settings_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Retour"
                            )
                        }
                        Text(
                            text = if (currentMenu == SettingsSubMenu.HUB) {
                                stringResource(R.string.servers_title)
                            } else {
                                currentMenu.title
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    IconButton(
                        onClick = onSyncAll,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("servers_sync_all_button")
                    ) {
                        if (syncState.isSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = SnapYellow
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Actualiser",
                                tint = SnapBlue
                            )
                        }
                    }
                }
            }

            when (currentMenu) {
                SettingsSubMenu.HUB -> {
                    if (identity != null) {
                        item(key = "hub_identity_banner") {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { currentMenu = SettingsSubMenu.IDENTITE }
                                    .testTag("settings_open_profile_card")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    PeerAvatar(
                                        name = identity.displayName,
                                        peerId = identity.peerId,
                                        avatarPath = identity.avatarPath,
                                        isOnline = isSelfOnline,
                                        presenceStatus = if (isSelfOnline) "online" else "offline",
                                        size = 50.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = identity.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (identity.normalizedHandle.isNotBlank()) {
                                                "@${identity.normalizedHandle} • Photo, pseudo et identité"
                                            } else {
                                                "Profil discret • Photo, pseudo et identité"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item(key = "hub_menu_profil") {
                        SettingsSubMenuCard(
                            icon = Icons.Filled.Person,
                            accent = SnapYellow,
                            title = "Profil & Activité",
                            subtitle = "Statut d’activité, Discord, flammes et affichage",
                            testTag = "settings_menu_profil",
                            onClick = { currentMenu = SettingsSubMenu.PROFIL }
                        )
                    }

                    item(key = "hub_menu_confidentialite") {
                        val policyLabel = when (identity?.groupAutoAddPolicy) {
                            GroupAutoAddPolicy.NOBODY -> "Personne"
                            GroupAutoAddPolicy.EVERYONE -> "Tout le monde"
                            else -> "Amis"
                        }
                        SettingsSubMenuCard(
                            icon = Icons.Filled.Shield,
                            accent = CyberEmerald,
                            title = "Confidentialité",
                            subtitle = "Groupes ($policyLabel) • ${blockedPeers.size} bloqué(s) • Verrouillage PIN",
                            testTag = "settings_menu_confidentialite",
                            onClick = { currentMenu = SettingsSubMenu.CONFIDENTIALITE }
                        )
                    }

                    item(key = "hub_menu_notification") {
                        val notifSummary = if (identity?.notificationsEnabled == false) {
                            "Notifications désactivées"
                        } else {
                            "Chats privés, groupes, nouvelles photos d’amis"
                        }
                        SettingsSubMenuCard(
                            icon = Icons.Filled.Notifications,
                            accent = SnapBlue,
                            title = "Notification",
                            subtitle = notifSummary,
                            testTag = "settings_menu_notification",
                            onClick = { currentMenu = SettingsSubMenu.NOTIFICATION }
                        )
                    }

                    item(key = "hub_menu_compte") {
                        SettingsSubMenuCard(
                            icon = Icons.Filled.SwapHoriz,
                            accent = AmberPulse,
                            title = "Compte",
                            subtitle = "${savedAccounts.size.coerceAtLeast(1)} compte(s) • Double compte, sauvegarde et serveurs",
                            testTag = "settings_menu_compte",
                            onClick = { currentMenu = SettingsSubMenu.COMPTE }
                        )
                    }

                    item(key = "about_quarrel_card") {
                        AboutQuarrelCard()
                    }
                }

                SettingsSubMenu.IDENTITE -> {
                    if (identity != null) {
                        item(key = "profil_identity_card") {
                            var pseudoEdit by remember(identity.displayName) { mutableStateOf(identity.displayName) }
                            var handleEdit by remember(identity.handle) { mutableStateOf(identity.normalizedHandle) }
                            var handleError by remember { mutableStateOf<String?>(null) }
                            var handleOk by remember { mutableStateOf<String?>(null) }
                            var isCheckingHandle by remember { mutableStateOf(false) }

                            LaunchedEffect(handleEdit, identity.normalizedHandle, identity.useHandle) {
                                handleError = null
                                handleOk = null
                                val trimmed = handleEdit.trim().removePrefix("@")
                                if (!identity.useHandle || trimmed.isBlank() || trimmed.equals(identity.normalizedHandle, ignoreCase = true)) {
                                    return@LaunchedEffect
                                }
                                delay(450L)
                                isCheckingHandle = true
                                onCheckHandleAvailability(trimmed) { res ->
                                    isCheckingHandle = false
                                    res.onSuccess { norm ->
                                        handleError = null
                                        handleOk = "Nom d’utilisateur « $norm » disponible"
                                    }.onFailure { err ->
                                        handleOk = null
                                        handleError = err.message ?: "Nom d’utilisateur déjà pris."
                                    }
                                }
                            }

                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        PeerAvatar(
                                            name = identity.displayName,
                                            peerId = identity.peerId,
                                            avatarPath = identity.avatarPath,
                                            isOnline = isSelfOnline,
                                            size = 56.dp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Photo et identité",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = if (identity.normalizedHandle.isNotBlank()) "@${identity.normalizedHandle}" else "Sans nom d’utilisateur",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = if (identity.normalizedHandle.isNotBlank()) OlivePrimaryLight else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                avatarGalleryLauncher.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            },
                                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize(),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp), tint = SnapBlue)
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Galerie", color = SnapBlue)
                                        }
                                        Button(
                                            onClick = {
                                                val granted = ContextCompat.checkSelfPermission(
                                                    context,
                                                    Manifest.permission.CAMERA
                                                ) == PackageManager.PERMISSION_GRANTED
                                                if (granted) avatarCameraLauncher.launch(null)
                                                else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                            },
                                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize(),
                                            shape = RoundedCornerShape(6.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = SnapYellow,
                                                contentColor = SnapYellowInk
                                            )
                                        ) {
                                            Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Selfie", fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = pseudoEdit,
                                            onValueChange = { if (it.length <= 28) pseudoEdit = it },
                                            label = { Text("Mon pseudo") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f),
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        IconButton(
                                            onClick = { onUpdateDisplayName(pseudoEdit) },
                                            modifier = Modifier
                                                .size(46.dp)
                                                .clip(CircleShape)
                                                .background(SnapYellow)
                                                .minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Edit,
                                                contentDescription = "Enregistrer le pseudo",
                                                tint = SnapYellowInk,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }

                                    FeatureToggleRow(
                                        title = "Nom d’utilisateur",
                                        subtitle = "Désactiver ou modifier libère immédiatement l’ancien nom",
                                        checked = identity.useHandle,
                                        testTag = "toggle_use_handle",
                                        onCheckedChange = onToggleUseHandle
                                    )

                                    if (identity.useHandle) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = handleEdit,
                                                onValueChange = {
                                                    if (it.length <= 25) {
                                                        handleEdit = it.removePrefix("@")
                                                        handleError = null
                                                        handleOk = null
                                                    }
                                                },
                                                label = { Text("Mon nom d’utilisateur") },
                                                singleLine = true,
                                                isError = handleError != null,
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(6.dp)
                                            )
                                            IconButton(
                                                enabled = !isCheckingHandle && handleEdit.isNotBlank(),
                                                onClick = {
                                                    isCheckingHandle = true
                                                    onUpdateHandle(handleEdit) { res ->
                                                        isCheckingHandle = false
                                                        res.onSuccess { norm ->
                                                            handleEdit = norm
                                                            handleError = null
                                                            handleOk = "Enregistré : $norm"
                                                        }.onFailure { err ->
                                                            handleOk = null
                                                            handleError = err.message ?: "Nom déjà pris"
                                                        }
                                                    }
                                                },
                                                modifier = Modifier
                                                    .size(46.dp)
                                                    .clip(CircleShape)
                                                    .background(SnapYellow)
                                                    .minimumInteractiveComponentSize()
                                            ) {
                                                if (isCheckingHandle) {
                                                    CircularProgressIndicator(
                                                        color = SnapYellowInk,
                                                        modifier = Modifier.size(18.dp),
                                                        strokeWidth = 2.dp
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Filled.Edit,
                                                        contentDescription = "Enregistrer nom d’utilisateur",
                                                        tint = SnapYellowInk,
                                                        modifier = Modifier.size(19.dp)
                                                    )
                                                }
                                            }
                                        }
                                        if (handleError != null) {
                                            Text(
                                                text = handleError!!,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = WarmCoral
                                            )
                                        } else if (handleOk != null) {
                                            Text(
                                                text = handleOk!!,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = CyberEmerald
                                            )
                                        }
                                    }

                                    FeatureToggleRow(
                                        title = "Trouvable dans la recherche",
                                        subtitle = "Désactivé = ajout uniquement par QR code ou lien",
                                        checked = identity.publicDirectoryEnabled && identity.useHandle,
                                        enabled = identity.useHandle,
                                        testTag = "toggle_public_directory",
                                        onCheckedChange = onTogglePublicDirectory
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsSubMenu.PROFIL -> {
                    if (identity != null) {
                        item(key = "profil_features_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Affichage & Fonctions du profil",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )

                                    FeatureToggleRow(
                                        title = "Partager mon statut d’activité",
                                        subtitle = "Musique, vidéo, jeux visible par tes amis",
                                        checked = identity.shareActivityStatus,
                                        testTag = "toggle_share_activity",
                                        onCheckedChange = onToggleShareActivityStatus
                                    )

                                    FeatureToggleRow(
                                        title = "Flammes 🔥 & Score",
                                        subtitle = "Compteurs de séries quotidiennes et score sur ton profil",
                                        checked = identity.showStreaksAndScore,
                                        testTag = "toggle_streaks_score",
                                        onCheckedChange = onToggleShowStreaksAndScore
                                    )

                                    FeatureToggleRow(
                                        title = "Onglet Carte",
                                        subtitle = "Carte interactive de tes amis",
                                        checked = identity.showMapFeature,
                                        testTag = "toggle_show_map",
                                        onCheckedChange = onToggleShowMapFeature
                                    )

                                    FeatureToggleRow(
                                        title = "Filtres météo & autocollants",
                                        subtitle = "Affiche la météo et des autocollants sur tes photos",
                                        checked = identity.enableExternalFilters,
                                        testTag = "toggle_external_filters",
                                        onCheckedChange = onToggleEnableExternalFilters
                                    )
                                }
                            }
                        }

                        item(key = "profil_activity_discord_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Statut d’activité & Discord",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        if (identity.activityType.isNotBlank()) {
                                            ActivityStatusPill(
                                                activityType = identity.activityType,
                                                activityDetail = identity.activityDetail,
                                                compact = true
                                            )
                                        }
                                    }

                                    if (identity.activityType.isNotBlank()) {
                                        ActivityRichCard(
                                            activityType = identity.activityType,
                                            activityDetail = identity.activityDetail
                                        )
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SETTINGS_ACTIVITY_TYPES.forEach { type ->
                                            val selected = selectedActivityType == type
                                            val accent = if (type == ActivityType.NONE) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                activityAccentColor(type)
                                            }
                                            FilterChip(
                                                selected = selected,
                                                onClick = {
                                                    selectedActivityType = type
                                                    if (type == ActivityType.NONE) {
                                                        activityAppEdit = ""
                                                        activityDetailEdit = ""
                                                        activityStateEdit = ""
                                                        onSetActivityStatus(ActivityType.NONE, "")
                                                    }
                                                },
                                                leadingIcon = if (type != ActivityType.NONE) {
                                                    {
                                                        ActivityCustomIcon(
                                                            activityType = type,
                                                            size = 16.dp,
                                                            tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                } else null,
                                                label = { Text(ActivityType.label(type)) },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = accent.copy(alpha = 0.2f),
                                                    selectedLabelColor = accent
                                                ),
                                                modifier = Modifier.testTag("activity_chip_${type.ifBlank { "none" }}")
                                            )
                                        }
                                    }

                                    if (selectedActivityType != ActivityType.NONE) {
                                        OutlinedTextField(
                                            value = activityAppEdit,
                                            onValueChange = { if (it.length <= 40) activityAppEdit = it },
                                            label = { Text("Application / Jeu (ex : Spotify, Minecraft…)") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("activity_app_input"),
                                            shape = RoundedCornerShape(6.dp)
                                        )

                                        OutlinedTextField(
                                            value = activityDetailEdit,
                                            onValueChange = { if (it.length <= 64) activityDetailEdit = it },
                                            label = { Text("Titre / Activité (détails)") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("activity_detail_input"),
                                            shape = RoundedCornerShape(6.dp)
                                        )

                                        OutlinedTextField(
                                            value = activityStateEdit,
                                            onValueChange = { if (it.length <= 56) activityStateEdit = it },
                                            label = { Text("Artiste, mode ou état (optionnel)") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("activity_state_input"),
                                            shape = RoundedCornerShape(6.dp)
                                        )

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Chrono en direct (timestamps)",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = "Affiche le temps écoulé comme Kizzy / Discord",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Switch(
                                                checked = activityWithTimer,
                                                onCheckedChange = { activityWithTimer = it },
                                                colors = SwitchDefaults.colors(
                                                    checkedTrackColor = SnapBlue,
                                                    checkedThumbColor = SnapYellowInk
                                                )
                                            )
                                        }

                                        val mediaPresets = when (selectedActivityType) {
                                            ActivityType.MUSIC -> listOf("Spotify", "Apple Music", "Deezer", "YouTube Music")
                                            ActivityType.VIDEO -> listOf("YouTube", "Netflix", "Twitch", "Crunchyroll")
                                            ActivityType.GAMING -> listOf("Minecraft", "Valorant", "Fortnite", "GTA V")
                                            ActivityType.STREAMING -> listOf("Twitch", "YouTube Live", "Kick")
                                            ActivityType.COMPETING -> listOf("Tournoi", "Classé", "Clash")
                                            else -> emptyList()
                                        }
                                        if (mediaPresets.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                mediaPresets.forEach { preset ->
                                                    FilterChip(
                                                        selected = activityAppEdit.equals(preset, ignoreCase = true),
                                                        onClick = {
                                                            activityAppEdit = preset
                                                            onSetRichActivityStatus(
                                                                selectedActivityType,
                                                                preset,
                                                                activityDetailEdit,
                                                                activityStateEdit,
                                                                activityWithTimer
                                                            )
                                                        },
                                                        label = { Text(preset, style = MaterialTheme.typography.labelSmall) }
                                                    )
                                                }
                                            }
                                        }

                                        Button(
                                            onClick = {
                                                onSetRichActivityStatus(
                                                    selectedActivityType,
                                                    activityAppEdit,
                                                    activityDetailEdit,
                                                    activityStateEdit,
                                                    activityWithTimer
                                                )
                                            },
                                            shape = RoundedCornerShape(6.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = SnapYellow,
                                                contentColor = SnapYellowInk
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("save_activity_button")
                                        ) {
                                            Text("Appliquer le statut d’activité", fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "Visible par mes amis",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = if (identity.shareActivityStatus) {
                                                        "Tes amis voient ton activité en cours"
                                                    } else {
                                                        "Masqué : toi seul vois l’activité détectée"
                                                    },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (identity.shareActivityStatus) DiscordGreen else WarmCoral
                                                )
                                            }
                                            Switch(
                                                checked = identity.shareActivityStatus,
                                                onCheckedChange = onToggleShareActivityStatus,
                                                colors = SwitchDefaults.colors(
                                                    checkedTrackColor = SnapBlue,
                                                    checkedThumbColor = SnapYellowInk
                                                ),
                                                modifier = Modifier.testTag("settings_activity_card_share_switch")
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.MusicNote,
                                                    contentDescription = null,
                                                    tint = DiscordGreen,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Column {
                                                    Text(
                                                        text = "Détection auto média & jeux",
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    Text(
                                                        text = "Met à jour ton statut et te met en ligne pendant la lecture",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            Switch(
                                                checked = identity.autoDetectAudioActivity,
                                                onCheckedChange = onToggleAutoDetectAudio,
                                                colors = SwitchDefaults.colors(
                                                    checkedTrackColor = DiscordGreen,
                                                    checkedThumbColor = SnapYellowInk
                                                ),
                                                modifier = Modifier.testTag("settings_auto_audio_switch")
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Notifications,
                                                    contentDescription = null,
                                                    tint = if (hasMediaListenerAccess) DiscordGreen else SnapYellow,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "Détection titre, artiste & app (Android)",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Text(
                                                text = if (hasMediaListenerAccess) {
                                                    "Accès actif : Spotify, YouTube, Deezer, Twitch et tes jeux mobiles s'affichent automatiquement en direct."
                                                } else {
                                                    "Autorise l'accès aux notifications pour lire automatiquement le titre, l'artiste et l'application en cours (Spotify, YouTube, Deezer...)."
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    if (!hasMediaListenerAccess) {
                                                        runCatching {
                                                            context.startActivity(
                                                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                                            )
                                                        }.onFailure {
                                                            runCatching {
                                                                context.startActivity(
                                                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                                    }
                                                                )
                                                            }
                                                        }
                                                    } else {
                                                        onToggleAutoDetectAudio(true)
                                                        onRefreshDiscordAndAudio()
                                                        onShowFeedback("Détection d’activité Android synchronisée")
                                                    }
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("settings_notification_access_button"),
                                                shape = RoundedCornerShape(6.dp),
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (hasMediaListenerAccess) DiscordGreen.copy(alpha = 0.7f) else SnapYellow.copy(alpha = 0.7f)
                                                )
                                            ) {
                                                Text(
                                                    text = if (hasMediaListenerAccess) {
                                                        "Accès actif • Détecter maintenant"
                                                    } else {
                                                        "Activer la détection média Android"
                                                    },
                                                    color = if (hasMediaListenerAccess) DiscordGreen else SnapYellow,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }

                                    val hasDiscordLinked = identity.discordUserId.isNotBlank() || identity.discordUsername.isNotBlank()
                                    val openLanyardServer = {
                                        runCatching {
                                            context.startActivity(
                                                Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse("https://discord.gg/lanyard")
                                                )
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = Color(0xFF5865F2).copy(alpha = 0.14f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.SportsEsports,
                                                        contentDescription = null,
                                                        tint = Color(0xFF7983F5),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                    Column {
                                                        Text(
                                                            text = when {
                                                                identity.discordUsername.isNotBlank() -> "Discord : @${identity.discordUsername}"
                                                                identity.discordUserId.isNotBlank() -> "Discord : ${identity.discordUserId}"
                                                                else -> "Ajouter un compte Discord"
                                                            },
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onSurface
                                                        )
                                                        Text(
                                                            text = when {
                                                                identity.discordUserId.isNotBlank() -> {
                                                                    val statusLabel = DiscordClient.formatStatusLabel(identity.discordStatus)
                                                                    discordSyncState.statusMessage ?: "Statut : $statusLabel • Synchro Lanyard active"
                                                                }
                                                                identity.discordUsername.isNotBlank() -> {
                                                                    discordSyncState.statusMessage ?: "Pseudo enregistré • Ajoute ton ID Discord + rejoins Lanyard pour le statut en direct"
                                                                }
                                                                else -> "Entre ton nom d’utilisateur ou ID Discord et rejoins Lanyard pour afficher ton activité en direct"
                                                            },
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }

                                                if (identity.discordUserId.isNotBlank()) {
                                                    IconButton(
                                                        onClick = onRefreshDiscordAndAudio,
                                                        modifier = Modifier.minimumInteractiveComponentSize()
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.Refresh,
                                                            contentDescription = "Synchroniser Discord",
                                                            tint = Color(0xFF7983F5)
                                                        )
                                                    }
                                                }
                                            }

                                            if (hasDiscordLinked) {
                                                if (identity.discordUserId.isBlank() || discordSyncState.needsLanyardJoin) {
                                                    Surface(
                                                        shape = RoundedCornerShape(4.dp),
                                                        color = AmberPulse.copy(alpha = 0.14f),
                                                        modifier = Modifier.fillMaxWidth()
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(10.dp),
                                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                                        ) {
                                                            Text(
                                                                text = if (identity.discordUserId.isBlank()) {
                                                                    "Pseudo @${identity.discordUsername} enregistré. Pour détecter ton statut Discord en direct via Lanyard, ajoute ton ID Discord (17-20 chiffres) et rejoins le serveur Lanyard."
                                                                } else {
                                                                    "Rejoins le serveur discord.gg/lanyard avec ce compte Discord pour activer la détection en direct, puis appuie sur Synchroniser."
                                                                },
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.onSurface
                                                            )
                                                            Row(
                                                                modifier = Modifier.fillMaxWidth(),
                                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                            ) {
                                                                Button(
                                                                    onClick = { openLanyardServer() },
                                                                    modifier = Modifier
                                                                        .weight(1f)
                                                                        .minimumInteractiveComponentSize()
                                                                        .testTag("settings_discord_lanyard_button"),
                                                                    shape = RoundedCornerShape(6.dp),
                                                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5865F2))
                                                                ) {
                                                                    Icon(
                                                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                                        contentDescription = null,
                                                                        tint = Color.White,
                                                                        modifier = Modifier.size(15.dp)
                                                                    )
                                                                    Spacer(modifier = Modifier.width(5.dp))
                                                                    Text("Serveur Lanyard", color = Color.White, fontWeight = FontWeight.Bold)
                                                                }
                                                                if (identity.discordUserId.isBlank()) {
                                                                    OutlinedButton(
                                                                        onClick = { showDiscordDialog = true },
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .minimumInteractiveComponentSize(),
                                                                        shape = RoundedCornerShape(6.dp)
                                                                    ) {
                                                                        Text("Ajouter ID")
                                                                    }
                                                                } else {
                                                                    OutlinedButton(
                                                                        onClick = onRefreshDiscordAndAudio,
                                                                        modifier = Modifier
                                                                            .weight(1f)
                                                                            .minimumInteractiveComponentSize(),
                                                                        shape = RoundedCornerShape(6.dp)
                                                                    ) {
                                                                        Text("Synchroniser")
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    OutlinedButton(
                                                        onClick = { showDiscordDialog = true },
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .minimumInteractiveComponentSize()
                                                            .testTag("settings_discord_edit_button"),
                                                        shape = RoundedCornerShape(6.dp),
                                                        border = BorderStroke(1.dp, Color(0xFF5865F2).copy(alpha = 0.65f))
                                                    ) {
                                                        Text("Modifier", color = Color(0xFF9AA3FF))
                                                    }
                                                    OutlinedButton(
                                                        onClick = onDisconnectDiscord,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .minimumInteractiveComponentSize()
                                                            .testTag("settings_discord_disconnect_button"),
                                                        shape = RoundedCornerShape(6.dp),
                                                        border = BorderStroke(1.dp, WarmCoral.copy(alpha = 0.5f))
                                                    ) {
                                                        Text("Déconnecter", color = WarmCoral)
                                                    }
                                                }
                                            } else {
                                                Column(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Button(
                                                        onClick = { showDiscordDialog = true },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .minimumInteractiveComponentSize()
                                                            .testTag("settings_discord_connect_button"),
                                                        shape = RoundedCornerShape(6.dp),
                                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5865F2))
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.SportsEsports,
                                                            contentDescription = null,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(
                                                            text = "Nom d'utilisateur ou ID Discord",
                                                            color = Color.White,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                    OutlinedButton(
                                                        onClick = { openLanyardServer() },
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .minimumInteractiveComponentSize()
                                                            .testTag("settings_discord_lanyard_button"),
                                                        shape = RoundedCornerShape(6.dp),
                                                        border = BorderStroke(1.dp, Color(0xFF5865F2))
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                            contentDescription = null,
                                                            tint = Color(0xFF9AA3FF),
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text(
                                                            text = "Rejoindre le serveur Lanyard",
                                                            color = Color(0xFF9AA3FF),
                                                            fontWeight = FontWeight.SemiBold
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSubMenu.CONFIDENTIALITE -> {
                    if (identity != null) {
                        item(key = "privacy_e2ee_banner") {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = CyberEmerald.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Protection active : messages et photos chiffrés de bout en bout, métadonnées EXIF retirées automatiquement.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CyberEmerald,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }

                        item(key = "group_autoadd_policy_card") {
                            val policyOptions = listOf(
                                Triple(GroupAutoAddPolicy.NOBODY, "Personne", "Personne ne peut t’ajouter automatiquement à un groupe"),
                                Triple(GroupAutoAddPolicy.FRIENDS, "Amis (par défaut)", "Uniquement tes amis validés peuvent t’ajouter"),
                                Triple(GroupAutoAddPolicy.EVERYONE, "Tout le monde", "Tous les utilisateurs Quarrel peuvent t’ajouter")
                            )
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(SnapBlue.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.GroupAdd,
                                                contentDescription = null,
                                                tint = SnapBlue,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Ajout automatique aux groupes",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Qui peut t’ajouter directement dans un groupe",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    policyOptions.forEach { (value, label, description) ->
                                        val selected = identity.groupAutoAddPolicy == value
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (selected) SnapYellow.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                            border = if (selected) BorderStroke(1.dp, SnapYellow.copy(alpha = 0.7f)) else null,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable { onSetGroupAutoAddPolicy(value) }
                                                .testTag("group_autoadd_$value")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                                    Text(
                                                        text = label,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                                        color = if (selected) SnapYellow else MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = description,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (selected) {
                                                    Icon(
                                                        imageVector = Icons.Filled.CheckCircle,
                                                        contentDescription = "Sélectionné",
                                                        tint = SnapYellow,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "blocked_users_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(WarmCoral.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Block,
                                                contentDescription = null,
                                                tint = WarmCoral,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Utilisateurs bloqués (${blockedPeers.size})",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Les personnes bloquées ne peuvent ni t’écrire ni voir tes photos",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    if (blockedPeers.isEmpty()) {
                                        Text(
                                            text = "Aucun utilisateur bloqué pour le moment.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        blockedPeers.forEach { blocked ->
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        PeerAvatar(
                                                            name = blocked.displayName,
                                                            peerId = blocked.peerId,
                                                            avatarPath = blocked.avatarPath,
                                                            size = 36.dp
                                                        )
                                                        Spacer(modifier = Modifier.width(10.dp))
                                                        Text(
                                                            text = blocked.displayName,
                                                            style = MaterialTheme.typography.titleSmall,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    TextButton(
                                                        onClick = { onUnblockPeer(blocked.peerId) },
                                                        modifier = Modifier.testTag("unblock_peer_${blocked.peerId}")
                                                    ) {
                                                        Text("Débloquer", color = CyberEmerald, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "app_lock_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(38.dp)
                                                    .clip(CircleShape)
                                                    .background(SnapBlue.copy(alpha = 0.16f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Lock,
                                                    contentDescription = null,
                                                    tint = SnapBlue,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column {
                                                Text(
                                                    text = "Verrouillage de l’application",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = if (identity.isAppLockEnabled) {
                                                        "Code PIN ou biométrie requis à l’ouverture"
                                                    } else {
                                                        "Protège tes discussions par code ou biométrie"
                                                    },
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Switch(
                                            checked = identity.isAppLockEnabled,
                                            onCheckedChange = { enabled ->
                                                if (enabled) showPinDialog = true else onDisableAppLock()
                                            },
                                            colors = SwitchDefaults.colors(
                                                checkedTrackColor = SnapYellow,
                                                checkedThumbColor = SnapYellowInk
                                            ),
                                            modifier = Modifier.testTag("settings_app_lock_switch")
                                        )
                                    }

                                    if (identity.isAppLockEnabled || biometricAvailable) {
                                        if (biometricAvailable) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Fingerprint,
                                                        contentDescription = null,
                                                        tint = CyberEmerald,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        text = "Déverrouillage biométrique",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                }
                                                Switch(
                                                    checked = identity.appLockBiometricEnabled,
                                                    onCheckedChange = onToggleAppLockBiometric,
                                                    colors = SwitchDefaults.colors(
                                                        checkedTrackColor = SnapYellow,
                                                        checkedThumbColor = SnapYellowInk
                                                    ),
                                                    modifier = Modifier.testTag("settings_biometric_switch")
                                                )
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { showPinDialog = true },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .minimumInteractiveComponentSize()
                                                .testTag("settings_change_pin_button"),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                if (identity.appLockPinHash.isNotBlank()) "Modifier le code PIN"
                                                else "Définir un code PIN (4 chiffres)"
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "auto_delete_card") {
                            val retentionOptions = listOf(
                                0 to "Jamais",
                                24 to "24h",
                                48 to "48h",
                                168 to "1 sem",
                                720 to "1 mois",
                                4320 to "6 mois",
                                8760 to "1 an"
                            )
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(SnapBlue.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Schedule,
                                                contentDescription = null,
                                                tint = SnapBlue,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Suppression automatique",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Actuel : ${NexoViewModel.formatAutoDeleteDuration(identity.autoDeleteHours)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = SnapBlue
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        retentionOptions.forEach { (hours, label) ->
                                            val selected = identity.autoDeleteHours == hours
                                            FilterChip(
                                                selected = selected,
                                                onClick = { onSetAutoDeleteHours(hours) },
                                                label = {
                                                    Text(
                                                        text = label,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                                    )
                                                },
                                                colors = FilterChipDefaults.filterChipColors(
                                                    selectedContainerColor = SnapYellow,
                                                    selectedLabelColor = SnapYellowInk
                                                ),
                                                modifier = Modifier.testTag("auto_delete_chip_$hours")
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "location_privacy_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "Localisation",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    FeatureToggleRow(
                                        title = "Partager ma position",
                                        subtitle = "Désactivé = position masquée sur la carte",
                                        checked = identity.shareLocation,
                                        enabled = identity.showMapFeature,
                                        testTag = "toggle_share_location",
                                        onCheckedChange = onToggleShareLocation
                                    )
                                    FeatureToggleRow(
                                        title = "Localisation précise (GPS)",
                                        subtitle = "Activé = position GPS exacte • Désactivé = ville approximative",
                                        checked = identity.sharePreciseLocation && identity.shareLocation,
                                        enabled = identity.showMapFeature && identity.shareLocation,
                                        testTag = "toggle_share_precise_location",
                                        onCheckedChange = onToggleSharePreciseLocation
                                    )
                                }
                            }
                        }

                        item(key = "friends_access_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Visibilité de mes contenus (${friendPeers.size})" +
                                                    if (groupPeers.isNotEmpty()) " • ${groupPeers.size} groupe(s)" else "",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Choisis qui peut voir tes photos dans Amis.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        TextButton(
                                            onClick = onOpenAddFriend,
                                            modifier = Modifier.testTag("servers_add_friend_button")
                                        ) {
                                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp), tint = SnapBlue)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Ajouter", color = SnapBlue)
                                        }
                                    }

                                    if (pendingServerPeers.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = SnapYellow.copy(alpha = 0.14f),
                                            border = BorderStroke(1.dp, SnapYellow),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable(onClick = onOpenAddFriend)
                                                .testTag("settings_pending_requests_link")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = "${pendingServerPeers.size} demande(s) d'ami en attente",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                Text(
                                                    text = "Voir",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = SnapYellow
                                                )
                                            }
                                        }
                                    }

                                    if (friendPeers.isEmpty()) {
                                        Text(
                                            text = "Aucun ami ajouté pour le moment.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        friendPeers.forEach { peer ->
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        PeerAvatar(
                                                            name = peer.displayName,
                                                            peerId = peer.peerId,
                                                            avatarPath = peer.avatarPath,
                                                            size = 38.dp,
                                                            isOnline = peer.isOnline,
                                                            onClick = { onOpenPeerProfile(peer) }
                                                        )
                                                        Spacer(modifier = Modifier.width(10.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                Text(
                                                                    text = peer.displayName,
                                                                    style = MaterialTheme.typography.titleSmall,
                                                                    color = MaterialTheme.colorScheme.onSurface,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis
                                                                )
                                                                Spacer(modifier = Modifier.width(4.dp))
                                                                Icon(
                                                                    imageVector = Icons.Filled.CheckCircle,
                                                                    contentDescription = "Ami validé",
                                                                    tint = CyberEmerald,
                                                                    modifier = Modifier.size(14.dp)
                                                                )
                                                                if (identity.showStreaksAndScore && peer.streakCount > 0) {
                                                                    Spacer(modifier = Modifier.width(6.dp))
                                                                    StreakBadge(streakCount = peer.streakCount)
                                                                }
                                                            }
                                                            Text(
                                                                text = if (peer.allowPhotos) {
                                                                    "Photos visibles • Chat actif"
                                                                } else {
                                                                    "Photos masquées • Chat toujours actif"
                                                                },
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = if (peer.allowPhotos) MaterialTheme.colorScheme.onSurfaceVariant else AmberPulse,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }

                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        IconButton(
                                                            onClick = { onTogglePeerAllowPhotos(peer.peerId, !peer.allowPhotos) },
                                                            modifier = Modifier
                                                                .minimumInteractiveComponentSize()
                                                                .testTag("peer_allow_photos_${peer.peerId}")
                                                        ) {
                                                            Icon(
                                                                imageVector = if (peer.allowPhotos) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                                                contentDescription = if (peer.allowPhotos) "Masquer mes photos" else "Autoriser mes photos",
                                                                tint = if (peer.allowPhotos) CyberEmerald else AmberPulse,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        }
                                                        IconButton(
                                                            onClick = { peerToRemove = peer },
                                                            modifier = Modifier
                                                                .minimumInteractiveComponentSize()
                                                                .testTag("peer_remove_${peer.peerId}")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.DeleteOutline,
                                                                contentDescription = "Supprimer ami",
                                                                tint = WarmCoral,
                                                                modifier = Modifier.size(20.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsSubMenu.NOTIFICATION -> {
                    item(key = "notifications_master_card") {
                        Card(
                            shape = RoundedCornerShape(6.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(SnapYellow.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Notifications,
                                                contentDescription = null,
                                                tint = SnapYellow,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Toutes les notifications",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Active ou coupe toutes les alertes Quarrel",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = identity?.notificationsEnabled ?: true,
                                        onCheckedChange = { enabled ->
                                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasSystemNotifPerm) {
                                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                onToggleNotifications(enabled)
                                            }
                                        },
                                        colors = SwitchDefaults.colors(
                                            checkedTrackColor = SnapYellow,
                                            checkedThumbColor = SnapYellowInk
                                        ),
                                        modifier = Modifier.testTag("settings_notifications_switch")
                                    )
                                }

                                if (!hasSystemNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    OutlinedButton(
                                        onClick = {
                                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text("Autoriser les notifications Android")
                                    }
                                }

                                HorizontalDivider()

                                val masterEnabled = identity?.notificationsEnabled ?: true
                                FeatureToggleRow(
                                    title = "Messages privés (Chats)",
                                    subtitle = "Nouveaux messages et photos en discussion privée",
                                    checked = (identity?.notifyDirectChats ?: true) && masterEnabled,
                                    enabled = masterEnabled,
                                    testTag = "settings_notify_direct_chats",
                                    onCheckedChange = onToggleNotifyDirectChats
                                )
                                FeatureToggleRow(
                                    title = "Messages de groupe",
                                    subtitle = "Messages, photos et nouveaux groupes",
                                    checked = (identity?.notifyGroupChats ?: true) && masterEnabled,
                                    enabled = masterEnabled,
                                    testTag = "settings_notify_group_chats",
                                    onCheckedChange = onToggleNotifyGroupChats
                                )
                                FeatureToggleRow(
                                    title = "Nouvelles photos d’amis",
                                    subtitle = "Publications partagées dans l’onglet Amis",
                                    checked = (identity?.notifyFriendPhotos ?: true) && masterEnabled,
                                    enabled = masterEnabled,
                                    testTag = "settings_notify_friend_photos",
                                    onCheckedChange = onToggleNotifyFriendPhotos
                                )
                                FeatureToggleRow(
                                    title = "Demandes d’amis",
                                    subtitle = "Invitations et validations d’ajout",
                                    checked = (identity?.notifyFriendRequests ?: true) && masterEnabled,
                                    enabled = masterEnabled,
                                    testTag = "settings_notify_friend_requests",
                                    onCheckedChange = onToggleNotifyFriendRequests
                                )
                            }
                        }
                    }
                }

                SettingsSubMenu.COMPTE -> {
                    if (identity != null) {
                        item(key = "accounts_switcher_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(SnapYellow.copy(alpha = 0.16f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.SwapHoriz,
                                                contentDescription = null,
                                                tint = SnapYellow,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = "Comptes & Double compte (${savedAccounts.size.coerceAtLeast(1)})",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "Bascule entre plusieurs comptes sans perdre tes discussions",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    savedAccounts.forEach { acct ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (acct.isActive) {
                                                SnapYellow.copy(alpha = 0.14f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                            },
                                            border = if (acct.isActive) BorderStroke(1.dp, SnapYellow.copy(alpha = 0.65f)) else null,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(6.dp))
                                                .clickable(enabled = !acct.isActive) { onSwitchAccount(acct.accountId) }
                                                .testTag("switch_account_${acct.accountId}")
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    PeerAvatar(
                                                        name = acct.displayName,
                                                        peerId = acct.accountId,
                                                        avatarPath = acct.avatarPath,
                                                        size = 38.dp
                                                    )
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = acct.displayName,
                                                            style = MaterialTheme.typography.titleSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = acct.displayHandle.removePrefix("@").ifBlank { "Sans nom d’utilisateur" },
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }

                                                if (acct.isActive) {
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = CyberEmerald.copy(alpha = 0.18f)
                                                    ) {
                                                        Text(
                                                            text = "Actif",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = CyberEmerald,
                                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                        )
                                                    }
                                                } else {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            text = "Basculer",
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = SnapBlue
                                                        )
                                                        IconButton(
                                                            onClick = { onRemoveSavedAccount(acct.accountId) },
                                                            modifier = Modifier
                                                                .minimumInteractiveComponentSize()
                                                                .testTag("remove_saved_account_${acct.accountId}")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Filled.DeleteOutline,
                                                                contentDescription = "Retirer ce compte",
                                                                tint = WarmCoral,
                                                                modifier = Modifier.size(18.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    OutlinedButton(
                                        onClick = onAddNewAccount,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("settings_add_account_button"),
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, SnapYellow.copy(alpha = 0.7f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PersonAdd,
                                            contentDescription = null,
                                            tint = SnapYellow,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Ajouter ou connecter un autre compte",
                                            color = SnapYellow,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "account_sync_backup_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Filled.CloudDone,
                                            contentDescription = null,
                                            tint = CyberEmerald,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Synchronisation & Sauvegarde",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = CyberEmerald.copy(alpha = 0.12f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "Tes amis, groupes, messages, photos et réglages sont sauvegardés de façon chiffrée pour les retrouver sur tout autre appareil.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CyberEmerald,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Key,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = if (showNsec) identity.nostrNsec else "Clé secrète : ••••••••••••",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Row {
                                            IconButton(onClick = { showNsec = !showNsec }) {
                                                Icon(
                                                    imageVector = if (showNsec) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                                    contentDescription = "Afficher ou masquer clé secrète",
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                    clipboard.setPrimaryClip(ClipData.newPlainText("Clé secrète Quarrel", identity.nostrNsec))
                                                    onShowFeedback("Clé secrète copiée")
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.ContentCopy,
                                                    contentDescription = "Copier clé secrète",
                                                    tint = SnapBlue,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                val res = CredentialManagerHelper.savePasswordCredential(
                                                    context = context,
                                                    username = identity.displayHandle.ifBlank { identity.displayName },
                                                    privateKeySecret = identity.nostrNsec
                                                )
                                                res.onSuccess {
                                                    onShowFeedback("Clé enregistrée dans le gestionnaire de mots de passe")
                                                }.onFailure { err ->
                                                    onShowFeedback(err.message ?: "Impossible d’enregistrer dans le gestionnaire")
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("settings_save_password_manager_button"),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Password,
                                            contentDescription = null,
                                            tint = SnapYellow,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Enregistrer dans le gestionnaire de mots de passe", color = SnapYellow)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            downloadKeyLauncher.launch(
                                                KeyBackupCodec.buildBackupFileName(identity.displayName)
                                            )
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("settings_download_key_button"),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Download,
                                            contentDescription = null,
                                            tint = SnapBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Télécharger ma clé (.txt)", color = SnapBlue)
                                    }
                                    OutlinedButton(
                                        onClick = onLogoutToWelcome,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .minimumInteractiveComponentSize()
                                            .testTag("settings_logout_button"),
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, WarmCoral.copy(alpha = 0.6f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Logout,
                                            contentDescription = null,
                                            tint = WarmCoral,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Déconnexion", color = WarmCoral)
                                    }
                                }
                            }
                        }
                    }

                    item(key = "advanced_servers_toggle") {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { showAdvancedServers = !showAdvancedServers }
                                .testTag("settings_advanced_servers_toggle")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(SnapBlue.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Hub,
                                            contentDescription = null,
                                            tint = SnapBlue,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "Réseau & serveurs (avancé)",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${servers.count { it.enabled }} serveur(s) actif(s)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = if (showAdvancedServers) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = "Afficher ou masquer les serveurs",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (showAdvancedServers) {
                        item(key = "add_server_card") {
                            Card(
                                shape = RoundedCornerShape(6.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = "Ajouter un serveur",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = stringResource(R.string.servers_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        FilterChip(
                                            selected = selectedType == ServerType.NOSTR,
                                            onClick = { selectedType = ServerType.NOSTR },
                                            label = { Text("Nostr") },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = SnapBlue.copy(alpha = 0.2f),
                                                selectedLabelColor = SnapBlue
                                            ),
                                            modifier = Modifier.testTag("select_nostr_type_chip")
                                        )
                                        FilterChip(
                                            selected = selectedType == ServerType.MASTODON,
                                            onClick = { selectedType = ServerType.MASTODON },
                                            label = { Text("Mastodon") },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = AmberPulse.copy(alpha = 0.2f),
                                                selectedLabelColor = AmberPulse
                                            ),
                                            modifier = Modifier.testTag("select_mastodon_type_chip")
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedTextField(
                                            value = serverUrlInput,
                                            onValueChange = { serverUrlInput = it },
                                            placeholder = {
                                                Text(
                                                    if (selectedType == ServerType.NOSTR) "wss://mon-serveur.fr"
                                                    else "https://mon-instance.social"
                                                )
                                            },
                                            singleLine = true,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("server_url_input"),
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                        Button(
                                            onClick = {
                                                val url = serverUrlInput.trim()
                                                if (url.isNotEmpty()) {
                                                    if (selectedType == ServerType.NOSTR) onAddNostrRelay(url)
                                                    else onAddMastodonServer(url)
                                                    serverUrlInput = ""
                                                }
                                            },
                                            enabled = serverUrlInput.isNotBlank(),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("add_server_button"),
                                            shape = RoundedCornerShape(6.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = SnapYellow,
                                                contentColor = SnapYellowInk
                                            )
                                        ) {
                                            Icon(Icons.Filled.Add, contentDescription = "Ajouter serveur")
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        quickSuggestions.forEach { preset ->
                                            val alreadyAdded = servers.any { it.url.equals(preset, ignoreCase = true) }
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (alreadyAdded) CyberEmerald.copy(alpha = 0.14f)
                                                else MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable(enabled = !alreadyAdded) {
                                                        if (selectedType == ServerType.NOSTR) onAddNostrRelay(preset)
                                                        else onAddMastodonServer(preset)
                                                    }
                                            ) {
                                                Text(
                                                    text = if (alreadyAdded) "✓ ${preset.removePrefix("wss://").removePrefix("https://")}"
                                                    else "+ ${preset.removePrefix("wss://").removePrefix("https://")}",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = if (alreadyAdded) CyberEmerald else MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        items(items = servers, key = { it.id }) { server ->
                            ServerItemCard(
                                server = server,
                                onToggleEnabled = { onToggleServerEnabled(server) },
                                onTest = { onTestServer(server) },
                                onDelete = { onDeleteServer(server) },
                                onAuthClick = { authDialogServer = server },
                                onDisconnectClick = { onDisconnectMastodonAccount(server) }
                            )
                        }

                        item(key = "p2p_node_card") {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Hub,
                                        contentDescription = null,
                                        tint = CyberEmerald
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Connexion directe à proximité",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${p2pStatus.localIp}:${p2pStatus.listenPort}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item(key = "compte_about_quarrel") {
                        AboutQuarrelCard()
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        var pinInput by remember { mutableStateOf("") }
        var confirmPinInput by remember { mutableStateOf("") }
        var pinError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Code de verrouillage") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Choisis un code PIN à 4 chiffres pour verrouiller Quarrel.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it.filter { ch -> ch.isDigit() }.take(4)
                            pinError = null
                        },
                        label = { Text("Code (4 chiffres)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_pin_input")
                    )
                    OutlinedTextField(
                        value = confirmPinInput,
                        onValueChange = {
                            confirmPinInput = it.filter { ch -> ch.isDigit() }.take(4)
                            pinError = null
                        },
                        label = { Text("Confirmer le code") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_pin_confirm_input")
                    )
                    if (pinError != null) {
                        Text(
                            text = pinError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = WarmCoral
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            pinInput.length != 4 -> pinError = "Le code doit contenir 4 chiffres."
                            pinInput != confirmPinInput -> pinError = "Les deux codes ne correspondent pas."
                            else -> {
                                onSetAppLockPin(pinInput)
                                showPinDialog = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SnapYellow, contentColor = SnapYellowInk),
                    modifier = Modifier.testTag("settings_pin_save_button")
                ) {
                    Text("Activer", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }

    peerToRemove?.let { target ->
        AlertDialog(
            onDismissRequest = { peerToRemove = null },
            title = { Text("Supprimer ${target.displayName} ?") },
            text = {
                Text(
                    "Si tu veux seulement l’empêcher de voir tes photos tout en continuant à discuter, utilise plutôt l’icône œil sur sa ligne."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemovePeer(target.peerId)
                        peerToRemove = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WarmCoral)
                ) {
                    Text("Supprimer")
                }
            },
            dismissButton = {
                TextButton(onClick = { peerToRemove = null }) {
                    Text("Annuler")
                }
            }
        )
    }

    authDialogServer?.let { server ->
        var tokenInput by remember { mutableStateOf(server.accessToken ?: "") }
        AlertDialog(
            onDismissRequest = { authDialogServer = null },
            title = { Text("Compte (${server.name})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Connecte ton compte sur ${server.url}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            onStartMastodonOAuth(server) { authUrl ->
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                                }
                            }
                            authDialogServer = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = AmberPulse)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Login,
                            contentDescription = null,
                            tint = Color(0xFF2B1800),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Autoriser via navigateur", color = Color(0xFF2B1800))
                    }
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("Ou coller un jeton") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConnectMastodonToken(server, tokenInput)
                        authDialogServer = null
                    },
                    enabled = tokenInput.isNotBlank()
                ) {
                    Text("Valider")
                }
            },
            dismissButton = {
                TextButton(onClick = { authDialogServer = null }) {
                    Text("Fermer")
                }
            }
        )
    }

    if (showDiscordDialog) {
        var discordInput by remember(identity?.discordUserId, identity?.discordUsername) {
            mutableStateOf(identity?.discordUserId?.ifBlank { identity.discordUsername } ?: "")
        }
        val cleanedLength = discordInput.trim().removePrefix("@").length
        AlertDialog(
            onDismissRequest = { showDiscordDialog = false },
            title = { Text("Relier mon compte Discord") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Entre ton nom d'utilisateur Discord (ex : @pseudo) ou ton ID Discord (17-20 chiffres).\n\nPour afficher ton jeu, musique et statut Discord en direct, entre ton ID Discord et rejoins le serveur Lanyard.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = discordInput,
                        onValueChange = { raw ->
                            discordInput = raw.filter { ch ->
                                ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '@'
                            }.take(32)
                        },
                        label = { Text("Nom d'utilisateur ou ID Discord") },
                        placeholder = { Text("Ex : @monpseudo ou 123456789012345678") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("discord_id_input")
                    )
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://discord.gg/lanyard")
                                    )
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("discord_dialog_lanyard_button"),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, Color(0xFF5865F2))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = Color(0xFF9AA3FF),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Rejoindre le serveur Lanyard",
                            color = Color(0xFF9AA3FF),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConnectDiscordByUserId(discordInput)
                        showDiscordDialog = false
                    },
                    enabled = cleanedLength >= 2,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5865F2))
                ) {
                    Text("Enregistrer", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscordDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }
}

@Composable
private fun SettingsSubMenuCard(
    icon: ImageVector,
    accent: Color,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AboutQuarrelCard() {
    Card(
        shape = RoundedCornerShape(6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.about_quarrel_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.quarrel_privacy_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.testTag("settings_semver_badge")
            ) {
                Text(
                    text = "v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}

@Composable
private fun FeatureToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = SnapYellow,
                checkedThumbColor = SnapYellowInk
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun ServerItemCard(
    server: ServerEntity,
    onToggleEnabled: () -> Unit,
    onTest: () -> Unit,
    onDelete: () -> Unit,
    onAuthClick: () -> Unit,
    onDisconnectClick: () -> Unit
) {
    val isNostr = server.type == ServerType.NOSTR
    val accent = if (isNostr) SnapBlue else AmberPulse
    val statusColor = when (server.status) {
        ServerStatus.CONNECTED -> CyberEmerald
        ServerStatus.CONNECTING -> SnapBlue
        ServerStatus.ERROR -> WarmCoral
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val statusText = when (server.status) {
        ServerStatus.CONNECTED -> "Connecté"
        ServerStatus.CONNECTING -> "Connexion…"
        ServerStatus.ERROR -> server.lastError?.take(40) ?: "Erreur"
        else -> "En attente"
    }

    Card(
        shape = RoundedCornerShape(6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("server_card_${server.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = if (isNostr) "NOSTR" else "MASTODON",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = server.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = server.url,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Switch(
                    checked = server.enabled,
                    onCheckedChange = { onToggleEnabled() },
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = SnapYellow,
                        checkedThumbColor = SnapYellowInk
                    )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isNostr) {
                        if (server.accessToken.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = onAuthClick,
                                shape = RoundedCornerShape(4.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.size(width = 88.dp, height = 34.dp)
                            ) {
                                Text("Compte", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = CyberEmerald.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { onDisconnectClick() }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = server.accountHandle ?: "Connecté",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CyberEmerald
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Filled.Logout,
                                        contentDescription = "Déconnecter",
                                        tint = CyberEmerald,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }

                    IconButton(
                        onClick = onTest,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Tester",
                            tint = SnapBlue,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Supprimer",
                            tint = WarmCoral,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}
