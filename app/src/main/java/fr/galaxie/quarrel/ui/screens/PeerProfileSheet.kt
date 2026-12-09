package fr.galaxie.quarrel.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import fr.galaxie.quarrel.camera.PhotoProcessor
import fr.galaxie.quarrel.data.local.ChatMessageEntity
import fr.galaxie.quarrel.data.local.PeerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.ui.components.ActivityRichCard
import fr.galaxie.quarrel.ui.components.ActivityStatusPill
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.components.StreakBadge
import fr.galaxie.quarrel.ui.components.effectiveStreakCount
import fr.galaxie.quarrel.ui.components.formatRelativeTime
import fr.galaxie.quarrel.ui.components.isStreakExpiringSoon
import fr.galaxie.quarrel.ui.theme.AmberPulse
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.DiscordGreen
import fr.galaxie.quarrel.ui.theme.OlivePrimaryLight
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import org.json.JSONObject
import java.io.File

private data class ConversationLinkItem(
    val url: String,
    val messageText: String,
    val timestamp: Long,
    val senderLabel: String
)

private val URL_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

@Composable
fun PeerProfileScreen(
    peer: PeerEntity,
    allPeers: List<PeerEntity>,
    messages: List<ChatMessageEntity>,
    showStreaks: Boolean,
    showActivityStatus: Boolean,
    onToggleAllowPhotos: (Boolean) -> Unit,
    onUpdatePeerNickname: (peerId: String, nickname: String) -> Unit = { _, _ -> },
    onBlockPeer: (String) -> Unit = {},
    onUnblockPeer: (String) -> Unit = {},
    onRemovePeer: (String) -> Unit = {},
    onToggleAllowGroupAutoAdd: (Boolean) -> Unit = {},
    onUpdateGroup: (groupId: String, newName: String, members: List<PeerEntity>, newAvatar: Bitmap?) -> Unit = { _, _, _, _ -> },
    onLeaveGroup: () -> Unit = {},
    onOpenChat: () -> Unit,
    onOpenCameraForPeer: (() -> Unit)? = null,
    onStartCall: (() -> Unit)? = null,
    onShowFeedback: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartCall?.invoke()
        } else {
            onShowFeedback("Permission micro requise pour passer un appel audio.")
        }
    }
    var selectedTab by remember { mutableIntStateOf(0) }
    var zoomedFile by remember { mutableStateOf<File?>(null) }
    var showEditNicknameDialog by remember { mutableStateOf(false) }
    var showEditGroupDialog by remember { mutableStateOf(false) }
    var showLeaveGroupDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showBlockConfirmDialog by remember { mutableStateOf(false) }
    var showRemoveConfirmDialog by remember { mutableStateOf(false) }

    val mediaFiles = remember(messages) {
        messages
            .filter { !it.isDeleted && !it.imagePath.isNullOrBlank() }
            .mapNotNull { msg ->
                val f = File(msg.imagePath!!)
                if (f.exists()) msg to f else null
            }
            .reversed()
    }

    val links = remember(messages, peer.displayName) {
        messages
            .filter { !it.isDeleted && it.text.isNotBlank() }
            .flatMap { msg ->
                URL_REGEX.findAll(msg.text).map { match ->
                    val cleanedUrl = match.value.trimEnd('.', ',', ')', ';')
                    ConversationLinkItem(
                        url = cleanedUrl,
                        messageText = msg.text,
                        timestamp = msg.timestamp,
                        senderLabel = if (msg.isFromMe) "Moi" else msg.senderName.ifBlank { peer.displayName }
                    )
                }.toList()
            }
            .reversed()
    }

    val groupMembers = remember(peer, allPeers) {
        if (!peer.isGroup || peer.groupMembersJson.isBlank()) return@remember emptyList()
        val parsedObj = runCatching { JSONObject(peer.groupMembersJson) }.getOrNull()
        val hexes = buildSet {
            val arr = parsedObj?.optJSONArray("hexes")
            if (arr != null) {
                for (i in 0 until arr.length()) add(arr.optString(i).lowercase())
            }
        }
        val peerIds = buildSet {
            val arr = parsedObj?.optJSONArray("peerIds")
            if (arr != null) {
                for (i in 0 until arr.length()) add(arr.optString(i))
            }
        }
        allPeers.filter {
            !it.isGroup && (it.peerId in peerIds || (it.nostrPubHex?.lowercase() in hexes))
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("peer_profile_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Retour"
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (peer.isGroup) "Infos du groupe" else "Profil",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (!peer.isGroup) {
                        Box {
                            IconButton(
                                onClick = { showMenu = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("peer_profile_menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = "Options du profil"
                                )
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Modifier le pseudo d’ami") },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Edit,
                                            contentDescription = null,
                                            tint = SnapYellow
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showEditNicknameDialog = true
                                    },
                                    modifier = Modifier.testTag("peer_menu_nickname")
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (peer.allowPhotos) "Visibilité : peut voir mes contenus"
                                            else "Visibilité : contenus masqués"
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (peer.allowPhotos) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                            contentDescription = null,
                                            tint = if (peer.allowPhotos) CyberEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        onToggleAllowPhotos(!peer.allowPhotos)
                                    },
                                    modifier = Modifier.testTag("peer_menu_allow_photos")
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (peer.allowGroupAutoAdd) "Interdire l’ajout automatique au groupe"
                                            else "Autoriser l’ajout automatique au groupe"
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.GroupAdd,
                                            contentDescription = null,
                                            tint = if (peer.allowGroupAutoAdd) SnapBlue else WarmCoral
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        onToggleAllowGroupAutoAdd(!peer.allowGroupAutoAdd)
                                    },
                                    modifier = Modifier.testTag("peer_menu_group_autoadd")
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (peer.isBlocked) "Débloquer cet utilisateur" else "Bloquer cet utilisateur",
                                            color = if (peer.isBlocked) CyberEmerald else WarmCoral
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.Block,
                                            contentDescription = null,
                                            tint = if (peer.isBlocked) CyberEmerald else WarmCoral
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        if (peer.isBlocked) {
                                            onUnblockPeer(peer.peerId)
                                        } else {
                                            showBlockConfirmDialog = true
                                        }
                                    },
                                    modifier = Modifier.testTag("peer_menu_block")
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Supprimer des amis",
                                            color = WarmCoral
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.PersonRemove,
                                            contentDescription = null,
                                            tint = WarmCoral
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showRemoveConfirmDialog = true
                                    },
                                    modifier = Modifier.testTag("peer_menu_remove")
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    PeerAvatar(
                        name = peer.displayName,
                        peerId = peer.peerId,
                        size = 80.dp,
                        isOnline = if (peer.isGroup) null else peer.isOnline,
                        presenceStatus = if (peer.isGroup) null else if (peer.isOnline) "online" else "offline",
                        avatarPath = peer.avatarPath,
                        isGroup = peer.isGroup,
                        onClick = {
                            peer.avatarPath?.let { p ->
                                val f = File(p)
                                if (f.exists()) zoomedFile = f
                            }
                        }
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = peer.displayName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            val todayDay = remember { NexoRepository.epochDayLocal(System.currentTimeMillis()) }
                            val activeStreak = effectiveStreakCount(peer, todayDay)
                            val expiringStreak = isStreakExpiringSoon(peer, todayDay)
                            if (showStreaks && activeStreak > 0) {
                                StreakBadge(
                                    streakCount = activeStreak,
                                    isExpiringSoon = expiringStreak
                                )
                            }
                        }
                        if (!peer.isGroup && peer.handle.isNotBlank()) {
                            Text(
                                text = "@${peer.handle}",
                                style = MaterialTheme.typography.labelLarge,
                                color = OlivePrimaryLight
                            )
                        } else if (peer.isGroup) {
                            Text(
                                text = "Groupe privé • ${groupMembers.size + 1} membre(s)",
                                style = MaterialTheme.typography.labelMedium,
                                color = SnapBlue
                            )
                        }

                        if (!peer.isGroup && showActivityStatus && peer.activityType.isNotBlank()) {
                            ActivityStatusPill(
                                activityType = peer.activityType,
                                activityDetail = peer.activityDetail,
                                compact = true
                            )
                        }

                        val hasFreshLocation = peer.locationLabel.isNotBlank() &&
                            (peer.locationUpdatedAt == 0L || (System.currentTimeMillis() - peer.locationUpdatedAt) < NexoRepository.LOCATION_TTL_MS)
                        if (hasFreshLocation) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocationOn,
                                    contentDescription = null,
                                    tint = CyberEmerald,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = peer.locationLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = CyberEmerald
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onOpenChat,
                        shape = RoundedCornerShape(8.dp),
                        color = SnapYellow.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, SnapYellow.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("profile_sheet_chat_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = "Discussion",
                                tint = SnapYellow,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    if (onOpenCameraForPeer != null) {
                        Surface(
                            onClick = onOpenCameraForPeer,
                            shape = RoundedCornerShape(8.dp),
                            color = SnapBlue.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, SnapBlue.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("peer_profile_send_photo_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = "Envoyer une photo",
                                    tint = SnapBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                    if (onStartCall != null && peer.isApproved && !peer.isBlocked) {
                        Surface(
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    onStartCall()
                                } else {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = DiscordGreen.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, DiscordGreen.copy(alpha = 0.65f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .minimumInteractiveComponentSize()
                                .testTag("peer_profile_call_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Call,
                                    contentDescription = if (peer.isGroup) {
                                        "Appeler le groupe ${peer.displayName}"
                                    } else {
                                        "Appeler ${peer.displayName}"
                                    },
                                    tint = DiscordGreen,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }

                if (!peer.isGroup && showActivityStatus && peer.activityType.isNotBlank()) {
                    ActivityRichCard(
                        activityType = peer.activityType,
                        activityDetail = peer.activityDetail
                    )
                }

                if (showStreaks) {
                    val todayDay = remember { NexoRepository.epochDayLocal(System.currentTimeMillis()) }
                    val activeStreak = effectiveStreakCount(peer, todayDay)
                    val expiringStreak = isStreakExpiringSoon(peer, todayDay)
                    val mySnapDone = peer.lastMySnapDay == todayDay
                    val theirSnapDone = peer.lastPeerSnapDay == todayDay
                    val streakCardTitle = when {
                        activeStreak > 0 && expiringStreak -> "Flamme Photo 🔥 $activeStreak • ⌛ À entretenir"
                        activeStreak > 0 && mySnapDone && theirSnapDone -> "Flamme Photo 🔥 $activeStreak • Validée aujourd’hui"
                        activeStreak > 0 -> "Flamme Photo 🔥 $activeStreak"
                        mySnapDone -> "Flamme Photo • En attente de sa photo"
                        theirSnapDone -> "Flamme Photo • Envoie une photo aujourd’hui !"
                        else -> "Flamme Photo 🔥"
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (expiringStreak) WarmCoral.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surface,
                        border = if (expiringStreak) BorderStroke(1.dp, WarmCoral.copy(alpha = 0.45f)) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("peer_profile_photo_streak_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = streakCardTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (expiringStreak) WarmCoral else AmberPulse,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${mediaFiles.size} photo(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (mySnapDone) CyberEmerald.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (mySnapDone) "✓ Ta photo du jour" else "○ Ta photo aujourd’hui",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (mySnapDone) CyberEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (theirSnapDone) CyberEmerald.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        text = if (theirSnapDone) "✓ Sa photo du jour" else "○ Sa photo aujourd’hui",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (theirSnapDone) CyberEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (!peer.isGroup) {
                    if (peer.isBlocked || !peer.allowPhotos || !peer.allowGroupAutoAdd) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (peer.isBlocked) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = WarmCoral.copy(alpha = 0.16f)
                                ) {
                                    Text(
                                        text = "Utilisateur bloqué",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = WarmCoral,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                            if (!peer.allowPhotos) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = "Contenus masqués",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                            if (!peer.allowGroupAutoAdd) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = SnapBlue.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = "Ajout auto groupe interdit",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SnapBlue,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Membres du groupe (${groupMembers.size + 1})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                OutlinedButton(
                                    onClick = { showEditGroupDialog = true },
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("edit_group_button")
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Modifier")
                                }
                            }
                            Text(
                                text = (listOf("Moi") + groupMembers.map { it.displayName }).joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = { showLeaveGroupDialog = true },
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, WarmCoral.copy(alpha = 0.6f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = WarmCoral),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("leave_group_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ExitToApp,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Quitter le groupe", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Médias (${mediaFiles.size})") },
                        icon = { Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("profile_tab_media")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Liens (${links.size})") },
                        icon = { Icon(Icons.Filled.Link, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("profile_tab_links")
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (selectedTab == 0) {
                        if (mediaFiles.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Aucune photo échangée dans cette discussion",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(3),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(mediaFiles, key = { it.first.id }) { (_, file) ->
                                    AsyncImage(
                                        model = file,
                                        contentDescription = "Média de la conversation",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(4.dp))
                                            .clickable { zoomedFile = file }
                                    )
                                }
                            }
                        }
                    } else {
                        if (links.isEmpty()) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Aucun lien partagé dans cette discussion",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(links) { item ->
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)))
                                                }
                                            }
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
                                                    text = item.url,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = SnapBlue,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${item.senderLabel} • ${formatRelativeTime(item.timestamp)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Row {
                                                IconButton(
                                                    onClick = {
                                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                                        clipboard.setPrimaryClip(ClipData.newPlainText("Lien", item.url))
                                                        onShowFeedback("Lien copié !")
                                                    }
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.ContentCopy,
                                                        contentDescription = "Copier lien",
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                                IconButton(
                                                    onClick = {
                                                        runCatching {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)))
                                                        }
                                                    }
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                        contentDescription = "Ouvrir lien",
                                                        tint = SnapBlue,
                                                        modifier = Modifier.size(18.dp)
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
    }

    if (zoomedFile != null) {
        Dialog(
            onDismissRequest = { zoomedFile = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.96f))
                    .clickable { zoomedFile = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = zoomedFile,
                    contentDescription = "Média agrandi",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                )
                IconButton(
                    onClick = { zoomedFile = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(16.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Fermer",
                        tint = Color.White
                    )
                }
            }
        }
    }
    if (showEditNicknameDialog && !peer.isGroup) {
        var nicknameInput by remember(peer.peerId, peer.displayName) {
            mutableStateOf(
                if (peer.displayName.startsWith("npub1")) "" else peer.displayName
            )
        }
        AlertDialog(
            onDismissRequest = { showEditNicknameDialog = false },
            title = { Text("Pseudo de l’ami") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Choisis le nom affiché pour cet ami dans tes discussions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = nicknameInput,
                        onValueChange = { if (it.length <= 28) nicknameInput = it },
                        label = { Text("Pseudo") },
                        placeholder = { Text("Ex : Alex, Camille…") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_peer_nickname_input"),
                        shape = RoundedCornerShape(6.dp)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEditNicknameDialog = false
                        onUpdatePeerNickname(peer.peerId, nicknameInput)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SnapYellow,
                        contentColor = SnapYellowInk
                    ),
                    modifier = Modifier.testTag("confirm_edit_peer_nickname_button")
                ) {
                    Text("Enregistrer", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showEditNicknameDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }

    if (showEditGroupDialog && peer.isGroup) {
        EditGroupDialog(
            group = peer,
            initialMembers = groupMembers,
            availableFriends = allPeers.filter { !it.isGroup },
            onDismiss = { showEditGroupDialog = false },
            onSave = { newName, members, newAvatar ->
                showEditGroupDialog = false
                onUpdateGroup(peer.peerId, newName, members, newAvatar)
            }
        )
    }

    if (showLeaveGroupDialog && peer.isGroup) {
        AlertDialog(
            onDismissRequest = { showLeaveGroupDialog = false },
            title = { Text("Quitter ce groupe ?") },
            text = {
                Text("Tu ne recevras plus les messages de « ${peer.displayName} » et la discussion sera supprimée de ton téléphone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveGroupDialog = false
                        onLeaveGroup()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WarmCoral,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("confirm_leave_group_button")
                ) {
                    Text("Quitter", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showLeaveGroupDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }

    if (showBlockConfirmDialog && !peer.isGroup) {
        AlertDialog(
            onDismissRequest = { showBlockConfirmDialog = false },
            title = { Text("Bloquer ${peer.displayName} ?") },
            text = {
                Text("Tu ne recevras plus ses messages, photos ou ajouts de groupe. Tu pourras le débloquer depuis Confidentialité.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showBlockConfirmDialog = false
                        onBlockPeer(peer.peerId)
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WarmCoral,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.testTag("confirm_block_peer_button")
                ) {
                    Text("Bloquer", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showBlockConfirmDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }

    if (showRemoveConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirmDialog = false },
            title = { Text("Supprimer ${peer.displayName} ?") },
            text = {
                Text("Cet ami sera retiré de ta liste de conversations et de tes contacts.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRemoveConfirmDialog = false
                        onBack()
                        onRemovePeer(peer.peerId)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WarmCoral),
                    modifier = Modifier.testTag("confirm_remove_peer_button")
                ) {
                    Text("Supprimer")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showRemoveConfirmDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }
}

@Composable
private fun EditGroupDialog(
    group: PeerEntity,
    initialMembers: List<PeerEntity>,
    availableFriends: List<PeerEntity>,
    onDismiss: () -> Unit,
    onSave: (name: String, members: List<PeerEntity>, newAvatar: Bitmap?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var groupName by remember(group.peerId) { mutableStateOf(group.displayName) }
    var newAvatar by remember { mutableStateOf<Bitmap?>(null) }
    val selectedIds = remember(group.peerId) {
        mutableStateListOf<String>().apply {
            addAll(initialMembers.map { it.peerId })
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    PhotoProcessor.decodeSampledBitmapFromUri(context, uri, 480, preferRgb565 = false)
                }
                if (bmp != null) newAvatar = bmp
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modifier le groupe") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable {
                                galleryLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .testTag("edit_group_avatar_picker"),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            newAvatar != null -> Image(
                                bitmap = newAvatar!!.asImageBitmap(),
                                contentDescription = "Nouvel avatar du groupe",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            !group.avatarPath.isNullOrBlank() -> PeerAvatar(
                                name = groupName,
                                peerId = group.peerId,
                                size = 56.dp,
                                avatarPath = group.avatarPath,
                                isGroup = false
                            )
                            else -> Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = "Changer la photo",
                                tint = SnapYellow
                            )
                        }
                    }
                    OutlinedTextField(
                        value = groupName,
                        onValueChange = { if (it.length <= 32) groupName = it },
                        label = { Text("Nom du groupe") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("edit_group_name_input"),
                        shape = RoundedCornerShape(6.dp)
                    )
                }

                Text(
                    text = "Membres (min. 2 amis) :",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                availableFriends.forEach { friend ->
                    val checked = friend.peerId in selectedIds
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (checked) SnapYellow.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                if (checked) selectedIds.remove(friend.peerId)
                                else selectedIds.add(friend.peerId)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it) selectedIds.add(friend.peerId)
                                    else selectedIds.remove(friend.peerId)
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = SnapYellow,
                                    checkmarkColor = SnapYellowInk
                                )
                            )
                            PeerAvatar(
                                name = friend.displayName,
                                peerId = friend.peerId,
                                size = 32.dp,
                                avatarPath = friend.avatarPath
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = friend.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val chosen = availableFriends.filter { it.peerId in selectedIds }
                    onSave(groupName.ifBlank { group.displayName }, chosen, newAvatar)
                },
                enabled = selectedIds.size >= 2 && groupName.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SnapYellow,
                    contentColor = SnapYellowInk
                ),
                modifier = Modifier.testTag("confirm_edit_group_button")
            ) {
                Text("Enregistrer", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Annuler")
            }
        }
    )
}
