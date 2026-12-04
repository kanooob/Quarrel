package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.data.local.ActivityType
import com.example.p2p.P2pStatus
import com.example.ui.theme.AmberPulse
import com.example.ui.theme.CyberEmerald
import com.example.ui.theme.DiscordDnd
import com.example.ui.theme.DiscordGreen
import com.example.ui.theme.DiscordIdle
import com.example.ui.theme.DiscordOfflineGray
import com.example.ui.theme.QuarrelCyan
import com.example.ui.theme.QuarrelOlive
import com.example.ui.theme.QuarrelOliveInk
import com.example.ui.theme.QuarrelOliveLight
import com.example.ui.theme.QuarrelPink
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun QuarrelLogo(
    size: Dp = 64.dp,
    showBadge: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (showBadge) {
        Surface(
            modifier = modifier.size(size),
            shape = RoundedCornerShape(size * 0.28f),
            color = Color(0xFF0E1114),
            border = BorderStroke(1.5.dp, QuarrelOlive.copy(alpha = 0.45f))
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_quarrel_logo),
                    contentDescription = "Logo Quarrel",
                    modifier = Modifier.size(size * 0.62f)
                )
            }
        }
    } else {
        Image(
            painter = painterResource(id = R.drawable.ic_quarrel_logo),
            contentDescription = "Logo Quarrel",
            modifier = modifier.size(size)
        )
    }
}

@Composable
fun PeerAvatar(
    name: String,
    peerId: String,
    size: Dp = 46.dp,
    isOnline: Boolean? = null,
    presenceStatus: String? = null,
    avatarPath: String? = null,
    isGroup: Boolean = false,
    hasStoryRing: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val palette = listOf(
        Pair(QuarrelOlive, QuarrelOliveLight),
        Pair(QuarrelCyan, Color(0xFF3E7B91)),
        Pair(QuarrelPink, Color(0xFFB53B4B)),
        Pair(CyberEmerald, Color(0xFF1D9A63)),
        Pair(Color(0xFF8A7FC4), Color(0xFF645AA0))
    )
    val idx = abs(peerId.hashCode()) % palette.size
    val (c1, c2) = palette[idx]
    val initials = name.trim()
        .split(" ")
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifEmpty { "QR" }

    val avatarFile = avatarPath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }

    Box(modifier = Modifier.size(size)) {
        val innerMod = Modifier
            .fillMaxSize()
            .clip(CircleShape)
            .let { m ->
                if (onClick != null) m.clickable(onClick = onClick) else m
            }

        Box(modifier = innerMod) {
            if (avatarFile != null) {
                AsyncImage(
                    model = avatarFile,
                    contentDescription = "Photo de profil de $name",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(c1, c2))),
                    contentAlignment = Alignment.Center
                ) {
                    if (isGroup) {
                        Icon(
                            imageVector = Icons.Filled.Group,
                            contentDescription = name,
                            tint = QuarrelOliveInk,
                            modifier = Modifier.size(size * 0.52f)
                        )
                    } else {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = QuarrelOliveInk
                        )
                    }
                }
            }
        }

        if (isGroup && avatarFile != null) {
            val badgeSize = (size * 0.34f).coerceIn(13.dp, 22.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(badgeSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(QuarrelCyan),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Group,
                    contentDescription = "Groupe",
                    tint = Color.White,
                    modifier = Modifier.size(badgeSize * 0.58f)
                )
            }
        } else if ((isOnline != null || presenceStatus != null) && !isGroup) {
            val effectiveStatus = when {
                presenceStatus == "dnd" -> "dnd"
                presenceStatus == "idle" -> "idle"
                presenceStatus == "offline" -> "offline"
                presenceStatus == "online" -> "online"
                isOnline == true -> "online"
                else -> "offline"
            }
            val dotColor by animateColorAsState(
                targetValue = when (effectiveStatus) {
                    "online" -> DiscordGreen
                    "idle" -> DiscordIdle
                    "dnd" -> DiscordDnd
                    else -> DiscordOfflineGray
                },
                label = "discord_status_dot"
            )
            val dotOuterSize = (size * 0.30f).coerceIn(11.dp, 20.dp)
            val cutoutPad = (size * 0.05f).coerceIn(1.5.dp, 3.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(dotOuterSize)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.background)
                    .padding(cutoutPad),
                contentAlignment = Alignment.Center
            ) {
                if (effectiveStatus == "offline") {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(dotColor)
                            .padding((dotOuterSize * 0.16f).coerceAtLeast(2.dp))
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.background)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(CircleShape)
                            .background(dotColor),
                        contentAlignment = Alignment.Center
                    ) {
                        if (effectiveStatus == "dnd") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.58f)
                                    .size(height = 2.dp, width = dotOuterSize * 0.4f)
                                    .clip(RoundedCornerShape(50))
                                    .background(MaterialTheme.colorScheme.background)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun StreakBadge(
    streakCount: Int,
    modifier: Modifier = Modifier
) {
    if (streakCount <= 0) return
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = AmberPulse.copy(alpha = 0.16f)
    ) {
        Text(
            text = "🔥 $streakCount",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = AmberPulse,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun ActivityStatusPill(
    activityType: String,
    activityDetail: String,
    modifier: Modifier = Modifier
) {
    val parsed = remember(activityDetail) { ActivityType.parseRichDetail(activityDetail) }
    var nowMs by remember(activityDetail) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(parsed.startedAt, activityType) {
        if (activityType.isNotBlank() && parsed.startedAt > 0L) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }
    val formatted = ActivityType.formatDisplay(activityType, activityDetail, nowMs)
    if (formatted.isBlank()) return
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = QuarrelCyan.copy(alpha = 0.14f)
    ) {
        Text(
            text = formatted,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = QuarrelCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
fun ScorePill(
    score: Int,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = RoundedCornerShape(50),
        color = QuarrelOlive.copy(alpha = 0.20f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Bolt,
                contentDescription = "Score Quarrel",
                tint = QuarrelOliveLight,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = "$score",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = QuarrelOliveLight
            )
        }
    }
}

@Composable
fun P2pStatusStrip(
    status: P2pStatus,
    pendingOutboxCount: Int,
    onSyncClick: () -> Unit,
    onOpenQrClick: () -> Unit,
    federationMessage: String? = null,
    modifier: Modifier = Modifier
) {
    val isReady = status.isListening || federationMessage != null
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onSyncClick),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (isReady) CyberEmerald else Color(0xFF64748B))
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        status.isSyncing -> "Actualisation…"
                        pendingOutboxCount > 0 -> "$pendingOutboxCount message(s) en attente"
                        isReady -> "Connecté • Chiffré"
                        else -> "Hors ligne"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onSyncClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("sync_now_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Actualiser",
                        tint = QuarrelCyan,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onOpenQrClick,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("open_qr_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCode2,
                        contentDescription = "Mon QR code",
                        tint = QuarrelOliveLight,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun E2eePill(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(CyberEmerald.copy(alpha = 0.12f))
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Lock,
            contentDescription = "Messages privés",
            tint = CyberEmerald,
            modifier = Modifier.size(11.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = "Privé",
            style = MaterialTheme.typography.labelSmall,
            color = CyberEmerald
        )
    }
}

fun formatRelativeTime(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    return when {
        diff < 60_000L -> "À l’instant"
        diff < 3_600_000L -> "${diff / 60_000L} min"
        diff < 86_400_000L -> SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(timestamp))
        else -> SimpleDateFormat("dd MMM", Locale.FRANCE).format(Date(timestamp))
    }
}
