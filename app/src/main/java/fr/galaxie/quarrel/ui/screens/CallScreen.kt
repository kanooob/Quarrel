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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import fr.galaxie.quarrel.calls.CallPhase
import fr.galaxie.quarrel.calls.CallUiState
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.DiscordGreen
import fr.galaxie.quarrel.ui.theme.ObsidianBg
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun CallScreen(
    callState: CallUiState,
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
    BackHandler {
        if (callState.phase == CallPhase.INCOMING_RINGING) {
            onReject()
        } else {
            onHangup()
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
    LaunchedEffect(callState.phase, callState.startedAtMillis, callState.callId) {
        if (callState.phase == CallPhase.ACTIVE && callState.startedAtMillis > 0L) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - callState.startedAtMillis) / 1000L).coerceAtLeast(0L)
                delay(500L)
            }
        } else {
            elapsedSeconds = 0L
        }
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
        CallPhase.OUTGOING_RINGING -> "Appel en cours…"
        CallPhase.INCOMING_RINGING -> "Appel audio entrant"
        CallPhase.ACTIVE -> {
            val mins = elapsedSeconds / 60L
            val secs = elapsedSeconds % 60L
            String.format(Locale.FRANCE, "En ligne • %02d:%02d", mins, secs)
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
                .widthIn(max = 520.dp)
                .padding(horizontal = 24.dp, vertical = 28.dp),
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
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = CyberEmerald,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Appel audio privé chiffré",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = CyberEmerald
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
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
                            label = if (callState.isMuted) "Micro coupé" else "Micro",
                            containerColor = if (callState.isMuted) Color.White else Color(0xFF2B2D31),
                            contentColor = if (callState.isMuted) ObsidianBg else Color.White,
                            testTag = "call_mute_button",
                            onClick = onToggleMute
                        )
                        CallControlButton(
                            icon = Icons.Filled.CallEnd,
                            label = "Raccrocher",
                            containerColor = WarmCoral,
                            contentColor = Color.White,
                            buttonSize = 68,
                            testTag = "call_hangup_button",
                            onClick = onHangup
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
                            testTag = "call_speaker_button",
                            onClick = onToggleSpeaker
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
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
