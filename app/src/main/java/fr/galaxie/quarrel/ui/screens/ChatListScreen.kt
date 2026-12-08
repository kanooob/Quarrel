package fr.galaxie.quarrel.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.galaxie.quarrel.R
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.local.ActivityType
import fr.galaxie.quarrel.data.local.ChatMessageEntity
import fr.galaxie.quarrel.data.local.DeliveryStatus
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.federation.DiscordClient
import fr.galaxie.quarrel.p2p.P2pStatus
import fr.galaxie.quarrel.ui.components.ActivityCustomIcon
import fr.galaxie.quarrel.ui.components.DiscreetServerStatusBadge
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.components.StreakBadge
import fr.galaxie.quarrel.ui.components.activityAccentColor
import fr.galaxie.quarrel.ui.components.effectiveStreakCount
import fr.galaxie.quarrel.ui.components.formatElapsedSince
import fr.galaxie.quarrel.ui.components.isStreakExpiringSoon
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapPink
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatListScreen(
    identity: LocalIdentity?,
    isSelfOnline: Boolean,
    peers: List<PeerEntity>,
    pendingServerPeers: List<PeerEntity>,
    servers: List<ServerEntity>,
    latestMessages: List<ChatMessageEntity>,
    isPeersLoaded: Boolean = true,
    isMessagesLoaded: Boolean = true,
    p2pStatus: P2pStatus,
    federationMessage: String?,
    pendingOutboxCount: Int,
    onSyncNow: () -> Unit,
    onOpenQrConnect: () -> Unit,
    onOpenProfile: () -> Unit,
    onQuickCameraForPeer: ((PeerEntity) -> Unit)? = null,
    onSelectPeer: (String) -> Unit,
    onOpenPeerProfile: (PeerEntity) -> Unit,
    modifier: Modifier = Modifier,
    isFederationSyncing: Boolean = false
) {
    var searchQuery by remember { mutableStateOf("") }
    var manualRefreshPending by remember { mutableStateOf(false) }
    val isSyncing = p2pStatus.isSyncing || isFederationSyncing
    val isRefreshing = manualRefreshPending
    val pendingRequestsCount = pendingServerPeers.size + p2pStatus.pendingPeerRequests.size
    val showStartupSkeleton = (!isPeersLoaded || !isMessagesLoaded) && peers.isEmpty()

    LaunchedEffect(manualRefreshPending, isSyncing) {
        if (manualRefreshPending && !isSyncing) {
            delay(500L)
            manualRefreshPending = false
        }
    }

    val latestByPeer = remember(latestMessages) {
        latestMessages.associateBy { it.peerId }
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
    val todayDay = remember { NexoRepository.epochDayLocal(System.currentTimeMillis()) }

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
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                item(key = "chat_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(onClick = onOpenProfile)
                                .minimumInteractiveComponentSize()
                                .padding(horizontal = 2.dp, vertical = 2.dp)
                                .testTag("chat_header_profile_button")
                        ) {
                            if (identity != null) {
                                PeerAvatar(
                                    name = identity.displayName,
                                    peerId = identity.peerId,
                                    size = 38.dp,
                                    isOnline = isSelfOnline,
                                    presenceStatus = if (isSelfOnline) "online" else "offline",
                                    avatarPath = identity.avatarPath
                                )
                            }
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = identity?.displayName?.takeIf { it.isNotBlank() } ?: "Quarrel",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (identity != null && identity.activityType.isNotBlank()) {
                                    val accent = activityAccentColor(identity.activityType)
                                    val headline = ActivityType.formatHeadline(identity.activityType, identity.activityDetail)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        ActivityCustomIcon(
                                            activityType = identity.activityType,
                                            size = 13.dp,
                                            tint = accent
                                        )
                                        Text(
                                            text = if (showActivityStatus) headline else "$headline (masqué)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = accent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else if (identity != null && (identity.discordUserId.isNotBlank() || identity.discordUsername.isNotBlank())) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SportsEsports,
                                            contentDescription = null,
                                            tint = Color(0xFF7983F5),
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = if (identity.discordUserId.isNotBlank()) {
                                                "Discord • ${DiscordClient.formatStatusLabel(identity.discordStatus)}"
                                            } else {
                                                "Discord • @${identity.discordUsername}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = Color(0xFF7983F5),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DiscreetServerStatusBadge(
                                servers = servers,
                                isSyncing = isSyncing,
                                onSyncNow = onSyncNow
                            )
                            Box {
                                IconButton(
                                    onClick = onOpenQrConnect,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
                                        .minimumInteractiveComponentSize()
                                        .testTag("chat_add_peer_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.PersonAdd,
                                        contentDescription = "Ajouter un ami",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                if (pendingRequestsCount > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(3.dp),
                                        color = SnapYellow,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .testTag("chat_pending_requests_badge")
                                    ) {
                                        Text(
                                            text = "$pendingRequestsCount",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = SnapYellowInk,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (peers.isNotEmpty()) {
                    item(key = "chat_search") {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 2.dp)
                                .height(40.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp)
                                )
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Rechercher un ami ou groupe…",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(
                                            color = MaterialTheme.colorScheme.onSurface
                                        ),
                                        cursorBrush = SolidColor(SnapYellow),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("chat_search_input")
                                    )
                                }
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Effacer",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (showStartupSkeleton) {
                    items(count = 6, key = { "chat_skeleton_$it" }) {
                        ChatPeerSkeletonRow()
                    }
                } else if (peers.isEmpty()) {
                    item(key = "empty_chat") {
                        Card(
                            shape = RoundedCornerShape(6.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(SnapYellow.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Chat,
                                        contentDescription = null,
                                        tint = SnapYellow,
                                        modifier = Modifier.size(24.dp)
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
                                        .height(48.dp)
                                        .minimumInteractiveComponentSize(),
                                    shape = RoundedCornerShape(4.dp),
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
                            todayDay = todayDay,
                            showStreaks = showStreaksAndScore,
                            showActivity = true,
                            onClick = { onSelectPeer(peer.peerId) },
                            onAvatarClick = { onOpenPeerProfile(peer) },
                            onQuickCamera = if (onQuickCameraForPeer != null) {
                                { onQuickCameraForPeer(peer) }
                            } else null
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
    todayDay: Long,
    showStreaks: Boolean,
    showActivity: Boolean,
    onClick: () -> Unit,
    onAvatarClick: () -> Unit,
    onQuickCamera: (() -> Unit)? = null
) {
    val hasUnread = peer.unreadCount > 0
    val isUnreadPhoto = hasUnread && latestMessage != null && !latestMessage.isDeleted && latestMessage.imagePath != null
    val activeStreak = effectiveStreakCount(peer, todayDay)
    val expiringStreak = isStreakExpiringSoon(peer, todayDay)

    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .testTag("chat_peer_row_${peer.peerId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PeerAvatar(
                name = peer.displayName,
                peerId = peer.peerId,
                size = 42.dp,
                isOnline = if (peer.isGroup) null else peer.isOnline,
                presenceStatus = if (peer.isGroup) null else if (peer.isOnline) "online" else "offline",
                avatarPath = peer.avatarPath,
                isGroup = peer.isGroup,
                onClick = onAvatarClick
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = peer.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (hasUnread) FontWeight.ExtraBold else FontWeight.SemiBold,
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

                if (showActivity && !peer.isGroup && peer.activityType.isNotBlank()) {
                    val accent = activityAccentColor(peer.activityType)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        ActivityCustomIcon(
                            activityType = peer.activityType,
                            size = 13.dp,
                            tint = accent
                        )
                        Text(
                            text = ActivityType.formatHeadline(peer.activityType, peer.activityDetail),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val statusColor = when {
                        latestMessage == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        latestMessage.isDeleted -> MaterialTheme.colorScheme.onSurfaceVariant
                        isUnreadPhoto -> SnapPink
                        hasUnread -> SnapBlue
                        latestMessage.isFromMe && latestMessage.deliveryStatus == DeliveryStatus.READ -> SnapBlue
                        latestMessage.isFromMe && latestMessage.deliveryStatus == DeliveryStatus.DELIVERED -> CyberEmerald
                        latestMessage.isFromMe -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    if (latestMessage != null) {
                        if (latestMessage.isFromMe && !latestMessage.isDeleted) {
                            Icon(
                                imageVector = if (latestMessage.deliveryStatus == DeliveryStatus.QUEUED) {
                                    Icons.Filled.Schedule
                                } else {
                                    Icons.Filled.DoneAll
                                },
                                contentDescription = null,
                                tint = statusColor,
                                modifier = Modifier.size(12.dp)
                            )
                        }

                        val statusLabel = when {
                            latestMessage.isDeleted -> "Supprimé"
                            latestMessage.isFromMe -> when (latestMessage.deliveryStatus) {
                                DeliveryStatus.READ -> "Vu"
                                DeliveryStatus.DELIVERED -> "Remis"
                                else -> "En attente"
                            }
                            isUnreadPhoto -> "Nouvelle photo"
                            hasUnread -> "Reçu"
                            else -> "Vu"
                        }

                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontStyle = if (latestMessage.isDeleted) FontStyle.Italic else FontStyle.Normal,
                            fontWeight = if (hasUnread) FontWeight.Bold else FontWeight.Medium,
                            color = statusColor,
                            maxLines = 1
                        )

                        Text(
                            text = "• ${formatElapsedSince(latestMessage.timestamp)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = if (peer.isGroup) "Nouveau groupe" else "Nouvel ami",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            when {
                isUnreadPhoto -> {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = SnapPink.copy(alpha = 0.16f),
                        modifier = Modifier.testTag("unseen_photo_indicator_${peer.peerId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Image,
                                contentDescription = "Photo non vue",
                                tint = SnapPink,
                                modifier = Modifier.size(13.dp)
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
                        shape = RoundedCornerShape(4.dp),
                        color = SnapBlue.copy(alpha = 0.18f),
                        modifier = Modifier.testTag("unread_msg_indicator_${peer.peerId}")
                    ) {
                        Text(
                            text = "${peer.unreadCount}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = SnapBlue,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                onQuickCamera != null -> {
                    IconButton(
                        onClick = onQuickCamera,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (showStreaks && expiringStreak) WarmCoral.copy(alpha = 0.2f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                            )
                            .minimumInteractiveComponentSize()
                            .testTag("chat_quick_camera_${peer.peerId}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = "Envoyer une photo",
                            tint = if (showStreaks && expiringStreak) WarmCoral else SnapYellow,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatPeerSkeletonRow() {
    val blockColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chat_skeleton_row")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(blockColor)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.45f)
                        .height(13.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(blockColor)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.30f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(blockColor.copy(alpha = 0.45f))
                )
            }
        }
    }
}
