package fr.galaxie.quarrel.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import fr.galaxie.quarrel.R
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.local.FeedPostEntity
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.PostCommentEntity
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.federation.FederationSyncState
import fr.galaxie.quarrel.p2p.P2pStatus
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.io.File

enum class FeedFilter(val label: String) {
    ALL("Tous"),
    PHOTOS("Photos"),
    TEXT("Textes"),
    MINE("Moi"),
    PRIVATE("Privés")
}

fun filterFeedPosts(
    posts: List<FeedPostEntity>,
    filter: FeedFilter,
    searchQuery: String,
    selectedFriend: PeerEntity?,
    myPeerId: String?,
    myNostrPubHex: String?,
    peers: List<PeerEntity> = emptyList()
): List<FeedPostEntity> {
    val q = searchQuery.trim().lowercase()
    return posts.filter { post ->
        val isMine = (!myPeerId.isNullOrBlank() && post.authorId == myPeerId) ||
            (!myNostrPubHex.isNullOrBlank() && post.authorNostrPubHex.equals(myNostrPubHex, ignoreCase = true))

        if (selectedFriend != null) {
            val matchesFriend = post.authorId == selectedFriend.peerId ||
                (!selectedFriend.nostrPubHex.isNullOrBlank() &&
                    post.authorNostrPubHex.equals(selectedFriend.nostrPubHex, ignoreCase = true))
            if (!matchesFriend) return@filter false
        }

        val hasImage = !post.imagePath.isNullOrBlank() || !post.remoteImageUrl.isNullOrBlank()
        val matchesFilter = when (filter) {
            FeedFilter.ALL -> true
            FeedFilter.PHOTOS -> hasImage
            FeedFilter.TEXT -> !hasImage
            FeedFilter.MINE -> isMine
            FeedFilter.PRIVATE -> !post.audiencePeerId.isNullOrBlank()
        }
        if (!matchesFilter) return@filter false

        if (q.isNotEmpty()) {
            val matchedPeerName = if (isMine) {
                "moi"
            } else {
                peers.find {
                    !it.isGroup && (
                        it.peerId == post.authorId ||
                            (!post.authorNostrPubHex.isNullOrBlank() &&
                                it.nostrPubHex.equals(post.authorNostrPubHex, ignoreCase = true))
                        )
                }?.displayName.orEmpty()
            }
            val matchesQuery = post.caption.lowercase().contains(q) ||
                post.authorName.lowercase().contains(q) ||
                matchedPeerName.lowercase().contains(q)
            if (!matchesQuery) return@filter false
        }
        true
    }
}

fun partitionFeedPosts(
    posts: List<FeedPostEntity>,
    lastSeenTimestamp: Long
): Pair<List<FeedPostEntity>, List<FeedPostEntity>> {
    if (lastSeenTimestamp <= 0L) return emptyList<FeedPostEntity>() to posts
    val unseen = posts.filter { it.timestamp > lastSeenTimestamp }
    val seen = posts.filter { it.timestamp <= lastSeenTimestamp }
    return unseen to seen
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    identity: LocalIdentity?,
    isSelfOnline: Boolean,
    peers: List<PeerEntity>,
    servers: List<ServerEntity>,
    posts: List<FeedPostEntity>,
    commentsByPost: Map<String, List<PostCommentEntity>> = emptyMap(),
    isPeersLoaded: Boolean = true,
    isFeedLoaded: Boolean = true,
    p2pStatus: P2pStatus,
    federationSyncState: FederationSyncState,
    pendingOutboxCount: Int,
    onSyncNow: () -> Unit,
    onOpenQrConnect: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenCameraTab: () -> Unit,
    onToggleLike: (String) -> Unit,
    onAddComment: (String, String) -> Unit = { _, _ -> },
    onDeleteComment: (String, String) -> Unit = { _, _ -> },
    onEditPost: (String, String) -> Unit,
    onDeletePost: (String) -> Unit,
    onOpenPeerProfile: (PeerEntity) -> Unit,
    onOpenChat: ((String) -> Unit)? = null,
    onStartCall: ((PeerEntity) -> Unit)? = null,
    onBlockPeer: (String) -> Unit = {},
    onMarkFeedSeen: (Long) -> Unit = {},
    onShowFeedback: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var zoomedImageModel by remember { mutableStateOf<Any?>(null) }
    var postToEdit by remember { mutableStateOf<FeedPostEntity?>(null) }
    var postToDeleteId by remember { mutableStateOf<String?>(null) }
    var activeCommentsPostId by remember { mutableStateOf<String?>(null) }
    var peerToBlock by remember { mutableStateOf<PeerEntity?>(null) }
    var manualRefreshPending by remember { mutableStateOf(false) }

    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(FeedFilter.ALL) }
    var selectedFriendId by remember { mutableStateOf<String?>(null) }
    var pendingCallFriend by remember { mutableStateOf<PeerEntity?>(null) }

    val callMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val friendToCall = pendingCallFriend
        pendingCallFriend = null
        if (granted && friendToCall != null) {
            onStartCall?.invoke(friendToCall)
        } else if (!granted) {
            onShowFeedback("Permission micro requise pour passer un appel audio.")
        }
    }

    val storyFriends = remember(peers) { peers.filter { !it.isGroup } }
    val friendsCount = storyFriends.size
    val onlineFriendsCount = remember(storyFriends) { storyFriends.count { it.isOnline } }
    val showStorySkeleton = !isPeersLoaded && storyFriends.isEmpty()
    val showFeedSkeleton = !isFeedLoaded && posts.isEmpty()

    val selectedFriend = remember(storyFriends, selectedFriendId) {
        storyFriends.find { it.peerId == selectedFriendId }
    }
    val isFilteredView = selectedFilter != FeedFilter.ALL || searchQuery.isNotBlank() || selectedFriend != null
    val filteredPosts = remember(
        posts,
        selectedFilter,
        searchQuery,
        selectedFriend,
        identity?.peerId,
        identity?.nostrPublicKeyHex,
        peers
    ) {
        filterFeedPosts(
            posts = posts,
            filter = selectedFilter,
            searchQuery = searchQuery,
            selectedFriend = selectedFriend,
            myPeerId = identity?.peerId,
            myNostrPubHex = identity?.nostrPublicKeyHex,
            peers = peers
        )
    }

    val initialWatermark = remember(identity?.peerId) {
        identity?.lastSeenFeedTimestamp ?: 0L
    }
    val (unseenPosts, seenPosts) = remember(posts, initialWatermark) {
        partitionFeedPosts(posts, initialWatermark)
    }
    val headerItemCount = remember(
        showSearchBar,
        storyFriends.isNotEmpty(),
        showStorySkeleton,
        selectedFriend != null,
        posts.isNotEmpty()
    ) {
        1 +
            (if (showSearchBar) 1 else 0) +
            (if (storyFriends.isNotEmpty() || showStorySkeleton) 1 else 0) +
            (if (selectedFriend != null) 1 else 0) +
            (if (posts.isNotEmpty()) 1 else 0)
    }
    val listState = rememberLazyListState()
    var didInitialAnchor by remember(identity?.peerId, initialWatermark) {
        mutableStateOf(false)
    }

    val showActivity = true
    val isSyncing = p2pStatus.isSyncing || federationSyncState.isSyncing
    val isRefreshing = manualRefreshPending

    LaunchedEffect(manualRefreshPending, isSyncing) {
        if (manualRefreshPending && !isSyncing) {
            delay(500L)
            manualRefreshPending = false
        }
    }

    LaunchedEffect(
        identity?.peerId,
        initialWatermark,
        posts.size,
        headerItemCount,
        unseenPosts.size,
        seenPosts.size,
        isFilteredView
    ) {
        if (!didInitialAnchor && !isFilteredView && posts.isNotEmpty()) {
            if (unseenPosts.isNotEmpty() && seenPosts.isNotEmpty()) {
                val dividerIndex = (headerItemCount + unseenPosts.size).coerceAtLeast(0)
                listState.scrollToItem(index = dividerIndex)
            }
            didInitialAnchor = true
        }
    }

    LaunchedEffect(didInitialAnchor, posts, listState, isFilteredView) {
        if (!didInitialAnchor || isFilteredView || posts.isEmpty()) return@LaunchedEffect
        val postTsByKey = posts.associate { "post_${it.id}" to it.timestamp }
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                postTsByKey[info.key as? String]
            }.maxOrNull() ?: 0L
        }.collectLatest { maxVisibleTs ->
            if (maxVisibleTs > 0L) {
                delay(250L)
                onMarkFeedSeen(maxVisibleTs)
            }
        }
    }

    val showJumpToNew = !isFilteredView &&
        unseenPosts.isNotEmpty() &&
        listState.firstVisibleItemIndex > headerItemCount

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
                state = listState,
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
                                presenceStatus = if (isSelfOnline) "online" else "offline",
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
                                text = buildString {
                                    append(friendsCount)
                                    append(if (friendsCount <= 1) " ami" else " amis")
                                    append(" • ")
                                    append(onlineFriendsCount)
                                    append(" en ligne")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                        IconButton(
                            onClick = {
                                if (showSearchBar) {
                                    searchQuery = ""
                                    showSearchBar = false
                                } else {
                                    showSearchBar = true
                                }
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (showSearchBar) SnapYellow.copy(alpha = 0.22f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                )
                                .border(
                                    1.dp,
                                    if (showSearchBar) SnapYellow else MaterialTheme.colorScheme.outline,
                                    RoundedCornerShape(4.dp)
                                )
                                .minimumInteractiveComponentSize()
                                .testTag("feed_search_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (showSearchBar) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = if (showSearchBar) "Fermer la recherche" else "Rechercher",
                                tint = if (showSearchBar) SnapYellow else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            if (showSearchBar) {
                item(key = "search_bar") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Rechercher un post ou un ami…") },
                        singleLine = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Effacer la recherche"
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(4.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = SnapYellow,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("feed_search_input")
                    )
                }
            }

            if (showStorySkeleton) {
                item(key = "friends_story_skeleton") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(count = 5, key = { "story_skel_$it" }) {
                                val skelColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .widthIn(min = 72.dp, max = 96.dp)
                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(skelColor)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(44.dp)
                                            .height(10.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(skelColor)
                                    )
                                    Spacer(modifier = Modifier.height(25.dp))
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            } else if (storyFriends.isNotEmpty()) {
                item(key = "friends_story_strip") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(storyFriends, key = { "story_${it.peerId}" }) { friend ->
                                val isSelected = selectedFriendId == friend.peerId
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .widthIn(min = 72.dp, max = 104.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .let { m ->
                                            if (isSelected) {
                                                m.background(SnapYellow.copy(alpha = 0.14f))
                                                    .border(1.dp, SnapYellow, RoundedCornerShape(4.dp))
                                            } else m
                                        }
                                        .clickable {
                                            selectedFriendId = if (isSelected) null else friend.peerId
                                        }
                                        .padding(horizontal = 6.dp, vertical = 6.dp)
                                        .testTag("story_ring_peer_${friend.peerId}")
                                ) {
                                    PeerAvatar(
                                        name = friend.displayName,
                                        peerId = friend.peerId,
                                        size = 56.dp,
                                        isOnline = friend.isOnline,
                                        presenceStatus = if (friend.isOnline) "online" else "offline",
                                        avatarPath = friend.avatarPath
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = friend.displayName.substringBefore(" "),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isSelected) SnapYellow else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 3.dp)
                                            .height(22.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (showActivity && friend.activityType.isNotBlank()) {
                                            ActivityStatusPill(
                                                activityType = friend.activityType,
                                                activityDetail = friend.activityDetail,
                                                compact = true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }

            selectedFriend?.let { friend ->
                item(key = "friend_spotlight_${friend.peerId}") {
                    val friendPostsCount = remember(posts, friend.peerId, friend.nostrPubHex) {
                        posts.count { post ->
                            post.authorId == friend.peerId ||
                                (!friend.nostrPubHex.isNullOrBlank() &&
                                    post.authorNostrPubHex.equals(friend.nostrPubHex, ignoreCase = true))
                        }
                    }
                    FriendSpotlightCard(
                        friend = friend,
                        postsCount = friendPostsCount,
                        onOpenChat = onOpenChat?.let { openChat -> { openChat(friend.peerId) } },
                        onStartCall = onStartCall?.let { startCall ->
                            {
                                val hasMic = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasMic) {
                                    startCall(friend)
                                } else {
                                    pendingCallFriend = friend
                                    callMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        },
                        onOpenProfile = { onOpenPeerProfile(friend) },
                        onClearSelection = { selectedFriendId = null }
                    )
                }
            }

            if (posts.isNotEmpty()) {
                item(key = "filter_chips_bar") {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(FeedFilter.entries, key = { it.name }) { filter ->
                            val selected = selectedFilter == filter
                            FilterChip(
                                selected = selected,
                                onClick = { selectedFilter = filter },
                                shape = RoundedCornerShape(4.dp),
                                label = {
                                    Text(
                                        text = filter.label,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SnapYellow.copy(alpha = 0.20f),
                                    selectedLabelColor = SnapYellow
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    selectedBorderColor = SnapYellow
                                ),
                                modifier = Modifier.testTag("feed_filter_chip_${filter.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            if (showFeedSkeleton) {
                items(count = 3, key = { "feed_skeleton_$it" }) {
                    FeedPostSkeletonCard()
                }
            } else if (posts.isEmpty()) {
                item(key = "empty_feed") {
                    EmptyFeedCard(
                        onOpenQrConnect = onOpenQrConnect,
                        onOpenCameraTab = onOpenCameraTab
                    )
                }
            } else if (isFilteredView) {
                if (filteredPosts.isEmpty()) {
                    item(key = "empty_filtered_feed") {
                        EmptyFilterFeedCard(
                            onResetFilters = {
                                selectedFilter = FeedFilter.ALL
                                searchQuery = ""
                                selectedFriendId = null
                            }
                        )
                    }
                } else {
                    items(items = filteredPosts, key = { "post_${it.id}" }) { post ->
                        val isMine = post.authorId == identity?.peerId ||
                            (post.authorNostrPubHex != null && identity?.nostrPublicKeyHex != null &&
                                post.authorNostrPubHex.equals(identity.nostrPublicKeyHex, ignoreCase = true))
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
                            myAvatarPath = identity?.avatarPath,
                            commentsCount = maxOf(post.commentsCount, commentsByPost[post.id]?.size ?: 0),
                            onToggleLike = { onToggleLike(post.id) },
                            onOpenComments = { activeCommentsPostId = post.id },
                            onCopyText = {
                                clipboardManager.setText(AnnotatedString(post.caption))
                                onShowFeedback("Texte copié")
                            },
                            onEdit = { postToEdit = post },
                            onDelete = { postToDeleteId = post.id },
                            onAvatarClick = {
                                if (isMine) {
                                    onOpenProfile()
                                } else if (peer != null) {
                                    onOpenPeerProfile(peer)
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
            } else {
                items(items = unseenPosts, key = { "post_${it.id}" }) { post ->
                    val isMine = post.authorId == identity?.peerId ||
                        (post.authorNostrPubHex != null && identity?.nostrPublicKeyHex != null &&
                            post.authorNostrPubHex.equals(identity.nostrPublicKeyHex, ignoreCase = true))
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
                        myAvatarPath = identity?.avatarPath,
                        commentsCount = maxOf(post.commentsCount, commentsByPost[post.id]?.size ?: 0),
                        onToggleLike = { onToggleLike(post.id) },
                        onOpenComments = { activeCommentsPostId = post.id },
                        onCopyText = {
                            clipboardManager.setText(AnnotatedString(post.caption))
                            onShowFeedback("Texte copié")
                        },
                        onEdit = { postToEdit = post },
                        onDelete = { postToDeleteId = post.id },
                        onAvatarClick = {
                            if (isMine) {
                                onOpenProfile()
                            } else if (peer != null) {
                                onOpenPeerProfile(peer)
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

                if (unseenPosts.isNotEmpty() && seenPosts.isNotEmpty()) {
                    item(key = "feed_seen_divider") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .testTag("feed_seen_divider"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = SnapYellow.copy(alpha = 0.35f)
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = SnapYellow.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, SnapYellow.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = "Nouveaux posts au-dessus ↑ • Déjà vus",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = SnapYellow,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = SnapYellow.copy(alpha = 0.35f)
                            )
                        }
                    }
                }

                items(items = seenPosts, key = { "post_${it.id}" }) { post ->
                    val isMine = post.authorId == identity?.peerId ||
                        (post.authorNostrPubHex != null && identity?.nostrPublicKeyHex != null &&
                            post.authorNostrPubHex.equals(identity.nostrPublicKeyHex, ignoreCase = true))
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
                        myAvatarPath = identity?.avatarPath,
                        commentsCount = maxOf(post.commentsCount, commentsByPost[post.id]?.size ?: 0),
                        onToggleLike = { onToggleLike(post.id) },
                        onOpenComments = { activeCommentsPostId = post.id },
                        onCopyText = {
                            clipboardManager.setText(AnnotatedString(post.caption))
                            onShowFeedback("Texte copié")
                        },
                        onEdit = { postToEdit = post },
                        onDelete = { postToDeleteId = post.id },
                        onAvatarClick = {
                            if (isMine) {
                                onOpenProfile()
                            } else if (peer != null) {
                                onOpenPeerProfile(peer)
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

            AnimatedVisibility(
                visible = showJumpToNew,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = SnapYellow,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable {
                            scope.launch {
                                listState.animateScrollToItem(headerItemCount.coerceAtLeast(0))
                            }
                        }
                        .minimumInteractiveComponentSize()
                        .testTag("feed_jump_to_new_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ArrowUpward,
                            contentDescription = "Aller aux nouveaux posts",
                            tint = SnapYellowInk,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (unseenPosts.size == 1) {
                                "1 nouveau post"
                            } else {
                                "${unseenPosts.size} nouveaux posts"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = SnapYellowInk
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
                        shape = RoundedCornerShape(4.dp),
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

    val activeCommentsPost = activeCommentsPostId?.let { id -> posts.find { it.id == id } }
    if (activeCommentsPost != null) {
        val isPostMine = activeCommentsPost.authorId == identity?.peerId ||
            (!activeCommentsPost.authorNostrPubHex.isNullOrBlank() &&
                !identity?.nostrPublicKeyHex.isNullOrBlank() &&
                activeCommentsPost.authorNostrPubHex.equals(identity.nostrPublicKeyHex, ignoreCase = true))
        FeedCommentsBottomSheet(
            post = activeCommentsPost,
            isPostMine = isPostMine,
            comments = commentsByPost[activeCommentsPost.id].orEmpty(),
            peers = peers,
            myIdentity = identity,
            isSelfOnline = isSelfOnline,
            onAddComment = { text -> onAddComment(activeCommentsPost.id, text) },
            onDeleteComment = { commentId -> onDeleteComment(activeCommentsPost.id, commentId) },
            onDismiss = { activeCommentsPostId = null }
        )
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
    myAvatarPath: String?,
    commentsCount: Int,
    onToggleLike: () -> Unit,
    onOpenComments: () -> Unit,
    onCopyText: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onAvatarClick: () -> Unit,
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
        shape = RoundedCornerShape(6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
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
                    val displayAuthorName = when {
                        isMine -> myIdentity?.displayName?.ifBlank { post.authorName } ?: post.authorName
                        peer != null -> peer.displayName
                        else -> post.authorName
                    }
                    if (!post.authorAvatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = post.authorAvatarUrl,
                            contentDescription = displayAuthorName,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        PeerAvatar(
                            name = displayAuthorName,
                            peerId = post.authorId,
                            size = 40.dp,
                            isOnline = if (isMine) isSelfOnline else peer?.isOnline,
                            presenceStatus = if (isMine) {
                                if (isSelfOnline) "online" else "offline"
                            } else {
                                peer?.let { if (it.isOnline) "online" else "offline" }
                            },
                            avatarPath = if (isMine) myAvatarPath else peer?.avatarPath,
                            onClick = onAvatarClick
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (isMine && !displayAuthorName.contains("(Moi)")) "$displayAuthorName (Moi)" else displayAuthorName,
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
                            val isGroupAudience = targetedPeers.any { it.isGroup } ||
                                post.audienceLabel.contains("groupe", ignoreCase = true) ||
                                audienceIds.any { it.startsWith("group_") }
                            val audienceText = when {
                                isGroupAudience -> targetedPeers.firstOrNull { it.isGroup }?.displayName
                                    ?: cleanedAudienceLabel.ifBlank { "Groupe" }
                                isMine -> when {
                                    targetedPeers.isNotEmpty() -> targetedPeers.joinToString(", ") { it.displayName }
                                    cleanedAudienceLabel.isNotBlank() -> cleanedAudienceLabel
                                    else -> "Discussion privée"
                                }
                                // Recipients must NEVER see who else received a private post
                                else -> "Privé (pour toi)"
                            }
                            val targetChatId = when {
                                isMine -> targetedPeers.singleOrNull()?.peerId
                                isGroupAudience -> audienceIds.firstOrNull { it.startsWith("group_") }
                                    ?: targetedPeers.firstOrNull { it.isGroup }?.peerId
                                else -> peer?.peerId
                            }
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = SnapYellow.copy(alpha = 0.14f),
                                border = BorderStroke(0.75.dp, SnapYellow.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .padding(top = 3.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .let { m ->
                                        if (targetChatId != null && onOpenChat != null) {
                                            m.clickable { onOpenChat(targetChatId) }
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
                                        imageVector = when {
                                            isGroupAudience -> Icons.Filled.Group
                                            !isMine -> Icons.Filled.Lock
                                            else -> Icons.AutoMirrored.Filled.Chat
                                        },
                                        contentDescription = "Audience : $audienceText",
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

                    val hasAnyMenuAction = isMine || peer != null || post.caption.isNotBlank()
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
                                if (post.caption.isNotBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("Copier le texte") },
                                        leadingIcon = {
                                            Icon(Icons.Filled.ContentCopy, contentDescription = null)
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            onCopyText()
                                        },
                                        modifier = Modifier.testTag("feed_post_copy_${post.id}")
                                    )
                                }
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
                        .clip(RoundedCornerShape(4.dp))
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
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (post.isLikedByMe) SnapPink.copy(alpha = 0.14f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            )
                            .border(
                                1.dp,
                                if (post.isLikedByMe) SnapPink.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(4.dp)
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

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(
                                if (commentsCount > 0) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                            )
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
                            .clickable(onClick = onOpenComments)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .testTag("feed_post_comments_button_${post.id}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ChatBubbleOutline,
                            contentDescription = "Commentaires",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (commentsCount > 0) "$commentsCount" else "Commenter",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    var showLikersDialog by remember(post.id) { mutableStateOf(false) }
                    val likedEntries = remember(isMine, post.likedByJson, allPeers, myIdentity) {
                        if (!isMine) return@remember emptyList()
                        val arr = runCatching { JSONArray(post.likedByJson) }.getOrNull() ?: return@remember emptyList()
                        val myIds = setOfNotNull(
                            "me",
                            myIdentity?.peerId?.lowercase(),
                            myIdentity?.nostrPublicKeyHex?.lowercase()
                        )
                        buildList<Pair<String, PeerEntity?>> {
                            for (i in 0 until arr.length()) {
                                val actor = arr.optString(i).trim()
                                if (actor.isBlank()) continue
                                if (actor.lowercase() in myIds) {
                                    if (none { it.first == "Moi" }) add("Moi" to null)
                                } else {
                                    val matchedPeer = allPeers.find {
                                        !it.isGroup && (
                                            it.peerId == actor ||
                                                it.nostrPubHex.equals(actor, ignoreCase = true)
                                            )
                                    }
                                    val label = matchedPeer?.displayName ?: "Ami"
                                    if (matchedPeer != null && none { it.second?.peerId == matchedPeer.peerId }) {
                                        add(label to matchedPeer)
                                    } else if (matchedPeer == null && none { it.first == label }) {
                                        add(label to null)
                                    }
                                }
                            }
                        }
                    }
                    if (isMine && post.likesCount > 0 && likedEntries.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = SnapPink.copy(alpha = 0.10f),
                            border = BorderStroke(0.75.dp, SnapPink.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { showLikersDialog = true }
                                .testTag("feed_post_likers_button_${post.id}")
                        ) {
                            Text(
                                text = "♥ ${likedEntries.joinToString(", ") { it.first }}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = SnapPink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (showLikersDialog && isMine) {
                        AlertDialog(
                            onDismissRequest = { showLikersDialog = false },
                            title = {
                                Text("J’aime (${post.likesCount})")
                            },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    likedEntries.forEach { (label, likerPeer) ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            PeerAvatar(
                                                name = label,
                                                peerId = likerPeer?.peerId ?: (myIdentity?.peerId ?: "me"),
                                                size = 34.dp,
                                                isOnline = if (likerPeer != null) likerPeer.isOnline else isSelfOnline,
                                                presenceStatus = if (likerPeer != null) {
                                                    if (likerPeer.isOnline) "online" else "offline"
                                                } else {
                                                    if (isSelfOnline) "online" else "offline"
                                                },
                                                avatarPath = if (likerPeer != null) likerPeer.avatarPath else myAvatarPath
                                            )
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(
                                    onClick = { showLikersDialog = false },
                                    modifier = Modifier.testTag("feed_post_likers_close_${post.id}")
                                ) {
                                    Text("Fermer")
                                }
                            }
                        )
                    }

                }
            }
        }
    }
}

@Composable
private fun FeedPostSkeletonCard() {
    val skelColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    Card(
        shape = RoundedCornerShape(6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("feed_skeleton_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(skelColor)
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .width(110.dp)
                            .height(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(skelColor)
                    )
                    Box(
                        modifier = Modifier
                            .width(68.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(skelColor.copy(alpha = 0.45f))
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(skelColor.copy(alpha = 0.5f))
            )
        }
    }
}

@Composable
private fun EmptyFeedCard(
    onOpenQrConnect: () -> Unit,
    onOpenCameraTab: () -> Unit
) {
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
                    .background(SnapBlue.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Group,
                    contentDescription = null,
                    tint = SnapBlue,
                    modifier = Modifier.size(24.dp)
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
                    shape = RoundedCornerShape(4.dp),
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
                    shape = RoundedCornerShape(4.dp),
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
