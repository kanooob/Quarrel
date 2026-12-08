package fr.galaxie.quarrel.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import fr.galaxie.quarrel.camera.PhotoProcessor
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.p2p.InviteLinkCodec
import fr.galaxie.quarrel.p2p.P2pStatus
import fr.galaxie.quarrel.p2p.PeerInvitePayload
import fr.galaxie.quarrel.ui.HandleSearchUiState
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.OlivePrimaryLight
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

private enum class ConnectMode(val title: String, val chipLabel: String) {
    SEARCH_DIRECTORY("Ajouter un ami", "Nom"),
    CREATE_GROUP("Créer un groupe", "Groupe"),
    REQUESTS("Demandes d'amis", "Demandes"),
    MY_CODE("Mon QR code & lien", "Mon QR"),
    SCAN_QR("Scanner un QR code", "Scanner"),
    PASTE_LINK("Coller un lien ou code", "Lien")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeerConnectSheet(
    identity: LocalIdentity?,
    p2pStatus: P2pStatus,
    inviteUri: String?,
    compactCode: String?,
    handleSearchState: HandleSearchUiState,
    approvedFriends: List<PeerEntity>,
    pendingServerPeers: List<PeerEntity> = emptyList(),
    onSearchByHandle: (String) -> Unit,
    onClearHandleSearch: () -> Unit,
    onAddNostrContact: (pubHex: String, displayName: String?, handle: String?) -> Unit,
    onCreateGroup: (name: String, members: List<PeerEntity>, avatarBitmap: Bitmap?) -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onAddPeerFromInput: (rawInput: String, customNickname: String?) -> Unit,
    onApproveServerPeer: (String) -> Unit = {},
    onRejectServerPeer: (String) -> Unit = {},
    onAcceptPendingRequest: (PeerInvitePayload) -> Unit = {},
    onDismissPendingRequest: (String) -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember { mutableStateOf(ConnectMode.SEARCH_DIRECTORY) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    val totalPendingRequests = pendingServerPeers.size + p2pStatus.pendingPeerRequests.size

    BackHandler(enabled = mode != ConnectMode.SEARCH_DIRECTORY) {
        mode = ConnectMode.SEARCH_DIRECTORY
    }

    DisposableEffect(Unit) {
        onDispose { onClearHandleSearch() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = mode.title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (mode !in listOf(ConnectMode.SEARCH_DIRECTORY, ConnectMode.CREATE_GROUP, ConnectMode.REQUESTS)) {
                        TextButton(
                            onClick = { mode = ConnectMode.SEARCH_DIRECTORY },
                            modifier = Modifier.padding(0.dp)
                        ) {
                            Text("← Retour à la recherche", color = SnapBlue)
                        }
                    }
                }

                Box {
                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                            .minimumInteractiveComponentSize()
                            .testTag("connect_more_options_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Autres méthodes d’ajout",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Mon QR code") },
                            leadingIcon = { Icon(Icons.Filled.QrCode2, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                mode = ConnectMode.MY_CODE
                            },
                            modifier = Modifier.testTag("menu_my_code")
                        )
                        DropdownMenuItem(
                            text = { Text("Scanner un QR code") },
                            leadingIcon = { Icon(Icons.Filled.QrCodeScanner, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                mode = ConnectMode.SCAN_QR
                            },
                            modifier = Modifier.testTag("menu_scan_qr")
                        )
                        DropdownMenuItem(
                            text = { Text("Lien ou code d'ami") },
                            leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                            onClick = {
                                showOverflowMenu = false
                                mode = ConnectMode.PASTE_LINK
                            },
                            modifier = Modifier.testTag("menu_paste_link")
                        )
                    }
                }
            }

            val selectorModes = listOf(
                ConnectMode.SEARCH_DIRECTORY,
                ConnectMode.CREATE_GROUP,
                ConnectMode.REQUESTS
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                selectorModes.forEach { tab ->
                    val selected = mode == tab
                    val tabShape = RoundedCornerShape(6.dp)
                    Surface(
                        shape = tabShape,
                        color = if (selected) SnapYellow else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (selected) SnapYellow else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clip(tabShape)
                            .clickable { mode = tab }
                            .minimumInteractiveComponentSize()
                            .testTag("connect_tab_${tab.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = when (tab) {
                                    ConnectMode.SEARCH_DIRECTORY -> Icons.Filled.PersonAdd
                                    ConnectMode.CREATE_GROUP -> Icons.Filled.GroupAdd
                                    ConnectMode.REQUESTS -> Icons.Filled.Inbox
                                    else -> Icons.Filled.PersonAdd
                                },
                                contentDescription = null,
                                tint = if (selected) SnapYellowInk else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (tab == ConnectMode.REQUESTS && totalPendingRequests > 0) {
                                    "${tab.chipLabel} ($totalPendingRequests)"
                                } else {
                                    tab.chipLabel
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) SnapYellowInk else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            when (mode) {
                ConnectMode.SEARCH_DIRECTORY -> SearchHandleTabContent(
                    identity = identity,
                    searchState = handleSearchState,
                    onSearch = onSearchByHandle,
                    onClearSearch = onClearHandleSearch,
                    onAddFriend = { pubHex, displayName, handle ->
                        onAddNostrContact(pubHex, displayName, handle)
                        onDismiss()
                    }
                )
                ConnectMode.CREATE_GROUP -> CreateGroupTabContent(
                    availablePeers = approvedFriends.filter { !it.isGroup },
                    onCreate = { name, selected, avatar ->
                        onCreateGroup(name, selected, avatar)
                        onDismiss()
                    }
                )
                ConnectMode.REQUESTS -> FriendRequestsTabContent(
                    pendingServerPeers = pendingServerPeers,
                    pendingP2pRequests = p2pStatus.pendingPeerRequests,
                    onApproveServerPeer = onApproveServerPeer,
                    onRejectServerPeer = onRejectServerPeer,
                    onAcceptP2pRequest = onAcceptPendingRequest,
                    onDismissP2pRequest = onDismissPendingRequest
                )
                ConnectMode.MY_CODE -> MyQrTabContent(
                    identity = identity,
                    inviteUri = inviteUri,
                    compactCode = compactCode,
                    onUpdateDisplayName = onUpdateDisplayName
                )
                ConnectMode.SCAN_QR -> QrScannerTabContent(
                    onQrDetected = { raw ->
                        onAddPeerFromInput(raw, null)
                        onDismiss()
                    }
                )
                ConnectMode.PASTE_LINK -> PasteInviteTabContent(
                    onSubmitCode = { raw, nickname ->
                        onAddPeerFromInput(raw, nickname)
                        onDismiss()
                    }
                )
            }
        }
    }
}

@Composable
private fun FriendRequestsTabContent(
    pendingServerPeers: List<PeerEntity>,
    pendingP2pRequests: List<PeerInvitePayload>,
    onApproveServerPeer: (String) -> Unit,
    onRejectServerPeer: (String) -> Unit,
    onAcceptP2pRequest: (PeerInvitePayload) -> Unit,
    onDismissP2pRequest: (String) -> Unit
) {
    var pendingServerToReject by remember { mutableStateOf<PeerEntity?>(null) }
    var pendingP2pToReject by remember { mutableStateOf<PeerInvitePayload?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (pendingServerPeers.isEmpty() && pendingP2pRequests.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("requests_empty_state")
            ) {
                Text(
                    text = "Aucune demande d'ami en attente.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            pendingServerPeers.forEach { peer ->
                val displayLabel = peer.displayName
                    .takeIf { it.isNotBlank() && !it.startsWith("npub1", ignoreCase = true) }
                    ?: peer.handle?.takeIf { it.isNotBlank() }?.let { "@$it" }
                    ?: "Nouvel ami"
                val subtitleLabel = peer.handle?.takeIf { it.isNotBlank() }
                    ?.let { "@$it • Demande via relais" }
                    ?: "Demande d'ami via relais"

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pending_server_request_${peer.peerId}")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PeerAvatar(
                                name = displayLabel,
                                peerId = peer.peerId,
                                avatarPath = peer.avatarPath,
                                size = 42.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = subtitleLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { pendingServerToReject = peer },
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, WarmCoral.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("reject_server_request_${peer.peerId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = null,
                                    tint = WarmCoral,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Refuser",
                                    color = WarmCoral,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { onApproveServerPeer(peer.peerId) },
                                shape = RoundedCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CyberEmerald,
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("accept_server_request_${peer.peerId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Accepter",
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            pendingP2pRequests.forEach { request ->
                val requestLabel = request.displayName
                    .takeIf { it.isNotBlank() && !it.startsWith("npub1", ignoreCase = true) }
                    ?: "Ami à proximité"

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pending_p2p_request_${request.peerId}")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            PeerAvatar(
                                name = requestLabel,
                                peerId = request.peerId,
                                size = 42.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = requestLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Connexion locale (${request.host})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { pendingP2pToReject = request },
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, WarmCoral.copy(alpha = 0.7f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("reject_p2p_request_${request.peerId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = null,
                                    tint = WarmCoral,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Refuser",
                                    color = WarmCoral,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = { onAcceptP2pRequest(request) },
                                shape = RoundedCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SnapYellow,
                                    contentColor = SnapYellowInk
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("accept_p2p_request_${request.peerId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Accepter",
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingServerToReject?.let { peer ->
        val rejectLabel = peer.displayName
            .takeIf { it.isNotBlank() && !it.startsWith("npub1", ignoreCase = true) }
            ?: peer.handle?.takeIf { it.isNotBlank() }?.let { "@$it" }
            ?: "Cet utilisateur"
        AlertDialog(
            onDismissRequest = { pendingServerToReject = null },
            shape = RoundedCornerShape(6.dp),
            title = { Text("Refuser la demande ?") },
            text = { Text("$rejectLabel ne sera pas ajouté à tes amis.") },
            confirmButton = {
                Button(
                    onClick = {
                        onRejectServerPeer(peer.peerId)
                        pendingServerToReject = null
                    },
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = WarmCoral)
                ) {
                    Text("Refuser")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingServerToReject = null }) {
                    Text("Annuler")
                }
            }
        )
    }

    pendingP2pToReject?.let { request ->
        AlertDialog(
            onDismissRequest = { pendingP2pToReject = null },
            shape = RoundedCornerShape(6.dp),
            title = { Text("Refuser la demande ?") },
            text = { Text("${request.displayName} ne sera pas ajouté à tes amis.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDismissP2pRequest(request.peerId)
                        pendingP2pToReject = null
                    },
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = WarmCoral)
                ) {
                    Text("Refuser")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingP2pToReject = null }) {
                    Text("Annuler")
                }
            }
        )
    }
}

@Composable
private fun SearchHandleTabContent(
    identity: LocalIdentity?,
    searchState: HandleSearchUiState,
    onSearch: (String) -> Unit,
    onClearSearch: () -> Unit,
    onAddFriend: (pubHex: String, displayName: String?, handle: String?) -> Unit
) {
    val context = LocalContext.current
    var queryInput by remember { mutableStateOf("") }
    var copiedOwnHandle by remember { mutableStateOf(false) }

    LaunchedEffect(queryInput) {
        if (queryInput.trim().isEmpty()) {
            onClearSearch()
        } else {
            delay(280L)
            onSearch(queryInput)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (identity != null && identity.normalizedHandle.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (identity.publicDirectoryEnabled) {
                                "Profil trouvable par nom d'utilisateur"
                            } else {
                                "Profil discret (ajout par QR code ou lien)"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (identity.publicDirectoryEnabled) {
                                identity.normalizedHandle
                            } else {
                                identity.nostrNpub.take(18) + "…"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = OlivePrimaryLight,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val toCopy = if (identity.publicDirectoryEnabled) {
                                identity.normalizedHandle
                            } else {
                                identity.nostrNpub
                            }
                            clipboard.setPrimaryClip(ClipData.newPlainText("Nom d'utilisateur Quarrel", toCopy))
                            copiedOwnHandle = true
                        },
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (copiedOwnHandle) "Copié !" else "Copier")
                    }
                }
            }
        }

        OutlinedTextField(
            value = queryInput,
            onValueChange = { queryInput = it },
            placeholder = { Text("Chercher par nom d'utilisateur ou code ami") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.AlternateEmail,
                    contentDescription = null,
                    tint = OlivePrimaryLight
                )
            },
            trailingIcon = {
                if (queryInput.isNotEmpty()) {
                    IconButton(onClick = { queryInput = "" }) {
                        Icon(Icons.Filled.Close, contentDescription = "Effacer", modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(
                onSearch = {
                    if (queryInput.trim().isNotEmpty()) onSearch(queryInput)
                }
            ),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("search_handle_input")
        )

        if (queryInput.trim().isEmpty()) {
            Text(
                text = "Cherche un nom d'utilisateur ou partage ton QR code.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else if (searchState.isSearching && searchState.results.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    color = SnapYellow,
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.5.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Recherche en cours…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (searchState.errorMessage != null && searchState.results.isEmpty()) {
            Text(
                text = searchState.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = WarmCoral,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else if (searchState.hasSearched && searchState.results.isEmpty()) {
            Text(
                text = "Aucun profil trouvé pour « ${queryInput.trim()} ».",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else if (searchState.results.isNotEmpty()) {
            Text(
                text = "Résultats (${searchState.results.size})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            searchState.results.forEach { profile ->
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("handle_result_${profile.handle}")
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
                                name = profile.displayName,
                                peerId = profile.pubHex,
                                size = 42.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = profile.handle.removePrefix("@"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = OlivePrimaryLight,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = { onAddFriend(profile.pubHex, profile.displayName, profile.handle) },
                            shape = RoundedCornerShape(6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SnapYellow,
                                contentColor = SnapYellowInk
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("add_found_handle_${profile.handle}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Ajouter", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MyQrTabContent(
    identity: LocalIdentity?,
    inviteUri: String?,
    compactCode: String?,
    onUpdateDisplayName: (String) -> Unit
) {
    val context = LocalContext.current
    var editingName by remember(identity?.displayName) {
        mutableStateOf(identity?.displayName ?: "")
    }
    var copiedFeedback by remember { mutableStateOf(false) }

    val qrBitmap = remember(inviteUri) {
        inviteUri?.let { InviteLinkCodec.generateQrBitmap(it, 560) }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = editingName,
                onValueChange = { if (it.length <= 28) editingName = it },
                label = { Text("Ton pseudo") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(6.dp)
            )
            IconButton(
                onClick = { onUpdateDisplayName(editingName) },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("save_display_name_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "Enregistrer le pseudo",
                    tint = SnapYellow
                )
            }
        }

        if (qrBitmap != null) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.White,
                border = BorderStroke(3.dp, SnapYellow)
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = "Mon QR code Quarrel",
                    modifier = Modifier
                        .size(216.dp)
                        .padding(14.dp)
                )
            }
        }

        if (!compactCode.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = inviteUri ?: compactCode,
                    style = MaterialTheme.typography.labelSmall,
                    color = SnapBlue,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val toCopy = inviteUri ?: compactCode ?: return@OutlinedButton
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Lien Quarrel", toCopy))
                    copiedFeedback = true
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("copy_invite_button"),
                shape = RoundedCornerShape(6.dp)
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (copiedFeedback) "Copié !" else "Copier")
            }

            Button(
                onClick = {
                    val text = inviteUri ?: compactCode ?: return@Button
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "Ajoute-moi sur Quarrel (${identity?.displayHandle ?: ""}) : $text")
                    }
                    context.startActivity(Intent.createChooser(intent, "Partager mon lien Quarrel"))
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("share_invite_button"),
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SnapYellow,
                    contentColor = SnapYellowInk
                )
            ) {
                Icon(
                    Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Partager", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun QrScannerTabContent(
    onQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }
    var scanError by remember { mutableStateOf<String?>(null) }
    var alreadyMatched by remember { mutableStateOf(false) }

    if (!hasCameraPermission) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Autorise la caméra pour scanner le code d’un ami.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = { launcher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.minimumInteractiveComponentSize(),
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SnapYellow, contentColor = SnapYellowInk)
            ) {
                Text("Autoriser la caméra", fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    if (scanError != null) {
        Text(
            text = scanError!!,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(16.dp)
        )
        return
    }

    val previewView = remember {
        PreviewView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        val mainExecutor = ContextCompat.getMainExecutor(context)
        var bound: ProcessCameraProvider? = null

        future.addListener({
            runCatching {
                val provider = future.get()
                bound = provider
                val preview = Preview.Builder().build().apply {
                    surfaceProvider = previewView.surfaceProvider
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .apply {
                        setAnalyzer(analyzerExecutor) { imageProxy ->
                            if (!alreadyMatched) {
                                val text = InviteLinkCodec.decodeQrFromImageProxy(imageProxy)
                                if (text != null && InviteLinkCodec.decode(text) != null) {
                                    alreadyMatched = true
                                    mainExecutor.execute { onQrDetected(text) }
                                }
                            }
                            imageProxy.close()
                        }
                    }
                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            }.onFailure {
                scanError = "Caméra indisponible pour le scan. Utilise le menu ⋮ > Coller un lien."
            }
        }, mainExecutor)

        onDispose {
            bound?.unbindAll()
            analyzerExecutor.shutdown()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(290.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        Box(
            modifier = Modifier
                .size(190.dp)
                .border(3.dp, SnapYellow, RoundedCornerShape(6.dp))
        )
        Text(
            text = "Aligne le QR code de ton ami",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun PasteInviteTabContent(
    onSubmitCode: (rawInput: String, customNickname: String?) -> Unit
) {
    var inputCode by remember { mutableStateOf("") }
    var friendPseudo by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Colle le lien ou le code reçu de ton ami pour l’ajouter.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = inputCode,
            onValueChange = { inputCode = it },
            placeholder = { Text("Lien quarrel://… ou code ami") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("paste_invite_input"),
            minLines = 3,
            maxLines = 5,
            shape = RoundedCornerShape(6.dp)
        )
        OutlinedTextField(
            value = friendPseudo,
            onValueChange = { if (it.length <= 28) friendPseudo = it },
            label = { Text("Pseudo de l’ami (optionnel)") },
            placeholder = { Text("Ex : Camille, Léo…") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("paste_invite_pseudo_input"),
            shape = RoundedCornerShape(6.dp)
        )
        Button(
            onClick = {
                onSubmitCode(inputCode, friendPseudo.trim().takeIf { it.isNotBlank() })
            },
            enabled = inputCode.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .minimumInteractiveComponentSize()
                .testTag("submit_invite_button"),
            shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = SnapYellow,
                contentColor = SnapYellowInk
            )
        ) {
            Text("Ajouter cet ami", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CreateGroupTabContent(
    availablePeers: List<PeerEntity>,
    onCreate: (name: String, members: List<PeerEntity>, avatarBitmap: Bitmap?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var groupName by remember { mutableStateOf("") }
    var groupAvatar by remember { mutableStateOf<Bitmap?>(null) }
    val selectedIds = remember { mutableStateListOf<String>() }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    PhotoProcessor.decodeSampledBitmapFromUri(context, uri, 480, preferRgb565 = false)
                }
                if (bmp != null) groupAvatar = bmp
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (availablePeers.size < 2) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Ajoute au moins 2 amis pour créer un groupe.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                        .clickable {
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .testTag("create_group_avatar_picker"),
                    contentAlignment = Alignment.Center
                ) {
                    if (groupAvatar != null) {
                        Image(
                            bitmap = groupAvatar!!.asImageBitmap(),
                            contentDescription = "Photo du groupe",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = "Photo groupe",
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
                        .testTag("create_group_name_input"),
                    shape = RoundedCornerShape(6.dp)
                )
            }

            Text(
                text = "Membres (${selectedIds.size} sélectionné(s), min. 2) :",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            availablePeers.forEach { friend ->
                val checked = friend.peerId in selectedIds
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (checked) SnapYellow.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, if (checked) SnapYellow else MaterialTheme.colorScheme.outline),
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
                            size = 36.dp,
                            avatarPath = friend.avatarPath
                        )
                        Spacer(modifier = Modifier.width(10.dp))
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

            Button(
                onClick = {
                    val chosen = availablePeers.filter { it.peerId in selectedIds }
                    onCreate(groupName.ifBlank { "Groupe Quarrel" }, chosen, groupAvatar)
                },
                enabled = selectedIds.size >= 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("confirm_create_group_button"),
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SnapYellow,
                    contentColor = SnapYellowInk
                )
            ) {
                Icon(Icons.Filled.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Créer le groupe (${selectedIds.size})", fontWeight = FontWeight.Bold)
            }
        }
    }
}
