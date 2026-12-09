package fr.galaxie.quarrel.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import fr.galaxie.quarrel.calls.CallParticipant
import fr.galaxie.quarrel.calls.CallPhase
import fr.galaxie.quarrel.calls.CallUiState
import fr.galaxie.quarrel.calls.ParticipantCallStatus
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.DiscordGreen
import fr.galaxie.quarrel.ui.theme.ObsidianBg
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CallScreen(
    callState: CallUiState,
    availableFriends: List<PeerEntity> = emptyList(),
    onInvitePeers: (List<PeerEntity>) -> Unit = {},
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onHangup: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onShowFeedback: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (callState.phase == CallPhase.IDLE) return

    val context = LocalContext.current
    var showInviteSheet by remember { mutableStateOf(false) }

    BackHandler {
        when {
            showInviteSheet -> showInviteSheet = false
            callState.phase == CallPhase.INCOMING_RINGING -> onReject()
            else -> onHangup()
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onAccept()
        } else {
            onShowFeedback("Permission micro requise pour répondre à l'appel.")
            onReject()
        }
    }

    var elapsedSeconds by remember(callState.callId, callState.phase) { mutableLongStateOf(0L) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(callState.phase, callState.startedAtMillis, callState.callId) {
        while (true) {
            val currentMs = System.currentTimeMillis()
            nowMillis = currentMs
            elapsedSeconds = if (callState.phase == CallPhase.ACTIVE && callState.startedAtMillis > 0L) {
                ((currentMs - callState.startedAtMillis) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
            delay(400L)
        }
    }

    val isMultiParty = callState.isGroupCall || callState.participants.size > 1
    val activeParticipantIds = remember(callState.participants) {
        callState.participants
            .filter { it.status == ParticipantCallStatus.CONNECTED || it.status == ParticipantCallStatus.RINGING }
            .map { it.peerId }
            .toSet()
    }
    val invitableFriends = remember(availableFriends, activeParticipantIds) {
        availableFriends.filter { !it.isGroup && it.isApproved && !it.isBlocked && it.peerId !in activeParticipantIds }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "call_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val statusText = when (callState.phase) {
        CallPhase.OUTGOING_RINGING -> if (isMultiParty) "Appel de groupe en cours…" else "Appel en cours…"
        CallPhase.INCOMING_RINGING -> if (isMultiParty) "Appel à plusieurs entrant" else "Appel audio entrant"
        CallPhase.ACTIVE -> {
            val mins = elapsedSeconds / 60L
            val secs = elapsedSeconds % 60L
            val connectedCount = callState.participants.count { it.status == ParticipantCallStatus.CONNECTED } + 1
            if (isMultiParty) {
                String.format(Locale.FRANCE, "%d en ligne • %02d:%02d", connectedCount, mins, secs)
            } else {
                String.format(Locale.FRANCE, "En ligne • %02d:%02d", mins, secs)
            }
        }
        CallPhase.IDLE -> ""
    }

    val ringColor = if (callState.phase == CallPhase.ACTIVE) DiscordGreen else CyberEmerald

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF14181D),
                        ObsidianBg,
                        Color(0xFF0A0C0F)
                    )
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 540.dp)
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = CyberEmerald.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, CyberEmerald.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isMultiParty) Icons.Filled.Group else Icons.Filled.Lock,
                        contentDescription = null,
                        tint = CyberEmerald,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isMultiParty) "Appel à plusieurs chiffré" else "Appel audio privé chiffré",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = CyberEmerald
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isMultiParty && callState.participants.isNotEmpty()) {
                    Text(
                        text = callState.peerName.ifBlank { "Appel à plusieurs" },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (callState.phase == CallPhase.ACTIVE) DiscordGreen else Color(0xFFB5BAC1),
                        modifier = Modifier.testTag("call_status_label")
                    )

                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        maxItemsInEachRow = 3
                    ) {
                        ParticipantTile(
                            name = "Moi",
                            peerId = "me",
                            avatarPath = null,
                            statusLabel = if (callState.isMuted) "Micro coupé" else "En ligne",
                            statusColor = if (callState.isMuted) WarmCoral else DiscordGreen,
                            isSpeaking = false
                        )
                        callState.participants.forEach { participant ->
                            val isSpeaking = participant.status == ParticipantCallStatus.CONNECTED &&
                                (nowMillis - participant.lastAudioAtMillis) < 700L
                            val (label, color) = when (participant.status) {
                                ParticipantCallStatus.CONNECTED -> if (isSpeaking) "Parle…" to DiscordGreen else "En ligne" to CyberEmerald
                                ParticipantCallStatus.RINGING -> "Sonne…" to SnapYellow
                                ParticipantCallStatus.DECLINED -> "Refusé" to WarmCoral
                                ParticipantCallStatus.LEFT -> "Parti" to Color(0xFF949BA4)
                            }
                            ParticipantTile(
                                name = participant.displayName,
                                peerId = participant.peerId,
                                avatarPath = participant.avatarPath,
                                statusLabel = label,
                                statusColor = color,
                                isSpeaking = isSpeaking
                            )
                        }
                    }
                } else {
                    Box(contentAlignment = Alignment.Center) {
                        if (callState.phase == CallPhase.INCOMING_RINGING || callState.phase == CallPhase.OUTGOING_RINGING) {
                            Box(
                                modifier = Modifier
                                    .size(136.dp)
                                    .scale(pulseScale)
                                    .clip(CircleShape)
                                    .background(ringColor.copy(alpha = 0.16f))
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(2.5.dp, ringColor.copy(alpha = 0.65f)),
                            modifier = Modifier.size(118.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                PeerAvatar(
                                    name = callState.peerName.ifBlank { "Ami" },
                                    peerId = callState.peerId.ifBlank { callState.callId },
                                    size = 108.dp,
                                    isOnline = callState.phase == CallPhase.ACTIVE,
                                    avatarPath = callState.peerAvatarPath
                                )
                            }
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = callState.peerName.ifBlank { "Ami Quarrel" },
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (callState.phase == CallPhase.ACTIVE) DiscordGreen else Color(0xFFB5BAC1),
                            modifier = Modifier.testTag("call_status_label")
                        )
                        if (callState.phase == CallPhase.ACTIVE && callState.isMuted) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = WarmCoral.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = "Micro coupé",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = WarmCoral,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (callState.phase == CallPhase.INCOMING_RINGING) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallControlButton(
                            icon = Icons.Filled.CallEnd,
                            label = "Refuser",
                            containerColor = WarmCoral,
                            contentColor = Color.White,
                            testTag = "call_reject_button",
                            onClick = onReject
                        )
                        CallControlButton(
                            icon = Icons.Filled.Call,
                            label = "Répondre",
                            containerColor = DiscordGreen,
                            contentColor = Color.White,
                            testTag = "call_accept_button",
                            onClick = {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    onAccept()
                                } else {
                                    micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallControlButton(
                            icon = if (callState.isMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                            label = if (callState.isMuted) "Coupé" else "Micro",
                            containerColor = if (callState.isMuted) Color.White else Color(0xFF2B2D31),
                            contentColor = if (callState.isMuted) ObsidianBg else Color.White,
                            buttonSize = 56,
                            testTag = "call_mute_button",
                            onClick = onToggleMute
                        )
                        CallControlButton(
                            icon = Icons.Filled.PersonAdd,
                            label = "Ajouter",
                            containerColor = Color(0xFF2B2D31),
                            contentColor = if (invitableFriends.isNotEmpty()) SnapYellow else Color(0xFF949BA4),
                            buttonSize = 56,
                            testTag = "call_invite_button",
                            onClick = {
                                if (invitableFriends.isEmpty()) {
                                    onShowFeedback("Tous tes amis disponibles sont déjà dans cet appel.")
                                } else {
                                    showInviteSheet = true
                                }
                            }
                        )
                        CallControlButton(
                            icon = if (callState.isSpeakerOn) {
                                Icons.AutoMirrored.Filled.VolumeUp
                            } else {
                                Icons.AutoMirrored.Filled.VolumeDown
                            },
                            label = if (callState.isSpeakerOn) "Haut-parleur" else "Écouteur",
                            containerColor = if (callState.isSpeakerOn) Color.White else Color(0xFF2B2D31),
                            contentColor = if (callState.isSpeakerOn) ObsidianBg else Color.White,
                            buttonSize = 56,
                            testTag = "call_speaker_button",
                            onClick = onToggleSpeaker
                        )
                        CallControlButton(
                            icon = Icons.Filled.CallEnd,
                            label = "Raccrocher",
                            containerColor = WarmCoral,
                            contentColor = Color.White,
                            buttonSize = 62,
                            testTag = "call_hangup_button",
                            onClick = onHangup
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    if (showInviteSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val selectedIds = remember { mutableStateListOf<String>() }

        ModalBottomSheet(
            onDismissRequest = { showInviteSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            modifier = Modifier.testTag("call_invite_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Ajouter à l’appel",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    TextButton(
                        onClick = { showInviteSheet = false },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Fermer")
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(invitableFriends, key = { it.peerId }) { friend ->
                        val isSelected = friend.peerId in selectedIds
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isSelected) SnapYellow.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) SnapYellow else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    if (isSelected) selectedIds.remove(friend.peerId)
                                    else selectedIds.add(friend.peerId)
                                }
                                .testTag("call_invite_friend_${friend.peerId}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                PeerAvatar(
                                    name = friend.displayName,
                                    peerId = friend.peerId,
                                    size = 38.dp,
                                    isOnline = friend.isOnline,
                                    avatarPath = friend.avatarPath
                                )
                                Text(
                                    text = friend.displayName,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { checked ->
                                        if (checked && friend.peerId !in selectedIds) selectedIds.add(friend.peerId)
                                        else if (!checked) selectedIds.remove(friend.peerId)
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = SnapYellow,
                                        checkmarkColor = SnapYellowInk
                                    )
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val toInvite = invitableFriends.filter { it.peerId in selectedIds }
                        if (toInvite.isNotEmpty()) {
                            onInvitePeers(toInvite)
                            showInviteSheet = false
                        }
                    },
                    enabled = selectedIds.isNotEmpty(),
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SnapYellow,
                        contentColor = SnapYellowInk
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("call_invite_confirm_button")
                ) {
                    Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (selectedIds.isEmpty()) "Sélectionner des amis" else "Inviter (${selectedIds.size})",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun ParticipantTile(
    name: String,
    peerId: String,
    avatarPath: String?,
    statusLabel: String,
    statusColor: Color,
    isSpeaking: Boolean
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = Color(0xFF1E2126),
        border = BorderStroke(
            width = if (isSpeaking) 2.dp else 1.dp,
            color = if (isSpeaking) DiscordGreen else Color(0xFF2F333B)
        ),
        modifier = Modifier
            .widthIn(min = 96.dp, max = 128.dp)
            .testTag("call_participant_tile_$peerId")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PeerAvatar(
                name = name,
                peerId = peerId,
                size = 52.dp,
                isOnline = statusColor == DiscordGreen || statusColor == CyberEmerald,
                avatarPath = avatarPath
            )
            Text(
                text = name.substringBefore(" "),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CallControlButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    contentColor: Color,
    testTag: String,
    buttonSize: Int = 60,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(buttonSize.dp)
                .clip(CircleShape)
                .background(containerColor)
                .minimumInteractiveComponentSize()
                .testTag(testTag)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size((buttonSize * 0.44f).dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFFDCDDDE)
        )
    }
}
