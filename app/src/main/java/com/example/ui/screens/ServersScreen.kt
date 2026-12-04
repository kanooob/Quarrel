package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.identity.BiometricLockHelper
import com.example.data.identity.LocalIdentity
import com.example.data.identity.SavedAccountSummary
import com.example.data.local.PeerEntity
import com.example.data.local.ServerEntity
import com.example.data.local.ServerStatus
import com.example.data.local.ServerType
import com.example.federation.FederationSyncState
import com.example.notifications.NexoNotificationHelper
import com.example.p2p.P2pStatus
import com.example.ui.NexoViewModel
import com.example.ui.components.PeerAvatar
import com.example.ui.components.StreakBadge
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CyberEmerald
import com.example.ui.theme.SnapBlue
import com.example.ui.theme.SnapYellow
import com.example.ui.theme.SnapYellowInk
import com.example.ui.theme.WarmCoral

@Composable
fun ServersScreen(
    identity: LocalIdentity?,
    isSelfOnline: Boolean,
    savedAccounts: List<SavedAccountSummary>,
    servers: List<ServerEntity>,
    approvedPeers: List<PeerEntity>,
    pendingServerPeers: List<PeerEntity>,
    syncState: FederationSyncState,
    p2pStatus: P2pStatus,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onAddNewAccount: () -> Unit,
    onRemoveSavedAccount: (String) -> Unit,
    onSetAutoDeleteHours: (Int) -> Unit,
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
    onRemovePeer: (peerId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var selectedType by remember { mutableStateOf(ServerType.NOSTR) }
    var serverUrlInput by remember { mutableStateOf("") }
    var authDialogServer by remember { mutableStateOf<ServerEntity?>(null) }
    var peerToRemove by remember { mutableStateOf<PeerEntity?>(null) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showAdvancedServers by remember { mutableStateOf(false) }
    var hasSystemNotifPerm by remember {
        mutableStateOf(NexoNotificationHelper.hasNotificationPermission(context))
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
                            onClick = onBack,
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
                            text = stringResource(R.string.servers_title),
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

            if (identity != null) {
                item(key = "profile_shortcut_card") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .clickable(onClick = onOpenProfile)
                            .testTag("settings_open_profile_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                PeerAvatar(
                                    name = identity.displayName,
                                    peerId = identity.peerId,
                                    avatarPath = identity.avatarPath,
                                    isOnline = isSelfOnline,
                                    presenceStatus = if (!isSelfOnline) "offline" else if (identity.discordUserId.isNotBlank()) identity.discordStatus else "online",
                                    size = 46.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "Mon profil",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (identity.normalizedHandle.isNotBlank()) {
                                            "${identity.displayName} • ${identity.normalizedHandle}"
                                        } else {
                                            "${identity.displayName} • Sans nom d'utilisateur"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = "Ouvrir mon profil",
                                tint = SnapYellow
                            )
                        }
                    }
                }

                item(key = "accounts_switcher_card") {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                                            text = "Comptes connectés (${savedAccounts.size.coerceAtLeast(1)})",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Change de compte instantanément sans perdre tes messages",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            savedAccounts.forEach { acct ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (acct.isActive) {
                                        SnapYellow.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                    },
                                    border = if (acct.isActive) BorderStroke(1.dp, SnapYellow.copy(alpha = 0.65f)) else null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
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
                                                    text = acct.displayHandle.removePrefix("@").ifBlank { "Sans nom d'utilisateur" },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }

                                        if (acct.isActive) {
                                            Surface(
                                                shape = RoundedCornerShape(50),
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
                                shape = RoundedCornerShape(50),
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

                item(key = "app_lock_card") {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                                        if (enabled) {
                                            showPinDialog = true
                                        } else {
                                            onDisableAppLock()
                                        }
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
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 2.dp),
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
                                    shape = RoundedCornerShape(50)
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
            }

            item(key = "notifications_card") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                                        text = "Notifications",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Messages, photos et demandes d’amis",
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
                                shape = RoundedCornerShape(50)
                            ) {
                                Text("Autoriser les notifications Android")
                            }
                        }
                    }
                }
            }

            if (identity != null) {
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
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
            }

            if (identity != null) {
                item(key = "privacy_features_card") {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Shield,
                                    contentDescription = null,
                                    tint = CyberEmerald,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Confidentialité & Fonctionnalités",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = CyberEmerald.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Protection active : tes messages et photos sont chiffrés de bout en bout et les données cachées des photos sont retirées automatiquement.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyberEmerald,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                )
                            }

                            FeatureToggleRow(
                                title = "Nom d'utilisateur",
                                subtitle = "Permet d’avoir un nom d'utilisateur sur ton profil",
                                checked = identity.useHandle,
                                testTag = "toggle_use_handle",
                                onCheckedChange = onToggleUseHandle
                            )

                            FeatureToggleRow(
                                title = "Trouvable dans la recherche",
                                subtitle = "Activé automatiquement avec un nom d'utilisateur • Désactivé = QR code ou lien",
                                checked = identity.publicDirectoryEnabled && identity.useHandle,
                                enabled = identity.useHandle,
                                testTag = "toggle_public_directory",
                                onCheckedChange = onTogglePublicDirectory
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
                                subtitle = "Compteurs de séries quotidiennes et score",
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
            }

            item(key = "friends_access_card") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                            Column {
                                Text(
                                    text = "Mes amis (${friendPeers.size})" +
                                        if (groupPeers.isNotEmpty()) " • ${groupPeers.size} groupe(s)" else "",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Tu peux masquer tes photos sans couper le chat privé.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(
                                onClick = onOpenAddFriend,
                                modifier = Modifier.testTag("servers_add_friend_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = SnapBlue
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Ajouter", color = SnapBlue)
                            }
                        }

                        if (pendingServerPeers.isNotEmpty()) {
                            pendingServerPeers.forEach { pending ->
                                PendingServerFriendBanner(
                                    peer = pending,
                                    onApprove = { onApproveServerPeer(pending.peerId) },
                                    onReject = { onRejectServerPeer(pending.peerId) }
                                )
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
                                    shape = RoundedCornerShape(16.dp),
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
                                                    if ((identity?.showStreaksAndScore != false) && peer.streakCount > 0) {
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
                                                    color = if (peer.allowPhotos) {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    } else {
                                                        AmberPulse
                                                    },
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

            item(key = "advanced_servers_toggle") {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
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
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                                    shape = RoundedCornerShape(14.dp)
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
                                    shape = RoundedCornerShape(50),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SnapYellow,
                                        contentColor = SnapYellowInk
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = "Ajouter serveur"
                                    )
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
                                        shape = RoundedCornerShape(50),
                                        color = if (alreadyAdded) CyberEmerald.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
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
                        shape = RoundedCornerShape(18.dp),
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

            item(key = "about_quarrel_card") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                            shape = RoundedCornerShape(50),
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
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                            .clip(RoundedCornerShape(8.dp))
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
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.size(width = 88.dp, height = 34.dp)
                            ) {
                                Text("Compte", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = CyberEmerald.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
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
