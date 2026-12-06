package fr.galaxie.quarrel.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import fr.galaxie.quarrel.R
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.local.ActivityType
import fr.galaxie.quarrel.data.local.FeedPostEntity
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.PostSourceType
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.federation.FederationSyncState
import fr.galaxie.quarrel.p2p.P2pStatus
import fr.galaxie.quarrel.p2p.PeerInvitePayload
import fr.galaxie.quarrel.ui.components.ActivityStatusPill
import fr.galaxie.quarrel.ui.components.DiscreetServerStatusBadge
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.components.formatRelativeTime
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapPink
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    identity: LocalIdentity?,
    isSelfOnline: Boolean,
    peers: List<PeerEntity>,
    pendingServerPeers: List<PeerEntity>,
    servers: List<ServerEntity>,
    posts: List<FeedPostEntity>,
    p2pStatus: P2pStatus,
    federationSyncState: FederationSyncState,
    pendingOutboxCount: Int,
    onSyncNow: () -> Unit,
    onOpenQrConnect: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenCameraTab: () -> Unit,
    onPublishTextPost: (String) -> Unit,
    onToggleLike: (String) -> Unit,
    onEditPost: (String, String) -> Unit,
    onDeletePost: (String) -> Unit,
    onReplyToPost: (FeedPostEntity, PeerEntity?) -> Unit,
    onOpenPeerProfile: (PeerEntity) -> Unit,
    onOpenChat: ((String) -> Unit)? = null,
    onBlockPeer: (String) -> Unit = {},
    onAcceptPendingRequest: (PeerInvitePayload) -> Unit,
    onDismissPendingRequest: (String) -> Unit,
    onApproveServerPeer: (String) -> Unit,
    onRejectServerPeer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var draftText by remember { mutableStateOf("") }
    var zoomedImageModel by remember { mutableStateOf<Any?>(null) }
    var postToEdit by remember { mutableStateOf<FeedPostEntity?>(null) }
    var postToDeleteId by remember { mutableStateOf<String?>(null) }
    var peerToBlock by remember { mutableStateOf<PeerEntity?>(null) }
    var pendingServerPeerToReject by remember { mutableStateOf<PeerEntity?>(null) }
    var pendingP2pPeerToDismiss by remember { mutableStateOf<PeerInvitePayload?>(null) }
    var manualRefreshPending by remember { mutableStateOf(false) }

    val showActivity = identity?.shareActivityStatus ?: true
    val isSyncing = p2pStatus.isSyncing || federationSyncState.isSyncing
    val isRefreshing = manualRefreshPending

    LaunchedEffect(manualRefreshPending, isSyncing) {
        if (manualRefreshPending && !isSyncing) {
            delay(500L)
            manualRefreshPending = false
        }
    }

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
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
            item(key = "header") {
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
                        Column {
                            Text(
                                text = "Amis",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = if (peers.isEmpty()) "Moments entre amis"
                                else "${peers.count { !it.isGroup }} ami(s) • Moments entre amis",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        DiscreetServerStatusBadge(
                            servers = servers,
                            isSyncing = isSyncing,
                            onSyncNow = onSyncNow
                        )
                        IconButton(
                            onClick = onOpenQrConnect,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .minimumInteractiveComponentSize()
                                .testTag("feed_add_peer_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PersonAdd,
                                contentDescription = "Ajouter un ami",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            val storyFriends = peers.filter { !it.isGroup }
            if (storyFriends.isNotEmpty()) {
                item(key = "friends_story_strip") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(storyFriends, key = { "story_${it.peerId}" }) { friend ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .widthIn(min = 70.dp, max = 94.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onOpenPeerProfile(friend) }
                                    .padding(horizontal = 4.dp, vertical = 4.dp)
                                    .testTag("story_ring_peer_${friend.peerId}")
                            ) {
                                PeerAvatar(
                                    name = friend.displayName,
                                    peerId = friend.peerId,
                                    size = 56.dp,
                                    isOnline = friend.isOnline,
                                    avatarPath = friend.avatarPath
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = friend.displayName.substringBefore(" "),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (showActivity && friend.activityType.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Surface(
                                        shape = RoundedCornerShape(50),
                                        color = SnapBlue.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = ActivityType.formatDisplay(friend.activityType, friend.activityDetail),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SnapBlue,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            items(
                items = pendingServerPeers,
                key = { "srv_req_${it.peerId}" }
            ) { pendingPeer ->
                PendingServerFriendBanner(
                    peer = pendingPeer,
                    onApprove = { onApproveServerPeer(pendingPeer.peerId) },
                    onReject = { pendingServerPeerToReject = pendingPeer }
                )
            }

            items(
                items = p2pStatus.pendingPeerRequests,
                key = { "req_${it.peerId}" }
            ) { req ->
                PendingPeerRequestBanner(
                    request = req,
                    onAccept = { onAcceptPendingRequest(req) },
                    onDismiss = { pendingP2pPeerToDismiss = req }
                )
            }

            item(key = "composer") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PeerAvatar(
                                name = identity?.displayName ?: "Moi",
                                peerId = identity?.peerId ?: "me",
                                size = 38.dp,
                                isOnline = isSelfOnline,
                                presenceStatus = if (!isSelfOnline) "offline" else if (identity?.discordUserId?.isNotBlank() == true) identity.discordStatus else "online",
                                avatarPath = identity?.avatarPath,
                                onClick = onOpenProfile
                            )
                            OutlinedTextField(
                                value = draftText,
                                onValueChange = { if (it.length <= 280) draftText = it },
                                placeholder = {
                                    Text(
                                        "Partager un moment avec tes amis…",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tweet_composer_input"),
                                maxLines = 3,
                                shape = RoundedCornerShape(20.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    focusedBorderColor = SnapYellow.copy(alpha = 0.7f),
                                    unfocusedBorderColor = Color.Transparent
                                )
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = SnapBlue.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(onClick = onOpenCameraTab)
                                    .minimumInteractiveComponentSize()
                                    .testTag("composer_camera_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CameraAlt,
                                        contentDescription = "Prendre une photo",
                                        tint = SnapBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Photo",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = SnapBlue
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    onPublishTextPost(draftText)
                                    draftText = ""
                                },
                                enabled = draftText.isNotBlank(),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("publish_tweet_button"),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SnapYellow,
                                    contentColor = SnapYellowInk
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Publier",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Publier", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (posts.isEmpty()) {
                item(key = "empty_feed") {
                    EmptyFeedCard(
                        onOpenQrConnect = onOpenQrConnect,
                        onOpenCameraTab = onOpenCameraTab
                    )
                }
            } else {
                items(items = posts, key = { it.id }) { post ->
                    val isMine = post.authorId == identity?.peerId ||
                        (post.authorNostrPubHex != null && post.authorNostrPubHex == identity?.nostrPublicKeyHex)
                    val peer = peers.find {
                        !it.isGroup && (
                            it.peerId == post.authorId ||
                                (post.authorNostrPubHex != null && it.nostrPubHex.equals(post.authorNostrPubHex, ignoreCase = true))
                            )
                    }
                    FeedPostCard(
                        post = post,
                        isMine = isMine,
                        isSelfOnline = isSelfOnline,
                        peer = peer,
                        allPeers = peers,
                        myIdentity = identity,
                        showActivity = showActivity,
                        myAvatarPath = identity?.avatarPath,
                        onToggleLike = { onToggleLike(post.id) },
                        onEdit = { postToEdit = post },
                        onDelete = { postToDeleteId = post.id },
                        onAvatarClick = {
                            if (isMine) {
                                onOpenProfile()
                            } else if (peer != null) {
                                onOpenPeerProfile(peer)
                            }
                        },
                        onReplyWithPost = {
                            if (!isMine) {
                                onReplyToPost(post, peer)
                            }
                        },
                        onOpenPeerProfile = {
                            if (peer != null) {
                                onOpenPeerProfile(peer)
                            }
                        },
                        onOpenChat = onOpenChat,
                        onBlockAuthor = {
                            if (peer != null) {
                                peerToBlock = peer
                            }
                        },
                        onImageClick = { model -> zoomedImageModel = model }
                    )
                }
            }
        }
        }
    }

    if (zoomedImageModel != null) {
        Dialog(
            onDismissRequest = { zoomedImageModel = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.96f))
                    .clickable { zoomedImageModel = null },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = zoomedImageModel,
                    contentDescription = "Photo en plein écran",
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    contentScale = ContentScale.Fit
                )
                IconButton(
                    onClick = { zoomedImageModel = null },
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

    postToEdit?.let { targetPost ->
        val hasImage = !targetPost.imagePath.isNullOrBlank() || !targetPost.remoteImageUrl.isNullOrBlank()
        var editedCaption by remember(targetPost.id) { mutableStateOf(targetPost.caption) }
        val trimmedCaption = editedCaption.trim()
        val canSave = trimmedCaption != targetPost.caption.trim() && (trimmedCaption.isNotEmpty() || hasImage)

        AlertDialog(
            onDismissRequest = { postToEdit = null },
            title = { Text("Modifier la publication") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editedCaption,
                        onValueChange = { if (it.length <= 280) editedCaption = it },
                        placeholder = {
                            Text(
                                if (hasImage) "Ajouter ou modifier une légende…"
                                else "Écris ton message…"
                            )
                        },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("feed_edit_post_input"),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SnapYellow,
                            focusedLabelColor = SnapYellow
                        )
                    )
                    Text(
                        text = "${editedCaption.length}/280",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.End)
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onEditPost(targetPost.id, trimmedCaption)
                        postToEdit = null
                    },
                    enabled = canSave,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SnapYellow,
                        contentColor = SnapYellowInk
                    ),
                    modifier = Modifier.testTag("feed_edit_post_confirm")
                ) {
                    Text("Enregistrer", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { postToEdit = null },
                    modifier = Modifier.testTag("feed_edit_post_cancel")
                ) {
                    Text("Annuler")
                }
            }
        )
    }

    postToDeleteId?.let { targetPostId ->
        AlertDialog(
            onDismissRequest = { postToDeleteId = null },
            title = { Text("Supprimer cette publication ?") },
            text = { Text("Cette action supprimera définitivement cette publication de ton fil.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePost(targetPostId)
                        postToDeleteId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WarmCoral)
                ) {
                    Text("Supprimer")
                }
            },
            dismissButton = {
                TextButton(onClick = { postToDeleteId = null }) {
                    Text("Annuler")
                }
            }
        )
    }

    pendingServerPeerToReject?.let { targetPeer ->
        AlertDialog(
            onDismissRequest = { pendingServerPeerToReject = null },
            title = { Text("Supprimer la demande de ${targetPeer.displayName} ?") },
            text = { Text("Cette demande d’ami sera refusée et retirée de ta liste.") },
            confirmButton = {
                Button(
                    onClick = {
                        onRejectServerPeer(targetPeer.peerId)
                        pendingServerPeerToReject = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WarmCoral)
                ) {
                    Text("Supprimer")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingServerPeerToReject = null }) {
                    Text("Annuler")
                }
            }
        )
    }

    pendingP2pPeerToDismiss?.let { req ->
        AlertDialog(
            onDismissRequest = { pendingP2pPeerToDismiss = null },
            title = { Text("Supprimer la demande de ${req.displayName} ?") },
            text = { Text("Cette demande d’ami à proximité sera supprimée.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDismissPendingRequest(req.peerId)
                        pendingP2pPeerToDismiss = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WarmCoral)
                ) {
                    Text("Supprimer")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingP2pPeerToDismiss = null }) {
                    Text("Annuler")
                }
            }
        )
    }

    peerToBlock?.let { targetPeer ->
        AlertDialog(
            onDismissRequest = { peerToBlock = null },
            title = { Text("Bloquer ${targetPeer.displayName} ?") },
            text = {
                Text("Cet utilisateur ne pourra plus t’envoyer de messages ni voir tes publications. Tu pourras le débloquer depuis Paramètres > Confidentialité.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onBlockPeer(targetPeer.peerId)
                        peerToBlock = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WarmCoral),
                    modifier = Modifier.testTag("confirm_block_peer_feed_button")
                ) {
                    Text("Bloquer")
                }
            },
            dismissButton = {
                TextButton(onClick = { peerToBlock = null }) {
                    Text("Annuler")
                }
            }
        )
    }
}

@Composable
fun PendingServerFriendBanner(
    peer: PeerEntity,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, SnapYellow.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PeerAvatar(
                    name = peer.displayName,
                    peerId = peer.peerId,
                    size = 40.dp,
                    avatarPath = peer.avatarPath
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = peer.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Veut t’ajouter en ami",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onReject) {
                    Text("Ignorer", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    onClick = onApprove,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = SnapYellow)
                ) {
                    Text("Accepter", color = SnapYellowInk, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun PendingPeerRequestBanner(
    request: PeerInvitePayload,
    onAccept: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, SnapBlue.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PeerAvatar(name = request.displayName, peerId = request.peerId, size = 40.dp)
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = request.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Veut t’ajouter à proximité",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDismiss) {
                    Text("Ignorer", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    onClick = onAccept,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = SnapYellow)
                ) {
                    Text("Accepter", color = SnapYellowInk, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun FeedPostCard(
    post: FeedPostEntity,
    isMine: Boolean,
    isSelfOnline: Boolean,
    peer: PeerEntity?,
    allPeers: List<PeerEntity>,
    myIdentity: LocalIdentity?,
    showActivity: Boolean,
    myAvatarPath: String?,
    onToggleLike: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAvatarClick: () -> Unit,
    onReplyWithPost: () -> Unit,
    onOpenPeerProfile: () -> Unit,
    onOpenChat: ((String) -> Unit)? = null,
    onBlockAuthor: () -> Unit,
    onImageClick: (Any) -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val imageModel: Any? = remember(post.imagePath, post.remoteImageUrl) {
        when {
            post.imagePath != null && File(post.imagePath).exists() -> File(post.imagePath)
            !post.remoteImageUrl.isNullOrBlank() -> post.remoteImageUrl
            else -> null
        }
    }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("feed_post_card_${post.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onAvatarClick)
                ) {
                    if (!post.authorAvatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = post.authorAvatarUrl,
                            contentDescription = post.authorName,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        PeerAvatar(
                            name = post.authorName,
                            peerId = post.authorId,
                            size = 40.dp,
                            isOnline = if (isMine) isSelfOnline else peer?.isOnline,
                            avatarPath = if (isMine) myAvatarPath else peer?.avatarPath,
                            onClick = onAvatarClick
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isMine && !post.authorName.contains("(Moi)")) "${post.authorName} (Moi)" else post.authorName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append(formatRelativeTime(post.timestamp))
                                if (post.isEdited) append(" • Modifié")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!isMine && peer != null && !peer.isGroup && showActivity && peer.activityType.isNotBlank()) {
                            ActivityStatusPill(
                                activityType = peer.activityType,
                                activityDetail = peer.activityDetail,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        val audienceIds = remember(post.audiencePeerId) {
                            post.audiencePeerId
                                ?.split(",")
                                ?.map { it.trim() }
                                ?.filter { it.isNotBlank() }
                                .orEmpty()
                        }
                        val targetedPeers = remember(audienceIds, allPeers) {
                            audienceIds.mapNotNull { id -> allPeers.find { it.peerId == id } }
                        }
                        val cleanedAudienceLabel = remember(post.audienceLabel) {
                            post.audienceLabel
                                .removePrefix("Uniquement : groupe ")
                                .removePrefix("Uniquement : ")
                                .trim()
                                .takeIf { it != "Uniquement pour toi" }
                                .orEmpty()
                        }
                        if (audienceIds.isNotEmpty() || cleanedAudienceLabel.isNotBlank()) {
                            val audienceText = when {
                                targetedPeers.isNotEmpty() -> targetedPeers.joinToString(", ") { it.displayName }
                                cleanedAudienceLabel.isNotBlank() -> cleanedAudienceLabel
                                else -> "Discussion privée"
                            }
                            val isGroupAudience = targetedPeers.any { it.isGroup } ||
                                post.audienceLabel.contains("groupe", ignoreCase = true) ||
                                audienceIds.any { it.startsWith("group_") }
                            val singleTargetChatId = targetedPeers.singleOrNull()?.peerId
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = SnapYellow.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .padding(top = 3.dp)
                                    .clip(RoundedCornerShape(50))
                                    .let { m ->
                                        if (singleTargetChatId != null && onOpenChat != null) {
                                            m.clickable { onOpenChat(singleTargetChatId) }
                                        } else m
                                    }
                                    .testTag("feed_post_audience_badge_${post.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isGroupAudience) Icons.Filled.Group else Icons.AutoMirrored.Filled.Chat,
                                        contentDescription = "Chat cible : $audienceText",
                                        tint = SnapYellow,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = audienceText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = SnapYellow,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (post.filterName != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SnapBlue.copy(alpha = 0.14f))
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = post.filterName,
                                style = MaterialTheme.typography.labelSmall,
                                color = SnapBlue
                            )
                        }
                    }

                    val canDmFromMenu = !isMine && (post.sourceType == PostSourceType.P2P || post.authorNostrPubHex != null)
                    val hasAnyMenuAction = isMine || canDmFromMenu || peer != null
                    if (hasAnyMenuAction) {
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("feed_post_menu_${post.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = "Options de la publication",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                if (isMine) {
                                    DropdownMenuItem(
                                        text = { Text("Modifier") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.Edit, contentDescription = null)
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            onEdit()
                                        },
                                        modifier = Modifier.testTag("feed_post_edit_${post.id}")
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Supprimer", color = WarmCoral) },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Filled.DeleteOutline,
                                                contentDescription = null,
                                                tint = WarmCoral
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            onDelete()
                                        },
                                        modifier = Modifier.testTag("feed_post_delete_${post.id}")
                                    )
                                } else {
                                    if (canDmFromMenu) {
                                        DropdownMenuItem(
                                            text = { Text("Répondre") },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.AutoMirrored.Filled.Chat,
                                                    contentDescription = null,
                                                    tint = SnapBlue
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onReplyWithPost()
                                            }
                                        )
                                    }
                                    if (peer != null) {
                                        DropdownMenuItem(
                                            text = { Text("Voir le profil") },
                                            leadingIcon = {
                                                Icon(Icons.Filled.Person, contentDescription = null)
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onOpenPeerProfile()
                                            }
                                        )
                                        HorizontalDivider()
                                        DropdownMenuItem(
                                            text = { Text("Bloquer ${peer.displayName}", color = WarmCoral) },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Filled.Block,
                                                    contentDescription = null,
                                                    tint = WarmCoral
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                onBlockAuthor()
                                            },
                                            modifier = Modifier.testTag("feed_post_block_${post.id}")
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (imageModel != null) {
                AsyncImage(
                    model = imageModel,
                    contentDescription = "Photo partagée par ${post.authorName}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 200.dp, max = 380.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onImageClick(imageModel) },
                    contentScale = ContentScale.Crop
                )
            }

            if (post.caption.isNotBlank()) {
                Text(
                    text = post.caption,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (post.isLikedByMe) SnapPink.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            )
                            .clickable(onClick = onToggleLike)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (post.isLikedByMe) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = "Aimer",
                            tint = if (post.isLikedByMe) SnapPink else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (post.likesCount > 0) "${post.likesCount}" else "J’aime",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (post.isLikedByMe) SnapPink else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    val likedNames = remember(post.likedByJson, allPeers, myIdentity) {
                        val arr = runCatching { JSONArray(post.likedByJson) }.getOrNull() ?: return@remember emptyList()
                        val myIds = setOfNotNull(
                            "me",
                            myIdentity?.peerId,
                            myIdentity?.nostrPublicKeyHex?.lowercase()
                        )
                        buildList {
                            for (i in 0 until arr.length()) {
                                val actor = arr.optString(i).trim()
                                if (actor.isBlank()) continue
                                val label = when {
                                    actor.lowercase() in myIds -> "Moi"
                                    else -> allPeers.find {
                                        !it.isGroup && (
                                            it.peerId == actor ||
                                                it.nostrPubHex.equals(actor, ignoreCase = true)
                                            )
                                    }?.displayName
                                }
                                if (!label.isNullOrBlank() && label !in this) add(label)
                            }
                        }
                    }
                    if (likedNames.isNotEmpty()) {
                        Text(
                            text = "♥ ${likedNames.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }

                    val canDm = !isMine && (post.sourceType == PostSourceType.P2P || post.authorNostrPubHex != null)
                    if (canDm) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(SnapBlue.copy(alpha = 0.14f))
                                .clickable(onClick = onReplyWithPost)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = "Répondre en message",
                                tint = SnapBlue,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Répondre",
                                style = MaterialTheme.typography.labelMedium,
                                color = SnapBlue
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyFeedCard(
    onOpenQrConnect: () -> Unit,
    onOpenCameraTab: () -> Unit
) {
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
                    .background(SnapBlue.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Group,
                    contentDescription = null,
                    tint = SnapBlue,
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = stringResource(R.string.feed_empty_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.feed_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOpenQrConnect,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .minimumInteractiveComponentSize(),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    )
                ) {
                    Text("Ajouter un ami")
                }
                Button(
                    onClick = onOpenCameraTab,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .minimumInteractiveComponentSize(),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SnapYellow,
                        contentColor = SnapYellowInk
                    )
                ) {
                    Text("Prendre photo", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
