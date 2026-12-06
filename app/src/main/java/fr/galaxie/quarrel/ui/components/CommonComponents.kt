package fr.galaxie.quarrel.ui.components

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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import fr.galaxie.quarrel.R
import fr.galaxie.quarrel.data.local.ActivityType
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.ServerEntity
import fr.galaxie.quarrel.data.local.ServerStatus
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.p2p.P2pStatus
import fr.galaxie.quarrel.ui.theme.AmberPulse
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.DiscordDnd
import fr.galaxie.quarrel.ui.theme.DiscordGreen
import fr.galaxie.quarrel.ui.theme.DiscordIdle
import fr.galaxie.quarrel.ui.theme.DiscordOfflineGray
import fr.galaxie.quarrel.ui.theme.QuarrelCyan
import fr.galaxie.quarrel.ui.theme.QuarrelOlive
import fr.galaxie.quarrel.ui.theme.QuarrelOliveInk
import fr.galaxie.quarrel.ui.theme.QuarrelOliveLight
import fr.galaxie.quarrel.ui.theme.QuarrelPink
import fr.galaxie.quarrel.ui.theme.WarmCoral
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

fun effectiveStreakCount(
    streakCount: Int,
    streakUpdatedDay: Long,
    todayDay: Long = NexoRepository.epochDayLocal(System.currentTimeMillis())
): Int {
    if (streakCount <= 0 || streakUpdatedDay <= 0L) return 0
    return if (todayDay - streakUpdatedDay > 1L) 0 else streakCount
}

fun effectiveStreakCount(
    peer: PeerEntity,
    todayDay: Long = NexoRepository.epochDayLocal(System.currentTimeMillis())
): Int = effectiveStreakCount(peer.streakCount, peer.streakUpdatedDay, todayDay)

fun isStreakExpiringSoon(
    streakCount: Int,
    streakUpdatedDay: Long,
    lastMySnapDay: Long,
    todayDay: Long = NexoRepository.epochDayLocal(System.currentTimeMillis())
): Boolean {
    val active = effectiveStreakCount(streakCount, streakUpdatedDay, todayDay)
    return active > 0 && streakUpdatedDay < todayDay && lastMySnapDay < todayDay
}

fun isStreakExpiringSoon(
    peer: PeerEntity,
    todayDay: Long = NexoRepository.epochDayLocal(System.currentTimeMillis())
): Boolean = isStreakExpiringSoon(peer.streakCount, peer.streakUpdatedDay, peer.lastMySnapDay, todayDay)

@Composable
fun StreakBadge(
    streakCount: Int,
    isExpiringSoon: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (streakCount <= 0) return
    val bgColor = if (isExpiringSoon) WarmCoral.copy(alpha = 0.18f) else AmberPulse.copy(alpha = 0.16f)
    val fgColor = if (isExpiringSoon) WarmCoral else AmberPulse
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bgColor
    ) {
        Text(
            text = if (isExpiringSoon) "⌛ 🔥 $streakCount" else "🔥 $streakCount",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fgColor,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
        )
    }
}

fun activityAccentColor(activityType: String): Color = when (activityType) {
    ActivityType.MUSIC -> DiscordGreen
    ActivityType.GAMING -> Color(0xFF7983F5)
    ActivityType.VIDEO -> WarmCoral
    ActivityType.STREAMING -> Color(0xFFA855F7)
    ActivityType.COMPETING -> AmberPulse
    ActivityType.CHILL -> QuarrelCyan
    ActivityType.WORK -> QuarrelOliveLight
    else -> QuarrelCyan
}

fun activityCustomIconVector(activityType: String): ImageVector = when (activityType) {
    ActivityType.MUSIC -> Icons.Rounded.MusicNote
    ActivityType.VIDEO -> Icons.Rounded.PlayCircle
    ActivityType.GAMING -> Icons.Rounded.SportsEsports
    ActivityType.STREAMING -> Icons.Rounded.Sensors
    ActivityType.COMPETING -> Icons.Rounded.EmojiEvents
    ActivityType.CHILL -> Icons.Rounded.LocalCafe
    ActivityType.WORK -> Icons.Rounded.LaptopMac
    else -> Icons.Rounded.MusicNote
}

@Composable
fun ActivityCustomIcon(
    activityType: String,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    tint: Color = activityAccentColor(activityType),
    withBadge: Boolean = false
) {
    if (activityType.isBlank()) return
    val icon = activityCustomIconVector(activityType)
    if (withBadge) {
        Box(
            modifier = modifier
                .size(size + 6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(tint.copy(alpha = 0.20f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = ActivityType.label(activityType),
                tint = tint,
                modifier = Modifier.size(size)
            )
        }
    } else {
        Icon(
            imageVector = icon,
            contentDescription = ActivityType.label(activityType),
            tint = tint,
            modifier = modifier.size(size)
        )
    }
}

@Composable
fun ActivityStatusPill(
    activityType: String,
    activityDetail: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val parsed = remember(activityDetail) { ActivityType.parseRichDetail(activityDetail) }
    var nowMs by remember(activityDetail) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(parsed.startedAt, activityType, compact) {
        if (!compact && activityType.isNotBlank() && parsed.startedAt > 0L) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }
    val text = if (compact) {
        ActivityType.formatShortTitle(activityType, activityDetail)
    } else {
        ActivityType.formatHeadline(activityType, activityDetail, nowMs, includeElapsed = true)
    }
    if (text.isBlank()) return
    val accent = activityAccentColor(activityType)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = accent.copy(alpha = if (compact) 0.14f else 0.15f),
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.30f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(
                horizontal = if (compact) 7.dp else 9.dp,
                vertical = if (compact) 2.dp else 3.dp
            )
        ) {
            ActivityCustomIcon(
                activityType = activityType,
                size = if (compact) 12.dp else 13.dp,
                tint = accent
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (compact) FontWeight.SemiBold else FontWeight.Medium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ActivityRichCard(
    activityType: String,
    activityDetail: String,
    modifier: Modifier = Modifier
) {
    if (activityType.isBlank()) return
    val parsed = remember(activityDetail) { ActivityType.parseRichDetail(activityDetail) }
    var nowMs by remember(activityDetail) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(parsed.startedAt, activityType) {
        if (parsed.startedAt > 0L) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }
    val accent = activityAccentColor(activityType)
    val title = ActivityType.formatShortTitle(activityType, activityDetail)
    val elapsed = ActivityType.formatElapsed(parsed.startedAt, nowMs)
    val subtitle = parsed.details.takeIf { it.isNotBlank() && it != title }
    val stateLine = parsed.state.takeIf { it.isNotBlank() }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = accent.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.18f))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                ActivityCustomIcon(
                    activityType = activityType,
                    size = 21.dp,
                    tint = accent
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = ActivityType.verb(activityType).uppercase(Locale.getDefault()),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        letterSpacing = 0.6.sp,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        maxLines = 1
                    )
                    if (elapsed.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accent.copy(alpha = 0.18f)
                        ) {
                            Text(
                                text = elapsed,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = accent,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (stateLine != null) {
                    Text(
                        text = stateLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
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

@Composable
fun DiscreetServerStatusBadge(
    servers: List<ServerEntity>,
    isSyncing: Boolean,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val enabledServers = remember(servers) { servers.filter { it.enabled } }
    val connectedCount = remember(enabledServers) {
        enabledServers.count { it.status == ServerStatus.CONNECTED }
    }
    val totalEnabled = enabledServers.size

    val dotColor by animateColorAsState(
        targetValue = when {
            totalEnabled == 0 -> Color(0xFF64748B)
            connectedCount == totalEnabled -> CyberEmerald
            connectedCount > 0 -> AmberPulse
            else -> WarmCoral
        },
        label = "server_status_dot"
    )

    Box(modifier = modifier) {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier
                .size(36.dp)
                .minimumInteractiveComponentSize()
                .testTag("discreet_server_status_badge")
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.85f))
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Statut des serveurs",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = when {
                        totalEnabled == 0 -> "Aucun serveur privé activé"
                        isSyncing -> "Synchronisation en cours…"
                        connectedCount == totalEnabled -> "Tous les serveurs sont connectés"
                        connectedCount > 0 -> "$connectedCount sur $totalEnabled serveurs connectés"
                        else -> "Serveurs injoignables"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = dotColor
                )
            }
            if (servers.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                servers.forEach { srv ->
                    val srvColor = when {
                        !srv.enabled -> Color(0xFF64748B)
                        srv.status == ServerStatus.CONNECTED -> CyberEmerald
                        srv.status == ServerStatus.CONNECTING -> QuarrelCyan
                        srv.status == ServerStatus.ERROR -> WarmCoral
                        else -> AmberPulse
                    }
                    val srvStatusText = when {
                        !srv.enabled -> "Désactivé"
                        srv.status == ServerStatus.CONNECTED -> "Connecté"
                        srv.status == ServerStatus.CONNECTING -> "Connexion…"
                        srv.status == ServerStatus.ERROR -> "Hors ligne"
                        else -> "En attente"
                    }
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(srvColor)
                                )
                                Column(modifier = Modifier.weight(1f, fill = false)) {
                                    Text(
                                        text = srv.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = srvStatusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = srvColor
                                    )
                                }
                            }
                        },
                        onClick = { expanded = false }
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            DropdownMenuItem(
                text = { Text("Actualiser", fontWeight = FontWeight.SemiBold, color = QuarrelCyan) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = QuarrelCyan,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = {
                    expanded = false
                    onSyncNow()
                }
            )
        }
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

fun formatElapsedSince(timestamp: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val diff = (nowMillis - timestamp).coerceAtLeast(0L)
    val minuteMs = 60_000L
    val hourMs = 3_600_000L
    val dayMs = 86_400_000L
    val weekMs = 7L * dayMs
    val monthMs = 30L * dayMs
    val yearMs = 365L * dayMs
    return when {
        diff < minuteMs -> "à l'instant"
        diff < hourMs -> "${diff / minuteMs} min"
        diff < dayMs -> "${diff / hourMs} h"
        diff < weekMs -> "${diff / dayMs} j"
        diff < monthMs -> "${(diff / weekMs).coerceAtLeast(1L)} sem."
        diff < yearMs -> "${(diff / monthMs).coerceAtLeast(1L)} mois"
        diff < 2L * yearMs -> "1 an"
        else -> "${diff / yearMs} ans"
    }
}
