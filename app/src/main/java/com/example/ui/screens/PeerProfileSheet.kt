package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import com.example.camera.PhotoProcessor
import com.example.data.local.ChatMessageEntity
import com.example.data.local.PeerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.example.ui.components.ActivityStatusPill
import com.example.ui.components.PeerAvatar
import com.example.ui.components.StreakBadge
import com.example.ui.components.formatRelativeTime
import com.example.ui.theme.CyberEmerald
import com.example.ui.theme.OlivePrimaryLight
import com.example.ui.theme.SnapBlue
import com.example.ui.theme.SnapYellow
import com.example.ui.theme.SnapYellowInk
import com.example.ui.theme.WarmCoral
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
    onUpdateGroup: (groupId: String, newName: String, members: List<PeerEntity>, newAvatar: Bitmap?) -> Unit = { _, _, _, _ -> },
    onLeaveGroup: () -> Unit = {},
    onOpenChat: () -> Unit,
    onShowFeedback: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var zoomedFile by remember { mutableStateOf<File?>(null) }
    var showEditNicknameDialog by remember { mutableStateOf(false) }
    var showEditGroupDialog by remember { mutableStateOf(false) }
    var showLeaveGroupDialog by remember { mutableStateOf(false) }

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
                    verticalAlignment = Alignment.CenterVertically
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
                            if (!peer.isGroup) {
                                IconButton(
                                    onClick = { showEditNicknameDialog = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .minimumInteractiveComponentSize()
                                        .testTag("edit_peer_nickname_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = "Ajouter ou modifier un pseudo",
                                        tint = SnapYellow,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (showStreaks && peer.streakCount > 0) {
                                StreakBadge(streakCount = peer.streakCount)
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
                                activityDetail = peer.activityDetail
                            )
                        }

                        if (peer.locationLabel.isNotBlank()) {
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

                Button(
                    onClick = onOpenChat,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("profile_sheet_chat_button"),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SnapYellow,
                        contentColor = SnapYellowInk
                    )
                ) {
                    Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Ouvrir la discussion", fontWeight = FontWeight.Bold)
                }

                if (!peer.isGroup) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { showEditNicknameDialog = true }
                            .testTag("peer_nickname_row")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = null,
                                    tint = SnapYellow,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "Pseudo de l’ami",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (peer.hasCustomNickname) {
                                            "Surnom actuel : ${peer.displayName}"
                                        } else {
                                            "Donner un pseudo personnalisé à cet ami"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = if (peer.hasCustomNickname) "Modifier" else "Ajouter",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = SnapBlue
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VisibilityOff,
                                    contentDescription = null,
                                    tint = if (peer.allowPhotos) CyberEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Column {
                                    Text(
                                        text = "Voir mes photos (Feed)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = if (peer.allowPhotos) {
                                            "Peut voir tes photos • Chat actif"
                                        } else {
                                            "Photos masquées • Tu peux toujours lui écrire"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = peer.allowPhotos,
                                onCheckedChange = onToggleAllowPhotos,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = SnapYellow,
                                    checkedThumbColor = SnapYellowInk
                                ),
                                modifier = Modifier.testTag("profile_allow_photos_switch")
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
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
                                    shape = RoundedCornerShape(50),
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
                                shape = RoundedCornerShape(50),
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
                    modifier = Modifier.clip(RoundedCornerShape(50))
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
                                            .clip(RoundedCornerShape(12.dp))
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
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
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
                        shape = RoundedCornerShape(14.dp)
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
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)?.let { raw ->
                            PhotoProcessor.rotateAndScaleBitmap(raw, 0f, false, 480)
                        }
                    }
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
                        shape = RoundedCornerShape(14.dp)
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
                        shape = RoundedCornerShape(14.dp),
                        color = if (checked) SnapYellow.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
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
