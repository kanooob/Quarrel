package fr.galaxie.quarrel.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.math.roundToInt
import coil.compose.AsyncImage
import fr.galaxie.quarrel.camera.PhotoFilter
import fr.galaxie.quarrel.camera.PhotoProcessor
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.local.ActivityType
import fr.galaxie.quarrel.data.local.ChatMessageEntity
import fr.galaxie.quarrel.data.local.DeliveryStatus
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.ui.PendingChatReply
import fr.galaxie.quarrel.ui.components.ActivityStatusPill
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.components.StreakBadge
import fr.galaxie.quarrel.ui.components.effectiveStreakCount
import fr.galaxie.quarrel.ui.components.formatRelativeTime
import fr.galaxie.quarrel.ui.components.isStreakExpiringSoon
import fr.galaxie.quarrel.ui.theme.AmberPulse
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.DiscordGreen
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

private val QUICK_REACTIONS = listOf("❤️", "😂", "😮", "😢", "🔥", "👍")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatDetailScreen(
    identity: LocalIdentity?,
    peer: PeerEntity?,
    messages: List<ChatMessageEntity>,
    initialReply: PendingChatReply? = null,
    onConsumeInitialReply: () -> Unit = {},
    onBack: () -> Unit,
    onSendMessage: (text: String, replyToId: String?, replyPreview: String?, replyImagePath: String?) -> Unit,
    onSendPhotoBytes: (ByteArray) -> Unit,
    onEditMessage: (messageId: String, newText: String) -> Unit,
    onDeleteMessage: (messageId: String) -> Unit,
    onToggleReaction: (messageId: String, emoji: String) -> Unit,
    onToggleMessageHidden: (messageId: String, hidden: Boolean) -> Unit,
    onToggleAllMessagesHidden: (hidden: Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onOpenPeerProfile: () -> Unit,
    onOpenCameraForPeer: (() -> Unit)? = null,
    onStartCall: (() -> Unit)? = null,
    onShowFeedback: (String) -> Unit,
    onClearUnread: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val latestOnBack by rememberUpdatedState(onBack)
    var messageText by remember { mutableStateOf("") }
    var zoomedImageFile by remember { mutableStateOf<File?>(null) }
    var selectedMessageForActions by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var editingMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var replyDraft by remember { mutableStateOf<PendingChatReply?>(null) }
    val listState = rememberLazyListState()
    val swipeBackOffset = remember { Animatable(0f) }
    val swipeBackThresholdPx = remember(density) { with(density) { 84.dp.toPx() } }

    LaunchedEffect(initialReply, peer?.peerId) {
        if (initialReply != null && (peer == null || initialReply.peerId == peer.peerId)) {
            replyDraft = initialReply
            onConsumeInitialReply()
        }
    }

    val showStreaks = identity?.showStreaksAndScore ?: true
    val todayDay = remember { NexoRepository.epochDayLocal(System.currentTimeMillis()) }
    val activeStreak = peer?.let { effectiveStreakCount(it, todayDay) } ?: 0
    val expiringStreak = peer?.let { isStreakExpiringSoon(it, todayDay) } ?: false

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onStartCall?.invoke()
        } else {
            onShowFeedback("Permission micro requise pour passer un appel audio.")
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val jpegBytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)?.let { raw ->
                            val scaled = PhotoProcessor.rotateAndScaleBitmap(raw, 0f, false, 720)
                            PhotoProcessor.applyFilterAndEncodeJpeg(scaled, PhotoFilter.ORIGINAL, false)
                        }
                    }
                }
                if (jpegBytes != null) {
                    onSendPhotoBytes(jpegBytes)
                }
            }
        }
    }

    LaunchedEffect(peer?.peerId, messages.size) {
        onClearUnread()
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalDx = 0f
                    var totalDy = 0f
                    var lockedRight = false
                    var aborted = false
                    val touchSlop = viewConfiguration.touchSlop
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (lockedRight) {
                                if (totalDx >= swipeBackThresholdPx) {
                                    latestOnBack()
                                } else {
                                    scope.launch {
                                        swipeBackOffset.animateTo(
                                            0f,
                                            spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                }
                            }
                            break
                        }
                        if (change.isConsumed) {
                            aborted = true
                            break
                        }
                        val delta = change.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y
                        if (!lockedRight) {
                            if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) {
                                aborted = true
                                break
                            }
                            if (totalDx < -touchSlop) {
                                aborted = true
                                break
                            }
                            if (totalDx > touchSlop && totalDx > abs(totalDy)) {
                                lockedRight = true
                                change.consume()
                            }
                        } else {
                            change.consume()
                            val clamped = totalDx.coerceAtLeast(0f)
                            scope.launch { swipeBackOffset.snapTo(clamped) }
                        }
                    }
                    if (aborted && swipeBackOffset.value != 0f) {
                        scope.launch { swipeBackOffset.animateTo(0f) }
                    }
                }
            }
    ) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .offset { IntOffset(swipeBackOffset.value.roundToInt(), 0) },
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
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = peer != null, onClick = onOpenPeerProfile)
                            .testTag("chat_peer_header_button")
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("chat_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Retour"
                            )
                        }
                        if (peer != null) {
                            PeerAvatar(
                                name = peer.displayName,
                                peerId = peer.peerId,
                                size = 40.dp,
                                isOnline = if (peer.isGroup) null else peer.isOnline,
                                presenceStatus = if (peer.isGroup) null else if (peer.isOnline) "online" else "offline",
                                avatarPath = peer.avatarPath,
                                isGroup = peer.isGroup,
                                onClick = onOpenPeerProfile
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = peer.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (showStreaks && activeStreak > 0) {
                                        StreakBadge(
                                            streakCount = activeStreak,
                                            isExpiringSoon = expiringStreak
                                        )
                                    }
                                }
                                val hasFriendActivity = !peer.isGroup && peer.activityType.isNotBlank()
                                val subtitle = when {
                                    peer.isGroup -> "Groupe privé"
                                    !peer.allowPhotos -> "Photos masquées"
                                    peer.isOnline -> "En ligne"
                                    else -> "Privé"
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 1.dp)
                                ) {
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            peer.isGroup -> MaterialTheme.colorScheme.onSurfaceVariant
                                            !peer.allowPhotos -> MaterialTheme.colorScheme.onSurfaceVariant
                                            peer.isOnline -> CyberEmerald
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (hasFriendActivity) {
                                        ActivityStatusPill(
                                            activityType = peer.activityType,
                                            activityDetail = peer.activityDetail,
                                            compact = true,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (onStartCall != null && peer != null && !peer.isGroup && peer.isApproved && !peer.isBlocked) {
                            IconButton(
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
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(DiscordGreen.copy(alpha = 0.16f))
                                    .minimumInteractiveComponentSize()
                                    .testTag("chat_header_call_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Call,
                                    contentDescription = "Appeler ${peer.displayName}",
                                    tint = DiscordGreen,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        if (onOpenCameraForPeer != null && peer?.isApproved == true) {
                            IconButton(
                                onClick = onOpenCameraForPeer,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (showStreaks && expiringStreak) WarmCoral.copy(alpha = 0.2f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                    )
                                    .minimumInteractiveComponentSize()
                                    .testTag("chat_header_camera_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = "Envoyer une photo",
                                    tint = if (showStreaks && expiringStreak) WarmCoral else SnapYellow,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                ) {
                    if (editingMessage != null) {
                        Surface(
                            color = SnapYellow.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = null, tint = SnapYellow, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "Modification : ${editingMessage!!.text}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = SnapYellow,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingMessage = null
                                        messageText = ""
                                    },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Annuler modification", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    } else if (replyDraft != null) {
                        val draft = replyDraft!!
                        val draftImgFile = draft.imagePath?.let { File(it) }?.takeIf { it.exists() }
                        Surface(
                            color = SnapBlue.copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, tint = SnapBlue, modifier = Modifier.size(16.dp))
                                    if (draftImgFile != null) {
                                        AsyncImage(
                                            model = draftImgFile,
                                            contentDescription = "Image de la réponse",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { zoomedImageFile = draftImgFile }
                                        )
                                    }
                                    val preview = draft.previewText.ifBlank { if (draftImgFile != null) "Photo" else "Message" }
                                    Text(
                                        text = "Réponse : $preview",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = SnapBlue,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { replyDraft = null },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Annuler réponse", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = peer?.isApproved == true && editingMessage == null,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .testTag("chat_attach_photo_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PhotoLibrary,
                                contentDescription = "Envoyer une photo",
                                tint = SnapBlue
                            )
                        }

                        OutlinedTextField(
                            value = messageText,
                            onValueChange = { messageText = it },
                            placeholder = {
                                Text(if (editingMessage != null) "Modifier le message…" else "Envoyer un message…")
                            },
                            enabled = peer?.isApproved == true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chat_message_input"),
                            maxLines = 4,
                            shape = RoundedCornerShape(50),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                focusedBorderColor = SnapYellow.copy(alpha = 0.7f),
                                unfocusedBorderColor = Color.Transparent
                            )
                        )
                        IconButton(
                            onClick = {
                                val cleaned = messageText.trim()
                                if (cleaned.isNotBlank()) {
                                    val editTarget = editingMessage
                                    if (editTarget != null) {
                                        onEditMessage(editTarget.id, cleaned)
                                        editingMessage = null
                                    } else {
                                        val rDraft = replyDraft
                                        val rPreview = rDraft?.previewText?.take(64)
                                        onSendMessage(cleaned, rDraft?.replyToId, rPreview, rDraft?.imagePath)
                                        replyDraft = null
                                    }
                                    messageText = ""
                                }
                            },
                            enabled = messageText.isNotBlank() && peer?.isApproved == true,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (messageText.isNotBlank() && peer?.isApproved == true) SnapYellow
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .testTag("chat_send_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Envoyer",
                                tint = if (messageText.isNotBlank()) SnapYellowInk else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        val messagesById = remember(messages) { messages.associateBy { it.id } }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            item(key = "e2ee_notice") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = CyberEmerald,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Discussion privée chiffrée",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    if (peer != null && !peer.isGroup && !peer.allowPhotos) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VisibilityOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Tes photos Feed sont masquées pour ${peer.displayName}, le chat reste actif",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (peer != null && showStreaks && activeStreak > 0) {
                        if (expiringStreak) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = WarmCoral.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .let { m -> if (onOpenCameraForPeer != null) m.clickable(onClick = onOpenCameraForPeer) else m }
                                    .testTag("chat_streak_expiring_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "⌛ Envoie une photo aujourd’hui pour garder ta flamme 🔥 $activeStreak",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = WarmCoral
                                    )
                                }
                            }
                        } else if (peer.streakUpdatedDay == todayDay) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = AmberPulse.copy(alpha = 0.14f),
                                modifier = Modifier.testTag("chat_streak_validated_banner")
                            ) {
                                Text(
                                    text = "🔥 Flamme photo $activeStreak validée aujourd’hui",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AmberPulse,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            items(items = messages, key = { it.id }) { msg ->
                val resolvedReplyImg = msg.replyImagePath
                    ?: msg.replyToId?.let { messagesById[it]?.imagePath }
                ChatBubbleItem(
                    message = msg,
                    isGroupChat = peer?.isGroup == true,
                    resolvedReplyImagePath = resolvedReplyImg,
                    onImageClick = { file -> zoomedImageFile = file },
                    onLongPress = {
                        if (!msg.isDeleted) {
                            selectedMessageForActions = msg
                        }
                    },
                    onSwipeLeft = {
                        if (!msg.isDeleted) {
                            replyDraft = PendingChatReply(
                                peerId = msg.peerId,
                                replyToId = msg.id,
                                previewText = msg.text.ifBlank { "📷 Photo" }.take(64),
                                imagePath = msg.imagePath
                            )
                            editingMessage = null
                        }
                    },
                    onReactionClick = { emoji ->
                        if (!msg.isDeleted) {
                            onToggleReaction(msg.id, emoji)
                        }
                    }
                )
            }
        }
    }
    }

    if (selectedMessageForActions != null) {
        val msg = selectedMessageForActions!!
        ModalBottomSheet(
            onDismissRequest = { selectedMessageForActions = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    QUICK_REACTIONS.forEach { emoji ->
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .clickable {
                                    onToggleReaction(msg.id, emoji)
                                    selectedMessageForActions = null
                                }
                                .testTag("react_emoji_$emoji")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(text = emoji, fontSize = 20.sp)
                            }
                        }
                    }
                }

                MessageActionRow(
                    icon = Icons.AutoMirrored.Filled.Reply,
                    label = "Répondre",
                    tint = SnapBlue,
                    onClick = {
                        replyDraft = PendingChatReply(
                            peerId = msg.peerId,
                            replyToId = msg.id,
                            previewText = msg.text.ifBlank { "📷 Photo" }.take(64),
                            imagePath = msg.imagePath
                        )
                        editingMessage = null
                        selectedMessageForActions = null
                    }
                )

                if (msg.isFromMe && msg.text.isNotBlank()) {
                    MessageActionRow(
                        icon = Icons.Filled.Edit,
                        label = "Modifier",
                        tint = SnapYellow,
                        onClick = {
                            editingMessage = msg
                            replyDraft = null
                            messageText = msg.text
                            selectedMessageForActions = null
                        }
                    )
                }

                if (msg.text.isNotBlank()) {
                    MessageActionRow(
                        icon = Icons.Filled.ContentCopy,
                        label = "Copier le texte",
                        tint = MaterialTheme.colorScheme.onSurface,
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Message Quarrel", msg.text))
                            onShowFeedback("Message copié !")
                            selectedMessageForActions = null
                        }
                    )
                }

                MessageActionRow(
                    icon = if (msg.isContentHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                    label = if (msg.isContentHidden) "Afficher le contenu" else "Masquer le contenu",
                    tint = SnapYellow,
                    onClick = {
                        onToggleMessageHidden(msg.id, !msg.isContentHidden)
                        selectedMessageForActions = null
                    }
                )

                MessageActionRow(
                    icon = Icons.Filled.DeleteForever,
                    label = if (msg.isFromMe) "Supprimer pour tout le monde" else "Supprimer ce message",
                    tint = WarmCoral,
                    onClick = {
                        onDeleteMessage(msg.id)
                        selectedMessageForActions = null
                    }
                )
            }
        }
    }

    if (zoomedImageFile != null) {
        Dialog(
            onDismissRequest = { zoomedImageFile = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.96f))
                    .clickable { zoomedImageFile = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = zoomedImageFile,
                    contentDescription = "Photo agrandie",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    contentScale = ContentScale.Fit
                )
                IconButton(
                    onClick = { zoomedImageFile = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(16.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Fermer l’aperçu",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

@Composable
private fun MessageActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = tint,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubbleItem(
    message: ChatMessageEntity,
    isGroupChat: Boolean,
    resolvedReplyImagePath: String? = null,
    onImageClick: (File) -> Unit,
    onLongPress: () -> Unit,
    onSwipeLeft: () -> Unit,
    onReactionClick: (String) -> Unit
) {
    val isMe = message.isFromMe
    var locallyRevealed by remember(message.id, message.isContentHidden) { mutableStateOf(false) }
    val hideNow = !message.isDeleted && message.isContentHidden && !locallyRevealed

    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val offsetX = remember(message.id) { Animatable(0f) }
    val triggerThresholdPx = remember(density) { with(density) { 52.dp.toPx() } }
    val maxDragPx = remember(density) { with(density) { 78.dp.toPx() } }
    var hapticTriggered by remember(message.id) { mutableStateOf(false) }

    val reactionsMap = remember(message.reactionsJson) {
        runCatching {
            val obj = JSONObject(message.reactionsJson)
            buildList {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val emoji = keys.next()
                    val arr = obj.optJSONArray(emoji)
                    val count = arr?.length() ?: 0
                    if (count > 0) add(emoji to count)
                }
            }
        }.getOrDefault(emptyList())
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        if (offsetX.value < -6f) {
            val progress = (-offsetX.value / triggerThresholdPx).coerceIn(0f, 1f)
            Surface(
                shape = CircleShape,
                color = SnapBlue.copy(alpha = 0.16f + 0.16f * progress),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 6.dp)
                    .size(34.dp)
                    .scale(0.65f + 0.35f * progress)
                    .alpha(progress)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Reply,
                        contentDescription = null,
                        tint = SnapBlue,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(message.id, message.isDeleted) {
                    if (message.isDeleted) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var currentDrag = 0f
                        var totalDx = 0f
                        var totalDy = 0f
                        var lockedLeft = false
                        hapticTriggered = false
                        val touchSlop = viewConfiguration.touchSlop

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (lockedLeft && currentDrag <= -triggerThresholdPx) {
                                    onSwipeLeft()
                                }
                                coroutineScope.launch {
                                    offsetX.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                                break
                            }
                            if (change.isConsumed) break
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y

                            if (!lockedLeft) {
                                if (abs(totalDy) > touchSlop && abs(totalDy) > abs(totalDx)) break
                                // Let rightward swipes propagate cleanly to screen-level back navigation
                                if (totalDx > touchSlop) break
                                if (totalDx < -touchSlop && abs(totalDx) > abs(totalDy)) {
                                    lockedLeft = true
                                    change.consume()
                                }
                            } else {
                                change.consume()
                                currentDrag = (currentDrag + delta.x * 0.65f).coerceIn(-maxDragPx, 0f)
                                val target = currentDrag
                                coroutineScope.launch { offsetX.snapTo(target) }
                                if (!hapticTriggered && abs(target) >= triggerThresholdPx) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    hapticTriggered = true
                                } else if (hapticTriggered && abs(target) < triggerThresholdPx) {
                                    hapticTriggered = false
                                }
                            }
                        }
                    }
                },
            horizontalAlignment = if (isMe) Alignment.End else Alignment.Start
        ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 17.dp,
                topEnd = 17.dp,
                bottomStart = if (isMe) 17.dp else 5.dp,
                bottomEnd = if (isMe) 5.dp else 17.dp
            ),
            color = when {
                message.isDeleted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                isMe -> SnapBlue.copy(alpha = 0.22f)
                else -> MaterialTheme.colorScheme.surfaceVariant
            },
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 17.dp,
                        topEnd = 17.dp,
                        bottomStart = if (isMe) 17.dp else 5.dp,
                        bottomEnd = if (isMe) 5.dp else 17.dp
                    )
                )
                .combinedClickable(
                    onClick = {
                        if (!message.isDeleted && message.isContentHidden) {
                            locallyRevealed = !locallyRevealed
                        }
                    },
                    onLongClick = onLongPress
                )
                .testTag("chat_bubble_${message.id}")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isGroupChat && !isMe && message.senderName.isNotBlank() && !message.isDeleted) {
                    Text(
                        text = message.senderName,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = SnapBlue
                    )
                }

                val replyFile = resolvedReplyImagePath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
                if (!message.isDeleted && !hideNow && (!message.replyPreview.isNullOrBlank() || replyFile != null)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Black.copy(alpha = 0.22f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (replyFile != null) {
                                AsyncImage(
                                    model = replyFile,
                                    contentDescription = "Image citée",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onImageClick(replyFile) }
                                )
                            }
                            Text(
                                text = "↩ ${message.replyPreview?.takeIf { it.isNotBlank() } ?: "Photo"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (message.isDeleted) {
                    Text(
                        text = "Message supprimé",
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (hideNow) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VisibilityOff,
                            contentDescription = "Contenu masqué",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Contenu masqué • Appuyer pour afficher",
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    if (message.imagePath != null) {
                        val file = File(message.imagePath)
                        if (file.exists()) {
                            AsyncImage(
                                model = file,
                                contentDescription = "Photo privée",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 120.dp, max = 240.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onImageClick(file) },
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                    if (message.text.isNotBlank()) {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (message.isContentHidden && locallyRevealed && !message.isDeleted) {
                        Text(
                            text = "(masqué)",
                            style = MaterialTheme.typography.labelSmall,
                            color = SnapYellow
                        )
                    }
                    if (message.isEdited && !message.isDeleted) {
                        Text(
                            text = "(modifié)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = formatRelativeTime(message.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (isMe && !message.isDeleted) {
                        val isRead = message.deliveryStatus == DeliveryStatus.READ
                        val isDelivered = message.deliveryStatus == DeliveryStatus.DELIVERED
                        Icon(
                            imageVector = if (isRead || isDelivered) Icons.Filled.DoneAll else Icons.Filled.Schedule,
                            contentDescription = when {
                                isRead -> "Vu"
                                isDelivered -> "Remis"
                                else -> "En attente"
                            },
                            tint = when {
                                isRead -> SnapBlue
                                isDelivered -> CyberEmerald
                                else -> MaterialTheme.colorScheme.tertiary
                            },
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        if (reactionsMap.isNotEmpty() && !message.isDeleted) {
            Row(
                modifier = Modifier.padding(top = 3.dp, start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                reactionsMap.forEach { (emoji, count) ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { onReactionClick(emoji) }
                    ) {
                        Text(
                            text = if (count > 1) "$emoji $count" else emoji,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
        }
    }
}
