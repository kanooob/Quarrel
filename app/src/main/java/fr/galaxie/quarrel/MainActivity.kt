package fr.galaxie.quarrel

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.DynamicFeed
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import fr.galaxie.quarrel.calls.CallPhase
import fr.galaxie.quarrel.notifications.NexoNotificationHelper
import fr.galaxie.quarrel.ui.NexoViewModel
import fr.galaxie.quarrel.ui.screens.AppLockScreen
import fr.galaxie.quarrel.ui.screens.CallScreen
import fr.galaxie.quarrel.ui.screens.CameraScreen
import fr.galaxie.quarrel.ui.screens.ChatDetailScreen
import fr.galaxie.quarrel.ui.screens.ChatListScreen
import fr.galaxie.quarrel.ui.screens.FeedScreen
import fr.galaxie.quarrel.ui.screens.MapGlobeScreen
import fr.galaxie.quarrel.ui.screens.MyProfileScreen
import fr.galaxie.quarrel.ui.screens.OnboardingScreen
import fr.galaxie.quarrel.ui.screens.PeerConnectSheet
import fr.galaxie.quarrel.ui.screens.PeerProfileScreen
import fr.galaxie.quarrel.ui.screens.ServersScreen
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.QuarrelOlive
import fr.galaxie.quarrel.ui.theme.QuarrelTheme
import kotlinx.coroutines.launch

object NexoRoutes {
    const val MAIN_PAGER = "main_pager"
    const val CHAT = "chat"
    const val FEED = "feed"
    const val CAMERA = "camera"
    const val MAP = "map"
    const val SETTINGS = "settings"
    const val PROFILE = "profile"
    const val CHAT_DETAIL = "chat_detail/{peerId}"
    const val PEER_PROFILE = "peer_profile/{peerId}"
    fun chatDetail(peerId: String) = "chat_detail/$peerId"
    fun peerProfile(peerId: String) = "peer_profile/$peerId"
}

private data class BottomTabItem(
    val route: String,
    val label: String,
    val selectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    val unselectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    val testTag: String
)

class MainActivity : FragmentActivity() {
    private val viewModel: NexoViewModel by viewModels()
    private val pendingOpenPeerId = mutableStateOf<String?>(null)
    private val pendingOpenTab = mutableStateOf<String?>(null)
    private val pendingCallAction = mutableStateOf<Pair<String, String>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        setContent {
            QuarrelTheme {
                NexoAppRoot(
                    viewModel = viewModel,
                    pendingOpenPeerId = pendingOpenPeerId.value,
                    pendingOpenTab = pendingOpenTab.value,
                    pendingCallAction = pendingCallAction.value,
                    onConsumedDeepLink = {
                        pendingOpenPeerId.value = null
                        pendingOpenTab.value = null
                    },
                    onConsumedCallAction = {
                        pendingCallAction.value = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val callId = intent?.getStringExtra(NexoNotificationHelper.EXTRA_CALL_ID)?.takeIf { it.isNotBlank() }
        val callAction = intent?.getStringExtra(NexoNotificationHelper.EXTRA_CALL_ACTION)?.takeIf { it.isNotBlank() }
        if (callId != null && callAction != null) {
            pendingCallAction.value = callId to callAction
        } else {
            intent?.getStringExtra(NexoNotificationHelper.EXTRA_OPEN_PEER_ID)?.takeIf { it.isNotBlank() }?.let { peerId ->
                pendingOpenPeerId.value = peerId
            }
            intent?.getStringExtra(NexoNotificationHelper.EXTRA_OPEN_TAB)?.takeIf { it.isNotBlank() }?.let { tab ->
                pendingOpenTab.value = tab
            }
        }

        val dataUri = intent?.data ?: return
        val isQuarrelScheme = dataUri.scheme == "quarrel" || dataUri.scheme == "nexo"
        if (isQuarrelScheme && dataUri.host == "peer") {
            viewModel.addPeerFromRawInput(dataUri.toString())
        } else if (isQuarrelScheme && dataUri.host == "oauth") {
            val code = dataUri.getQueryParameter("code")
            if (!code.isNullOrBlank()) {
                viewModel.handleOAuthCallbackCode(code)
            }
            val fragment = dataUri.fragment
            if (!fragment.isNullOrBlank() && fragment.contains("access_token=")) {
                viewModel.handleDiscordOAuthFragment(fragment)
            }
        }
    }
}

@Composable
fun NexoAppRoot(
    viewModel: NexoViewModel,
    pendingOpenPeerId: String? = null,
    pendingOpenTab: String? = null,
    pendingCallAction: Pair<String, String>? = null,
    onConsumedDeepLink: () -> Unit = {},
    onConsumedCallAction: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val identity by viewModel.identity.collectAsStateWithLifecycle()
    val savedAccounts by viewModel.savedAccounts.collectAsStateWithLifecycle()
    val canCancelAddAccount by viewModel.canCancelAddAccount.collectAsStateWithLifecycle()
    val latestIdentity by rememberUpdatedState(identity)
    val feedbackMessage by viewModel.feedbackMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var isUnlocked by rememberSaveable { mutableStateOf(false) }
    var hasInitializedLock by rememberSaveable { mutableStateOf(false) }
    var lastBackgroundAtMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    viewModel.onAppForeground()
                    val me = latestIdentity
                    if (lastBackgroundAtMs > 0L &&
                        System.currentTimeMillis() - lastBackgroundAtMs > 15_000L &&
                        me?.isOnboarded == true &&
                        me.isAppLockEnabled
                    ) {
                        isUnlocked = false
                    }
                    lastBackgroundAtMs = 0L
                }
                Lifecycle.Event.ON_STOP -> {
                    lastBackgroundAtMs = System.currentTimeMillis()
                    viewModel.onAppBackground()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(feedbackMessage) {
        val msg = feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }

    val currentIdentity = identity
    if (currentIdentity == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = CyberEmerald)
        }
        return
    }

    LaunchedEffect(currentIdentity.isOnboarded, currentIdentity.isAppLockEnabled) {
        if (!currentIdentity.isOnboarded || !currentIdentity.isAppLockEnabled) {
            isUnlocked = true
            hasInitializedLock = true
        } else if (!hasInitializedLock) {
            isUnlocked = false
            hasInitializedLock = true
        }
    }

    if (!currentIdentity.isOnboarded) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            OnboardingScreen(
                identity = currentIdentity,
                canCancelAddAccount = canCancelAddAccount,
                onCancelAddAccount = { viewModel.cancelAddNewAccount() },
                onShowMessage = { viewModel.showFeedback(it) },
                onCheckHandleAvailability = { rawHandle, cb ->
                    viewModel.checkHandleAvailability(rawHandle, cb)
                },
                onSaveDraftDisplayName = { name, handle -> viewModel.saveDraftDisplayName(name, handle) },
                onCompleteAccountCreation = { name, handle, useHandle ->
                    viewModel.completeAccountCreation(name, handle, useHandle)
                },
                onReconnectWithKey = { rawKey, optionalName, optionalHandle, useHandle, cb ->
                    viewModel.reconnectWithPrivateKey(rawKey, optionalName, optionalHandle, useHandle, cb)
                },
                modifier = Modifier.padding(innerPadding)
            )
        }
        return
    }

    if (currentIdentity.isAppLockEnabled && !isUnlocked) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            AppLockScreen(
                identity = currentIdentity,
                onVerifyPin = { pin -> viewModel.verifyAppLockPin(pin) },
                onUnlocked = { isUnlocked = true },
                modifier = Modifier.padding(innerPadding)
            )
        }
        return
    }

    var askedNotificationOnce by rememberSaveable { mutableStateOf(false) }
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(currentIdentity.isOnboarded) {
        if (currentIdentity.isOnboarded && !askedNotificationOnce) {
            askedNotificationOnce = true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !NexoNotificationHelper.hasNotificationPermission(context)
            ) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val navController = rememberNavController()
    val scope = rememberCoroutineScope()
    val peers by viewModel.peers.collectAsStateWithLifecycle()
    val blockedPeers by viewModel.blockedPeers.collectAsStateWithLifecycle()
    val pendingServerPeers by viewModel.pendingServerPeers.collectAsStateWithLifecycle()
    val servers by viewModel.servers.collectAsStateWithLifecycle()
    val feedPosts by viewModel.feedPosts.collectAsStateWithLifecycle()
    val feedComments by viewModel.feedComments.collectAsStateWithLifecycle()
    val allMessages by viewModel.allMessages.collectAsStateWithLifecycle()
    val p2pStatus by viewModel.p2pStatus.collectAsStateWithLifecycle()
    val federationSyncState by viewModel.federationSyncState.collectAsStateWithLifecycle()
    val discordSyncState by viewModel.discordSyncState.collectAsStateWithLifecycle()
    val isSelfOnline by viewModel.isSelfOnline.collectAsStateWithLifecycle()
    val pendingOutboxCount by viewModel.pendingOutboxCount.collectAsStateWithLifecycle()
    val handleSearchState by viewModel.handleSearchState.collectAsStateWithLifecycle()
    val pendingChatReply by viewModel.pendingChatReply.collectAsStateWithLifecycle()
    val callState by viewModel.callState.collectAsStateWithLifecycle()

    var pendingCallAcceptId by remember { mutableStateOf<String?>(null) }
    val callAcceptMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val callId = pendingCallAcceptId
        pendingCallAcceptId = null
        if (granted && callId != null) {
            viewModel.acceptCall(callId)
        } else if (!granted) {
            viewModel.showFeedback("Permission micro requise pour répondre à l'appel.")
            if (callId != null) {
                viewModel.rejectCall(callId)
            }
        }
    }

    LaunchedEffect(callState.noticeMessage) {
        val msg = callState.noticeMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearCallNotice()
    }

    LaunchedEffect(pendingCallAction) {
        val (callId, action) = pendingCallAction ?: return@LaunchedEffect
        when (action) {
            "accept" -> {
                val hasMic = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    viewModel.acceptCall(callId)
                } else {
                    pendingCallAcceptId = callId
                    callAcceptMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            "reject" -> viewModel.rejectCall(callId)
            "open" -> Unit
        }
        onConsumedCallAction()
    }

    var showQrConnectSheet by remember { mutableStateOf(false) }
    var cameraTargetPeerId by rememberSaveable { mutableStateOf<String?>(null) }

    val totalUnread = remember(peers) { peers.sumOf { it.unreadCount } }

    val tabs = remember(currentIdentity.showMapFeature) {
        buildList {
            add(
                BottomTabItem(
                    route = NexoRoutes.CHAT,
                    label = "Chat",
                    selectedIcon = Icons.AutoMirrored.Filled.Chat,
                    unselectedIcon = Icons.AutoMirrored.Outlined.Chat,
                    testTag = "nav_tab_chat"
                )
            )
            add(
                BottomTabItem(
                    route = NexoRoutes.FEED,
                    label = "Amis",
                    selectedIcon = Icons.Filled.DynamicFeed,
                    unselectedIcon = Icons.Outlined.DynamicFeed,
                    testTag = "nav_tab_feed"
                )
            )
            add(
                BottomTabItem(
                    route = NexoRoutes.CAMERA,
                    label = "Caméra",
                    selectedIcon = Icons.Filled.CameraAlt,
                    unselectedIcon = Icons.Outlined.CameraAlt,
                    testTag = "nav_tab_camera"
                )
            )
            if (currentIdentity.showMapFeature) {
                add(
                    BottomTabItem(
                        route = NexoRoutes.MAP,
                        label = "Carte",
                        selectedIcon = Icons.Filled.Public,
                        unselectedIcon = Icons.Outlined.Public,
                        testTag = "nav_tab_map"
                    )
                )
            }
        }
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val mapTabIndex = remember(tabs) { tabs.indexOfFirst { it.route == NexoRoutes.MAP } }
    val cameraTabIndex = remember(tabs) { tabs.indexOfFirst { it.route == NexoRoutes.CAMERA } }
    var wasOnCameraTab by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage, cameraTabIndex) {
        val isOnCamera = cameraTabIndex >= 0 && pagerState.currentPage == cameraTabIndex
        if (wasOnCameraTab && !isOnCamera) {
            cameraTargetPeerId = null
        }
        wasOnCameraTab = isOnCamera
    }

    fun selectMainTab(route: String) {
        val targetIndex = tabs.indexOfFirst { it.route == route }.takeIf { it >= 0 } ?: 0
        if (navController.currentDestination?.route != NexoRoutes.MAIN_PAGER) {
            navController.popBackStack(NexoRoutes.MAIN_PAGER, inclusive = false)
        }
        scope.launch {
            pagerState.animateScrollToPage(targetIndex)
        }
    }

    LaunchedEffect(pendingOpenPeerId, pendingOpenTab, tabs) {
        if (pendingOpenPeerId != null) {
            navController.navigate(NexoRoutes.chatDetail(pendingOpenPeerId))
            onConsumedDeepLink()
        } else if (pendingOpenTab == "feed") {
            selectMainTab(NexoRoutes.FEED)
            onConsumedDeepLink()
        } else if (pendingOpenTab == "chat") {
            selectMainTab(NexoRoutes.CHAT)
            onConsumedDeepLink()
        } else if (pendingOpenTab == "profile") {
            navController.navigate(NexoRoutes.PROFILE) { launchSingleTop = true }
            onConsumedDeepLink()
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showTopLevelNav = currentRoute == null || currentRoute == NexoRoutes.MAIN_PAGER
    val activeTabRoute = tabs.getOrNull(pagerState.currentPage)?.route ?: NexoRoutes.CHAT

    LaunchedEffect(currentIdentity.showMapFeature, tabs.size) {
        if (pagerState.currentPage >= tabs.size) {
            pagerState.animateScrollToPage(0)
        }
    }

    if (showTopLevelNav && pagerState.currentPage != 0) {
        BackHandler {
            scope.launch { pagerState.animateScrollToPage(0) }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp && showTopLevelNav

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (showTopLevelNav && !useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp
                    ) {
                        tabs.forEach { tab ->
                            val selected = activeTabRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectMainTab(tab.route) },
                                icon = {
                                    if (tab.route == NexoRoutes.CHAT && totalUnread > 0) {
                                        BadgedBox(badge = { Badge { Text("$totalUnread") } }) {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    }
                                },
                                label = { Text(tab.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = QuarrelOlive,
                                    selectedTextColor = QuarrelOlive,
                                    indicatorColor = QuarrelOlive.copy(alpha = 0.16f)
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        tabs.forEach { tab ->
                            val selected = activeTabRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectMainTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    NavHost(
                        navController = navController,
                        startDestination = NexoRoutes.MAIN_PAGER
                    ) {
                        composable(NexoRoutes.MAIN_PAGER) {
                            HorizontalPager(
                                state = pagerState,
                                userScrollEnabled = true,
                                beyondViewportPageCount = 0,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("main_menu_pager")
                            ) { page ->
                                when (tabs.getOrNull(page)?.route) {
                                    NexoRoutes.CHAT -> ChatListScreen(
                                        identity = currentIdentity,
                                        isSelfOnline = isSelfOnline,
                                        peers = peers,
                                        pendingServerPeers = pendingServerPeers,
                                        servers = servers,
                                        allMessages = allMessages,
                                        p2pStatus = p2pStatus,
                                        isFederationSyncing = federationSyncState.isSyncing,
                                        federationMessage = if (servers.any { it.enabled }) federationSyncState.summaryMessage else null,
                                        pendingOutboxCount = pendingOutboxCount,
                                        onSyncNow = { viewModel.syncNow() },
                                        onOpenQrConnect = { showQrConnectSheet = true },
                                        onOpenProfile = {
                                            navController.navigate(NexoRoutes.PROFILE) { launchSingleTop = true }
                                        },
                                        onQuickCameraForPeer = { targetPeer ->
                                            cameraTargetPeerId = targetPeer.peerId
                                            selectMainTab(NexoRoutes.CAMERA)
                                        },
                                        onSelectPeer = { peerId ->
                                            navController.navigate(NexoRoutes.chatDetail(peerId))
                                        },
                                        onOpenPeerProfile = { peer ->
                                            navController.navigate(NexoRoutes.peerProfile(peer.peerId))
                                        },
                                        onAcceptPendingRequest = { viewModel.acceptPendingRequest(it) },
                                        onDismissPendingRequest = { viewModel.dismissPendingRequest(it) },
                                        onApproveServerPeer = { viewModel.approveServerPeer(it) },
                                        onRejectServerPeer = { viewModel.removePeer(it) }
                                    )

                                    NexoRoutes.FEED -> FeedScreen(
                                        identity = currentIdentity,
                                        isSelfOnline = isSelfOnline,
                                        peers = peers,
                                        pendingServerPeers = pendingServerPeers,
                                        servers = servers,
                                        posts = feedPosts,
                                        commentsByPost = feedComments,
                                        p2pStatus = p2pStatus,
                                        federationSyncState = federationSyncState,
                                        pendingOutboxCount = pendingOutboxCount,
                                        onSyncNow = { viewModel.syncNow() },
                                        onOpenQrConnect = { showQrConnectSheet = true },
                                        onOpenProfile = {
                                            navController.navigate(NexoRoutes.PROFILE) { launchSingleTop = true }
                                        },
                                        onOpenCameraTab = {
                                            cameraTargetPeerId = null
                                            selectMainTab(NexoRoutes.CAMERA)
                                        },
                                        onPublishTextPost = { text, targetAudiencePeerIds ->
                                            viewModel.publishTextPost(text, targetAudiencePeerIds)
                                        },
                                        onPublishGalleryPhotoPost = { jpegBytes, caption, targetAudiencePeerIds ->
                                            viewModel.publishGalleryPhotoPost(jpegBytes, caption, targetAudiencePeerIds)
                                        },
                                        onToggleLike = { viewModel.toggleLike(it) },
                                        onAddComment = { postId, text ->
                                            viewModel.addCommentToPost(postId, text)
                                        },
                                        onDeleteComment = { postId, commentId ->
                                            viewModel.deleteCommentFromPost(postId, commentId)
                                        },
                                        onEditPost = { postId, newCaption -> viewModel.editPost(postId, newCaption) },
                                        onDeletePost = { viewModel.deletePost(it) },
                                        onReplyToPost = { post, peer ->
                                            viewModel.openReplyFromFeedPost(post, peer) { targetPeerId ->
                                                navController.navigate(NexoRoutes.chatDetail(targetPeerId))
                                            }
                                        },
                                        onOpenPeerProfile = { peer ->
                                            navController.navigate(NexoRoutes.peerProfile(peer.peerId))
                                        },
                                        onOpenChat = { targetPeerId ->
                                            navController.navigate(NexoRoutes.chatDetail(targetPeerId))
                                        },
                                        onStartCall = { peer ->
                                            viewModel.startCall(peer)
                                        },
                                        onBlockPeer = { viewModel.blockPeer(it) },
                                        onAcceptPendingRequest = { viewModel.acceptPendingRequest(it) },
                                        onDismissPendingRequest = { viewModel.dismissPendingRequest(it) },
                                        onApproveServerPeer = { viewModel.approveServerPeer(it) },
                                        onRejectServerPeer = { viewModel.removePeer(it) },
                                        onMarkFeedSeen = { ts -> viewModel.markFeedSeenUpTo(ts) },
                                        onShowFeedback = { msg -> viewModel.showFeedback(msg) }
                                    )

                                    NexoRoutes.CAMERA -> CameraScreen(
                                        peers = peers,
                                        enableExternalFilters = currentIdentity.enableExternalFilters,
                                        myLatitude = currentIdentity.myLatitude,
                                        myLongitude = currentIdentity.myLongitude,
                                        isActive = cameraTabIndex >= 0 &&
                                            (pagerState.currentPage == cameraTabIndex || pagerState.targetPage == cameraTabIndex),
                                        targetAudiencePeer = peers.find { it.peerId == cameraTargetPeerId },
                                        onClearTargetAudience = { cameraTargetPeerId = null },
                                        onPublishToFeed = { bitmap, filter, caption, includeStamp, weatherBadge, lensBmp, targetAudiencePeerIds ->
                                            viewModel.publishFilteredPhotoPost(
                                                bitmap = bitmap,
                                                filter = filter,
                                                caption = caption,
                                                includeTimestampSticker = includeStamp,
                                                weatherBadgeText = weatherBadge,
                                                lensStickerBitmap = lensBmp,
                                                targetAudiencePeerIds = targetAudiencePeerIds
                                            ) {
                                                cameraTargetPeerId = null
                                                selectMainTab(NexoRoutes.FEED)
                                            }
                                        },
                                        onSendToPeerChat = { peerId, bitmap, filter, caption, includeStamp, weatherBadge, lensBmp ->
                                            viewModel.sendFilteredPhotoToChat(
                                                peerId = peerId,
                                                bitmap = bitmap,
                                                filter = filter,
                                                caption = caption,
                                                includeTimestampSticker = includeStamp,
                                                weatherBadgeText = weatherBadge,
                                                lensStickerBitmap = lensBmp
                                            ) {
                                                cameraTargetPeerId = null
                                                navController.navigate(NexoRoutes.chatDetail(peerId))
                                            }
                                        }
                                    )

                                    NexoRoutes.MAP -> MapGlobeScreen(
                                        identity = currentIdentity,
                                        isSelfOnline = isSelfOnline,
                                        peers = peers,
                                        onUpdateMyLocation = { lat, lon, label ->
                                            viewModel.updateMyLocation(lat, lon, label)
                                        },
                                        onToggleShareLocation = { enabled ->
                                            viewModel.setShareLocation(enabled)
                                        },
                                        onToggleSharePreciseLocation = { enabled ->
                                            viewModel.setSharePreciseLocation(enabled)
                                        },
                                        onOpenProfile = {
                                            navController.navigate(NexoRoutes.PROFILE) { launchSingleTop = true }
                                        },
                                        onOpenPeerProfile = { peer ->
                                            navController.navigate(NexoRoutes.peerProfile(peer.peerId))
                                        },
                                        onOpenSettings = {
                                            navController.navigate(NexoRoutes.SETTINGS)
                                        },
                                        onShowFeedback = { viewModel.showFeedback(it) }
                                    )
                                }
                            }
                        }

                        composable(NexoRoutes.PROFILE) {
                            MyProfileScreen(
                                identity = currentIdentity,
                                isSelfOnline = isSelfOnline,
                                onBack = { navController.popBackStack() },
                                onOpenSettings = { navController.navigate(NexoRoutes.SETTINGS) },
                                onShowFeedback = { viewModel.showFeedback(it) }
                            )
                        }

                        composable(NexoRoutes.SETTINGS) {
                            ServersScreen(
                                identity = currentIdentity,
                                isSelfOnline = isSelfOnline,
                                savedAccounts = savedAccounts,
                                servers = servers,
                                approvedPeers = peers,
                                blockedPeers = blockedPeers,
                                pendingServerPeers = pendingServerPeers,
                                syncState = federationSyncState,
                                discordSyncState = discordSyncState,
                                p2pStatus = p2pStatus,
                                onBack = { navController.popBackStack() },
                                onOpenProfile = { navController.navigate(NexoRoutes.PROFILE) },
                                onUpdateDisplayName = { viewModel.updateDisplayName(it) },
                                onCheckHandleAvailability = { raw, cb ->
                                    viewModel.checkHandleAvailability(raw, cb)
                                },
                                onUpdateHandle = { raw, cb -> viewModel.updateHandle(raw, cb) },
                                onSaveProfilePhoto = { viewModel.saveMyProfilePhoto(it) },
                                onSetActivityStatus = { type, detail -> viewModel.setActivityStatus(type, detail) },
                                onSetRichActivityStatus = { type, appName, details, state, withTimer ->
                                    viewModel.setRichActivityStatus(type, appName, details, state, withTimer)
                                },
                                onToggleAutoDetectAudio = { viewModel.setAutoDetectAudioActivity(it) },
                                onConnectDiscordByUserId = { viewModel.connectDiscordByUserId(it) },
                                onRefreshDiscordAndAudio = { viewModel.refreshDiscordAndAudioActivity(showNotice = true) },
                                onDisconnectDiscord = { viewModel.disconnectDiscord() },
                                onSwitchAccount = { viewModel.switchAccount(it) },
                                onAddNewAccount = { viewModel.startAddNewAccount() },
                                onRemoveSavedAccount = { viewModel.removeSavedAccount(it) },
                                onLogoutToWelcome = { viewModel.logoutToWelcome() },
                                onSetAutoDeleteHours = { viewModel.setAutoDeleteHours(it) },
                                onSetGroupAutoAddPolicy = { viewModel.setGroupAutoAddPolicy(it) },
                                onToggleUseHandle = { viewModel.setUseHandle(it) },
                                onSetAppLockPin = { viewModel.setAppLockPin(it) },
                                onToggleAppLockBiometric = { viewModel.setAppLockBiometricEnabled(it) },
                                onDisableAppLock = { viewModel.disableAppLock() },
                                onToggleShareActivityStatus = { viewModel.setShareActivityStatus(it) },
                                onToggleShowStreaksAndScore = { viewModel.setShowStreaksAndScore(it) },
                                onToggleShareLocation = { viewModel.setShareLocation(it) },
                                onToggleSharePreciseLocation = { viewModel.setSharePreciseLocation(it) },
                                onToggleShowMapFeature = { viewModel.setShowMapFeature(it) },
                                onToggleEnableExternalFilters = { viewModel.setEnableExternalFilters(it) },
                                onTogglePublicDirectory = { viewModel.setPublicDirectoryEnabled(it) },
                                onToggleNotifications = { viewModel.setNotificationsEnabled(it) },
                                onToggleNotifyDirectChats = { viewModel.setNotifyDirectChats(it) },
                                onToggleNotifyGroupChats = { viewModel.setNotifyGroupChats(it) },
                                onToggleNotifyFriendPhotos = { viewModel.setNotifyFriendPhotos(it) },
                                onToggleNotifyFriendRequests = { viewModel.setNotifyFriendRequests(it) },
                                onShowFeedback = { viewModel.showFeedback(it) },
                                onAddNostrRelay = { viewModel.addNostrRelay(it) },
                                onAddMastodonServer = { viewModel.addMastodonServer(it) },
                                onToggleServerEnabled = { viewModel.toggleServerEnabled(it) },
                                onTestServer = { viewModel.testServerConnection(it) },
                                onDeleteServer = { viewModel.deleteServer(it) },
                                onSyncAll = { viewModel.syncNow() },
                                onStartMastodonOAuth = { srv, onUrl ->
                                    viewModel.startMastodonOAuth(srv, onUrl)
                                },
                                onConnectMastodonToken = { srv, token ->
                                    viewModel.connectMastodonToken(srv, token)
                                },
                                onDisconnectMastodonAccount = { viewModel.disconnectMastodonAccount(it) },
                                onOpenAddFriend = { showQrConnectSheet = true },
                                onOpenPeerProfile = { peer ->
                                    navController.navigate(NexoRoutes.peerProfile(peer.peerId))
                                },
                                onApproveServerPeer = { viewModel.approveServerPeer(it) },
                                onRejectServerPeer = { viewModel.removePeer(it) },
                                onTogglePeerAllowPhotos = { peerId, allowPhotos ->
                                    viewModel.setPeerAllowPhotos(peerId, allowPhotos)
                                },
                                onUnblockPeer = { viewModel.unblockPeer(it) },
                                onRemovePeer = { viewModel.removePeer(it) }
                            )
                        }

                        composable(
                            route = NexoRoutes.CHAT_DETAIL,
                            arguments = listOf(navArgument("peerId") { type = NavType.StringType })
                        ) { entry ->
                            val peerId = entry.arguments?.getString("peerId") ?: return@composable
                            val peer by viewModel.observePeer(peerId)
                                .collectAsStateWithLifecycle(initialValue = null)
                            val messages by viewModel.observeMessagesForPeer(peerId)
                                .collectAsStateWithLifecycle(initialValue = emptyList())

                            DisposableEffect(peerId) {
                                viewModel.setActiveChatPeer(peerId)
                                onDispose {
                                    viewModel.setActiveChatPeer(null)
                                }
                            }

                            ChatDetailScreen(
                                identity = currentIdentity,
                                peer = peer,
                                messages = messages,
                                initialReply = pendingChatReply,
                                onConsumeInitialReply = { viewModel.clearPendingChatReply() },
                                onBack = { navController.popBackStack() },
                                onSendMessage = { text, replyToId, replyPreview, replyImagePath ->
                                    viewModel.sendChatMessage(
                                        peerId = peerId,
                                        text = text,
                                        replyToId = replyToId,
                                        replyPreview = replyPreview,
                                        replyImagePath = replyImagePath
                                    )
                                },
                                onSendPhotoBytes = { bytes -> viewModel.sendChatPhotoFromUri(peerId, bytes) },
                                onEditMessage = { messageId, newText ->
                                    viewModel.editChatMessage(peerId, messageId, newText)
                                },
                                onDeleteMessage = { messageId ->
                                    viewModel.deleteChatMessage(peerId, messageId)
                                },
                                onToggleReaction = { messageId, emoji ->
                                    viewModel.toggleMessageReaction(peerId, messageId, emoji)
                                },
                                onToggleMessageHidden = { messageId, hidden ->
                                    viewModel.setMessageContentHidden(messageId, hidden)
                                },
                                onToggleAllMessagesHidden = { hidden ->
                                    viewModel.setAllMessagesHiddenForPeer(peerId, hidden)
                                },
                                onSyncNow = { viewModel.syncNow() },
                                onOpenPeerProfile = {
                                    navController.navigate(NexoRoutes.peerProfile(peerId))
                                },
                                onOpenCameraForPeer = {
                                    cameraTargetPeerId = peerId
                                    selectMainTab(NexoRoutes.CAMERA)
                                },
                                onStartCall = { viewModel.startCallByPeerId(peerId) },
                                onShowFeedback = { viewModel.showFeedback(it) },
                                onClearUnread = { viewModel.clearUnread(peerId) }
                            )
                        }

                        composable(
                            route = NexoRoutes.PEER_PROFILE,
                            arguments = listOf(navArgument("peerId") { type = NavType.StringType })
                        ) { entry ->
                            val peerId = entry.arguments?.getString("peerId") ?: return@composable
                            val targetPeer by viewModel.observePeer(peerId)
                                .collectAsStateWithLifecycle(initialValue = peers.find { it.peerId == peerId })
                            val peerMessages by viewModel.observeMessagesForPeer(peerId)
                                .collectAsStateWithLifecycle(initialValue = emptyList())

                            if (targetPeer != null) {
                                PeerProfileScreen(
                                    peer = targetPeer!!,
                                    allPeers = peers,
                                    messages = peerMessages,
                                    showStreaks = currentIdentity.showStreaksAndScore,
                                    showActivityStatus = true,
                                    onToggleAllowPhotos = { allowPhotos ->
                                        viewModel.setPeerAllowPhotos(peerId, allowPhotos)
                                    },
                                    onUpdatePeerNickname = { targetPeerId, nickname ->
                                        viewModel.updatePeerNickname(targetPeerId, nickname)
                                    },
                                    onBlockPeer = { targetId -> viewModel.blockPeer(targetId) },
                                    onUnblockPeer = { targetId -> viewModel.unblockPeer(targetId) },
                                    onToggleAllowGroupAutoAdd = { allow ->
                                        viewModel.setPeerAllowGroupAutoAdd(peerId, allow)
                                    },
                                    onUpdateGroup = { groupId, newName, members, newAvatar ->
                                        viewModel.updateGroup(groupId, newName, members, newAvatar)
                                    },
                                    onLeaveGroup = {
                                        viewModel.leaveGroup(peerId) {
                                            navController.popBackStack(NexoRoutes.MAIN_PAGER, inclusive = false)
                                        }
                                    },
                                    onOpenChat = {
                                        navController.navigate(NexoRoutes.chatDetail(peerId)) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenCameraForPeer = {
                                        cameraTargetPeerId = peerId
                                        selectMainTab(NexoRoutes.CAMERA)
                                    },
                                    onStartCall = { viewModel.startCall(targetPeer!!) },
                                    onShowFeedback = { viewModel.showFeedback(it) },
                                    onBack = { navController.popBackStack() }
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(color = CyberEmerald)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (callState.phase != CallPhase.IDLE) {
            CallScreen(
                callState = callState,
                onAccept = { viewModel.acceptCall(callState.callId) },
                onReject = { viewModel.rejectCall(callState.callId) },
                onHangup = { viewModel.hangupCall() },
                onToggleMute = { viewModel.toggleCallMute() },
                onToggleSpeaker = { viewModel.toggleCallSpeaker() },
                onShowFeedback = { viewModel.showFeedback(it) }
            )
        }
    }

    if (showQrConnectSheet) {
        PeerConnectSheet(
            identity = currentIdentity,
            p2pStatus = p2pStatus,
            inviteUri = viewModel.buildMyInviteUri(),
            compactCode = viewModel.buildMyCompactCode(),
            handleSearchState = handleSearchState,
            approvedFriends = peers,
            onSearchByHandle = { viewModel.searchFriendsByHandle(it) },
            onClearHandleSearch = { viewModel.clearHandleSearch() },
            onAddNostrContact = { pubHex, name, handle ->
                viewModel.addNostrContact(pubHex, name, handle)
            },
            onCreateGroup = { name, members, avatar ->
                viewModel.createGroup(name, members, avatar) { group ->
                    showQrConnectSheet = false
                    navController.navigate(NexoRoutes.chatDetail(group.peerId))
                }
            },
            onUpdateDisplayName = { viewModel.updateDisplayName(it) },
            onAddPeerFromInput = { raw, nickname -> viewModel.addPeerFromRawInput(raw, nickname) },
            onDismiss = { showQrConnectSheet = false }
        )
    }
}
