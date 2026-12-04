package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.identity.LocalIdentity
import com.example.data.local.ActivityType
import com.example.data.local.ChatMessageEntity
import com.example.data.local.DeliveryStatus
import com.example.data.local.PeerEntity
import com.example.p2p.P2pStatus
import com.example.p2p.PeerInvitePayload
import com.example.ui.components.PeerAvatar
import com.example.ui.components.ScorePill
import com.example.ui.components.StreakBadge
import com.example.ui.components.formatRelativeTime
import com.example.ui.theme.CyberEmerald
import com.example.ui.theme.QuarrelOlive
import com.example.ui.theme.SnapBlue
import com.example.ui.theme.SnapPink
import com.example.ui.theme.SnapYellow
import com.example.ui.theme.SnapYellowInk
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    identity: LocalIdentity?,
    isSelfOnline: Boolean,
    peers: List<PeerEntity>,
    pendingServerPeers: List<PeerEntity>,
    allMessages: List<ChatMessageEntity>,
    p2pStatus: P2pStatus,
    federationMessage: String?,
    pendingOutboxCount: Int,
    onSyncNow: () -> Unit,
    onOpenQrConnect: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCameraTab: (() -> Unit)? = null,
    onSelectPeer: (String) -> Unit,
    onOpenPeerProfile: (PeerEntity) -> Unit,
    onAcceptPendingRequest: (PeerInvitePayload) -> Unit,
    onDismissPendingRequest: (String) -> Unit,
    onApproveServerPeer: (String) -> Unit,
    onRejectServerPeer: (String) -> Unit,
    modifier: Modifier = Modifier,
    isFederationSyncing: Boolean = false
) {
    var searchQuery by remember { mutableStateOf("") }
    var manualRefreshPending by remember { mutableStateOf(false) }
    val isSyncing = p2pStatus.isSyncing || isFederationSyncing
    val isRefreshing = manualRefreshPending || isSyncing

    LaunchedEffect(manualRefreshPending, isSyncing) {
        if (manualRefreshPending && !isSyncing) {
            delay(500L)
            manualRefreshPending = false
        }
    }

    val latestByPeer = remember(allMessages) {
        allMessages.groupBy { it.peerId }.mapValues { (_, list) -> list.maxByOrNull { it.timestamp } }
    }

    val filteredPeers = remember(peers, searchQuery, latestByPeer) {
        val base = if (searchQuery.isBlank()) peers else {
            peers.filter { it.displayName.contains(searchQuery.trim(), ignoreCase = true) }
        }
        base.sortedWith(
            compareByDescending<PeerEntity> { it.unreadCount > 0 }
                .thenByDescending { latestByPeer[it.peerId]?.timestamp ?: it.lastSeenAt }
        )
    }

    val showStreaksAndScore = identity?.showStreaksAndScore ?: true
    val showActivityStatus = identity?.shareActivityStatus ?: true

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                manualRefreshPending = true
                onSyncNow()
            },
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .statusBarsPadding()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "chat_header") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (identity != null) {
                                PeerAvatar(
                                    name = identity.displayName,
                                    peerId = identity.peerId,
                                    size = 40.dp,
                                    isOnline = isSelfOnline,
                                    presenceStatus = if (!isSelfOnline) "offline" else if (identity.discordUserId.isNotBlank()) identity.discordStatus else "online",
                                    avatarPath = identity.avatarPath,
                                    onClick = onOpenProfile
                                )
                            }
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = identity?.displayName?.takeIf { it.isNotBlank() } ?: "Quarrel",
                                        style = MaterialTheme.typography.headlineMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (showStreaksAndScore && identity != null) {
                                        ScorePill(
                                            score = identity.snapScore,
                                            onClick = onOpenProfile,
                                            modifier = Modifier.testTag("chat_header_score_pill")
                                        )
                                    }
                                }
                            if (showActivityStatus && identity != null && identity.activityType.isNotBlank()) {
                                Text(
                                    text = ActivityType.formatDisplay(identity.activityType, identity.activityDetail),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SnapBlue,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = onOpenQrConnect,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .minimumInteractiveComponentSize()
                                .testTag("chat_add_peer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PersonAdd,
                                contentDescription = "Ajouter un ami",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .minimumInteractiveComponentSize()
                                .testTag("chat_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = "Paramètres",
                                tint = SnapYellow,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            if (peers.isNotEmpty()) {
                item(key = "chat_search") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                "Rechercher un ami ou groupe…",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp)
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Effacer",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(50),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = SnapYellow.copy(alpha = 0.7f),
                            unfocusedBorderColor = Color.Transparent
                        )
                    )
                }
            }

            items(
                items = pendingServerPeers,
                key = { "chat_srv_req_${it.peerId}" }
            ) { pending ->
                PendingServerFriendBanner(
                    peer = pending,
                    onApprove = { onApproveServerPeer(pending.peerId) },
                    onReject = { onRejectServerPeer(pending.peerId) }
                )
            }

            items(
                items = p2pStatus.pendingPeerRequests,
                key = { "chat_req_${it.peerId}" }
            ) { req ->
                PendingPeerRequestBanner(
                    request = req,
                    onAccept = { onAcceptPendingRequest(req) },
                    onDismiss = { onDismissPendingRequest(req.peerId) }
                )
            }

            if (peers.isEmpty()) {
                item(key = "empty_chat") {
                    Card(
                        shape = RoundedCornerShape(26.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(SnapYellow.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Chat,
                                    contentDescription = null,
                                    tint = SnapYellow,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.chat_empty_title),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = stringResource(R.string.chat_empty_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = onOpenQrConnect,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .minimumInteractiveComponentSize(),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = SnapYellow)
                            ) {
                                Text(
                                    text = "Ajouter des amis",
                                    color = SnapYellowInk,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            } else if (filteredPeers.isEmpty()) {
                item(key = "no_search_results") {
                    Text(
                        text = "Aucun ami trouvé pour « $searchQuery »",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp)
                    )
                }
            } else {
                items(items = filteredPeers, key = { it.peerId }) { peer ->
                    val latest = latestByPeer[peer.peerId]
                    ChatPeerRowCard(
                        peer = peer,
                        latestMessage = latest,
                        showStreaks = showStreaksAndScore,
                        showActivity = showActivityStatus,
                        onClick = { onSelectPeer(peer.peerId) },
                        onAvatarClick = { onOpenPeerProfile(peer) },
                        onQuickCamera = onOpenCameraTab
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun ChatPeerRowCard(
    peer: PeerEntity,
    latestMessage: ChatMessageEntity?,
    showStreaks: Boolean,
    showActivity: Boolean,
    onClick: () -> Unit,
    onAvatarClick: () -> Unit,
    onQuickCamera: (() -> Unit)? = null
) {
    val hasUnread = peer.unreadCount > 0
    val isUnreadPhoto = hasUnread && latestMessage != null && !latestMessage.isDeleted && latestMessage.imagePath != null

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("chat_peer_row_${peer.peerId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PeerAvatar(
                name = peer.displayName,
                peerId = peer.peerId,
                size = 52.dp,
                isOnline = if (peer.isGroup) null else peer.isOnline,
                avatarPath = peer.avatarPath,
                isGroup = peer.isGroup,
                onClick = onAvatarClick
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = peer.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (hasUnread) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (showStreaks && peer.streakCount > 0) {
                        StreakBadge(streakCount = peer.streakCount)
                    }
                }

                if (showActivity && !peer.isGroup && peer.activityType.isNotBlank()) {
                    Text(
                        text = ActivityType.formatDisplay(peer.activityType, peer.activityDetail),
                        style = MaterialTheme.typography.labelSmall,
                        color = SnapBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val snapColor = when {
                        isUnreadPhoto -> SnapPink
                        hasUnread -> SnapBlue
                        latestMessage?.isFromMe == true && latestMessage.deliveryStatus == DeliveryStatus.DELIVERED -> CyberEmerald
                        latestMessage?.isFromMe == true -> SnapBlue
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val snapFilled = hasUnread || (latestMessage?.isFromMe == true && !latestMessage.isDeleted)

                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .then(
                                if (snapFilled) {
                                    Modifier.background(snapColor)
                                } else {
                                    Modifier.border(1.5.dp, snapColor.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                                }
                            )
                    )

                    if (latestMessage != null) {
                        if (latestMessage.isFromMe && !latestMessage.isDeleted) {
                            Icon(
                                imageVector = if (latestMessage.deliveryStatus == DeliveryStatus.DELIVERED) {
                                    Icons.Filled.DoneAll
                                } else {
                                    Icons.Filled.Schedule
                                },
                                contentDescription = null,
                                tint = if (latestMessage.deliveryStatus == DeliveryStatus.DELIVERED) {
                                    CyberEmerald
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                },
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        val preview = when {
                            isUnreadPhoto -> "Nouvelle photo"
                            hasUnread && latestMessage.text.isNotBlank() -> latestMessage.text
                            latestMessage.isDeleted -> "Message supprimé"
                            latestMessage.isContentHidden -> "🔒 Contenu masqué"
                            latestMessage.imagePath != null && latestMessage.text.isBlank() ->
                                if (latestMessage.isFromMe) "Photo envoyée" else "Photo reçue"
                            latestMessage.isFromMe -> "Envoyé • ${latestMessage.text}"
                            peer.isGroup && latestMessage.senderName.isNotBlank() ->
                                "${latestMessage.senderName} : ${latestMessage.text}"
                            else -> latestMessage.text
                        }
                        Text(
                            text = preview,
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = if (latestMessage.isDeleted || latestMessage.isContentHidden) FontStyle.Italic else FontStyle.Normal,
                            color = when {
                                isUnreadPhoto -> SnapPink
                                hasUnread -> SnapBlue
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    } else {
                        Text(
                            text = if (peer.isGroup) "Appuyer pour chatter" else "Nouvel ami • Toucher pour discuter",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (latestMessage != null) {
                        Text(
                            text = "• ${formatRelativeTime(latestMessage.timestamp)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            when {
                isUnreadPhoto -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SnapPink.copy(alpha = 0.16f),
                        modifier = Modifier.testTag("unseen_photo_indicator_${peer.peerId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Image,
                                contentDescription = "Photo non vue",
                                tint = SnapPink,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Photo",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = SnapPink
                            )
                        }
                    }
                }
                hasUnread -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = SnapBlue.copy(alpha = 0.18f),
                        modifier = Modifier.testTag("unread_msg_indicator_${peer.peerId}")
                    ) {
                        Text(
                            text = "${peer.unreadCount}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = SnapBlue,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                onQuickCamera != null -> {
                    IconButton(
                        onClick = onQuickCamera,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                            .minimumInteractiveComponentSize()
                            .testTag("chat_quick_camera_${peer.peerId}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = "Envoyer une photo",
                            tint = SnapYellow,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
