package fr.galaxie.quarrel.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.local.ActivityType
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.ui.components.GlobePin
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.components.WorldGlobeView
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.round

private const val NEIGHBORHOOD_ZOOM = 13.2f

@Composable
fun MapGlobeScreen(
    identity: LocalIdentity,
    isSelfOnline: Boolean = true,
    peers: List<PeerEntity>,
    onUpdateMyLocation: (lat: Double?, lon: Double?, label: String) -> Unit,
    onToggleShareLocation: (Boolean) -> Unit,
    onToggleSharePreciseLocation: (Boolean) -> Unit,
    onOpenProfile: () -> Unit = {},
    onOpenPeerProfile: (PeerEntity) -> Unit,
    onOpenSettings: () -> Unit,
    onShowFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var focusLat by remember { mutableStateOf(identity.myLatitude ?: 48.8566) }
    var focusLon by remember { mutableStateOf(identity.myLongitude ?: 2.3522) }
    var focusZoom by remember { mutableFloatStateOf(4.2f) }
    var focusTrigger by remember { mutableIntStateOf(0) }
    var zoomInTrigger by remember { mutableIntStateOf(0) }
    var zoomOutTrigger by remember { mutableIntStateOf(0) }
    var selectedFriendId by remember { mutableStateOf<String?>(null) }

    fun hasCoarsePerm(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    fun hasFinePerm(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    fun resolveMyLocation(precise: Boolean = identity.sharePreciseLocation) {
        scope.launch {
            val useFine = precise && hasFinePerm()
            val loc = withContext(Dispatchers.IO) { readBestLocation(context, useFine) }
            if (loc != null) {
                val finalLat = if (useFine) loc.latitude else round(loc.latitude / 0.015) * 0.015
                val finalLon = if (useFine) loc.longitude else round(loc.longitude / 0.015) * 0.015
                val label = withContext(Dispatchers.IO) {
                    reverseLocationLabel(context, finalLat, finalLon, useFine)
                }
                onToggleShareLocation(true)
                onUpdateMyLocation(finalLat, finalLon, label)
                focusLat = finalLat
                focusLon = finalLon
                focusZoom = NEIGHBORHOOD_ZOOM
                focusTrigger++
                onShowFeedback(
                    if (useFine) "Position précise partagée : $label" else "Position approximative partagée : $label"
                )
            } else {
                onShowFeedback("Position du téléphone introuvable. Active le GPS ou le Wi‑Fi.")
            }
        }
    }

    var pendingPreciseRequest by remember { mutableStateOf(false) }
    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val fineGranted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true || hasFinePerm()
        val coarseGranted = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true || fineGranted || hasCoarsePerm()
        if (coarseGranted) {
            val wantPrecise = pendingPreciseRequest || identity.sharePreciseLocation
            if (wantPrecise && !fineGranted) {
                onToggleSharePreciseLocation(false)
                onShowFeedback("Localisation précise refusée : mode approximatif utilisé.")
            } else if (pendingPreciseRequest && fineGranted) {
                onToggleSharePreciseLocation(true)
            }
            resolveMyLocation(precise = wantPrecise && fineGranted)
        } else {
            onShowFeedback("Autorise la localisation pour afficher ta position sur la carte.")
        }
        pendingPreciseRequest = false
    }

    val friendPins = remember(peers, identity) {
        val now = System.currentTimeMillis()
        buildList {
            val myLocFresh = identity.myLocationUpdatedAt == 0L ||
                (now - identity.myLocationUpdatedAt) < NexoRepository.LOCATION_TTL_MS
            if (identity.shareLocation && myLocFresh && identity.myLatitude != null && identity.myLongitude != null) {
                add(
                    GlobePin(
                        id = identity.peerId,
                        name = identity.displayName,
                        avatarPath = identity.avatarPath,
                        lat = identity.myLatitude,
                        lon = identity.myLongitude,
                        label = identity.myLocationLabel.ifBlank { "Ma position" },
                        activityText = if (identity.shareActivityStatus) {
                            ActivityType.formatDisplay(identity.activityType, identity.activityDetail)
                        } else "",
                        isMe = true
                    )
                )
            }
            peers.filter { peer ->
                !peer.isGroup &&
                    peer.latitude != null &&
                    peer.longitude != null &&
                    (peer.locationUpdatedAt == 0L || (now - peer.locationUpdatedAt) < NexoRepository.LOCATION_TTL_MS)
            }.forEach { peer ->
                add(
                    GlobePin(
                        id = peer.peerId,
                        name = peer.displayName,
                        avatarPath = peer.avatarPath,
                        lat = peer.latitude!!,
                        lon = peer.longitude!!,
                        label = peer.locationLabel,
                        activityText = ActivityType.formatDisplay(peer.activityType, peer.activityDetail),
                        isMe = false
                    )
                )
            }
        }
    }

    val peerById = remember(peers) { peers.associateBy { it.peerId } }
    val selectedFriend = selectedFriendId?.let { peerById[it] }

    Box(modifier = modifier.fillMaxSize()) {
        WorldGlobeView(
            pins = friendPins,
            focusLat = focusLat,
            focusLon = focusLon,
            focusZoom = focusZoom,
            focusTrigger = focusTrigger,
            zoomInTrigger = zoomInTrigger,
            zoomOutTrigger = zoomOutTrigger,
            onPinClick = { pin ->
                focusLat = pin.lat
                focusLon = pin.lon
                focusZoom = NEIGHBORHOOD_ZOOM
                focusTrigger++
                selectedFriendId = if (pin.isMe) null else pin.id
            },
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PeerAvatar(
                        name = identity.displayName,
                        peerId = identity.peerId,
                        size = 40.dp,
                        isOnline = isSelfOnline,
                        presenceStatus = if (isSelfOnline) "online" else "offline",
                        avatarPath = identity.avatarPath,
                        onClick = onOpenProfile
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = null,
                                tint = SnapYellow,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Carte des amis",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = {
                            if (hasCoarsePerm() || hasFinePerm()) {
                                resolveMyLocation(identity.sharePreciseLocation)
                            } else {
                                pendingPreciseRequest = identity.sharePreciseLocation
                                locationPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                            .minimumInteractiveComponentSize()
                            .testTag("map_locate_me_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MyLocation,
                            contentDescription = "Ma position",
                            tint = SnapYellow
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f))
                            .minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "Paramètres",
                            tint = Color.White
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (identity.shareLocation) Icons.Filled.LocationOn else Icons.Filled.LocationOff,
                                contentDescription = null,
                                tint = if (identity.shareLocation) CyberEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = if (identity.shareLocation) {
                                        "Visible : ${identity.myLocationLabel.ifBlank { "Position active" }}"
                                    } else {
                                        "Position masquée"
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (identity.shareLocation) {
                                        if (identity.sharePreciseLocation) "Localisation précise (GPS)" else "Localisation approximative (ville)"
                                    } else {
                                        "Active pour partager ta position avec tes amis"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = identity.shareLocation,
                            onCheckedChange = { enabled ->
                                if (enabled && (identity.myLatitude == null || identity.myLongitude == null)) {
                                    if (hasCoarsePerm() || hasFinePerm()) {
                                        resolveMyLocation(identity.sharePreciseLocation)
                                    } else {
                                        pendingPreciseRequest = identity.sharePreciseLocation
                                        locationPermLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                } else {
                                    onToggleShareLocation(enabled)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedTrackColor = CyberEmerald,
                                checkedThumbColor = SnapYellowInk
                            ),
                            modifier = Modifier.testTag("map_ghost_mode_switch")
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val approxSelected = !identity.sharePreciseLocation
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (approxSelected) SnapYellow.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (approxSelected) BorderStroke(1.dp, SnapYellow.copy(alpha = 0.7f)) else null,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    onToggleSharePreciseLocation(false)
                                    if (identity.shareLocation && (hasCoarsePerm() || hasFinePerm())) {
                                        resolveMyLocation(precise = false)
                                    }
                                }
                                .testTag("map_approx_location_chip")
                        ) {
                            Text(
                                text = "Ville (approx.)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (approxSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (approxSelected) SnapYellow else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }

                        val preciseSelected = identity.sharePreciseLocation
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (preciseSelected) CyberEmerald.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (preciseSelected) BorderStroke(1.dp, CyberEmerald.copy(alpha = 0.8f)) else null,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    if (hasFinePerm()) {
                                        onToggleSharePreciseLocation(true)
                                        if (identity.shareLocation) {
                                            resolveMyLocation(precise = true)
                                        }
                                    } else {
                                        pendingPreciseRequest = true
                                        locationPermLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                }
                                .testTag("map_precise_location_chip")
                        ) {
                            Text(
                                text = "Précise (GPS)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (preciseSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (preciseSelected) CyberEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            // Compact vertical +/- zoom buttons in top-right right below the settings/location card
            Box(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    modifier = Modifier.align(Alignment.TopEnd)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clickable { zoomInTrigger++ }
                                .testTag("map_zoom_in_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "Zoom avant",
                                tint = SnapYellow,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        HorizontalDivider(
                            modifier = Modifier.width(24.dp),
                            color = Color.White.copy(alpha = 0.12f)
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clickable { zoomOutTrigger++ }
                                .testTag("map_zoom_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Remove,
                                contentDescription = "Zoom arrière",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (selectedFriend != null) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, CyberEmerald.copy(alpha = 0.45f)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 142.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PeerAvatar(
                            name = selectedFriend.displayName,
                            peerId = selectedFriend.peerId,
                            size = 36.dp,
                            avatarPath = selectedFriend.avatarPath,
                            isOnline = selectedFriend.isOnline
                        )
                        Column {
                            Text(
                                text = selectedFriend.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = selectedFriend.locationLabel.ifBlank { "Zone quartier" },
                                style = MaterialTheme.typography.labelSmall,
                                color = CyberEmerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = SnapYellow.copy(alpha = 0.2f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onOpenPeerProfile(selectedFriend) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Person,
                                contentDescription = "Profil",
                                tint = SnapYellow,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Profil",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = SnapYellow
                            )
                        }
                    }
                }
            }
        }

        val friendsWithLoc = remember(peers) {
            val now = System.currentTimeMillis()
            peers.filter { !it.isGroup }
                .sortedByDescending {
                    it.latitude != null &&
                        (it.locationUpdatedAt == 0L || (now - it.locationUpdatedAt) < NexoRepository.LOCATION_TTL_MS)
                }
        }
        if (friendsWithLoc.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = 72.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(friendsWithLoc, key = { it.peerId }) { friend ->
                    val hasLoc = friend.latitude != null &&
                        friend.longitude != null &&
                        (friend.locationUpdatedAt == 0L || (System.currentTimeMillis() - friend.locationUpdatedAt) < NexoRepository.LOCATION_TTL_MS)
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        border = if (selectedFriendId == friend.peerId) {
                            BorderStroke(1.5.dp, SnapYellow)
                        } else if (hasLoc) {
                            BorderStroke(1.dp, CyberEmerald.copy(alpha = 0.45f))
                        } else null,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                if (hasLoc) {
                                    focusLat = friend.latitude!!
                                    focusLon = friend.longitude!!
                                    focusZoom = NEIGHBORHOOD_ZOOM
                                    focusTrigger++
                                    selectedFriendId = friend.peerId
                                } else {
                                    onOpenPeerProfile(friend)
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PeerAvatar(
                                name = friend.displayName,
                                peerId = friend.peerId,
                                size = 34.dp,
                                avatarPath = friend.avatarPath,
                                isOnline = friend.isOnline
                            )
                            Column {
                                Text(
                                    text = friend.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = when {
                                        hasLoc && friend.locationLabel.isNotBlank() -> "📍 ${friend.locationLabel}"
                                        hasLoc -> "📍 Position partagée"
                                        else -> "Masquée"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (hasLoc) CyberEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("MissingPermission")
private suspend fun readBestLocation(context: Context, precise: Boolean): Location? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = if (precise) {
        listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
    } else {
        listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
            LocationManager.GPS_PROVIDER
        )
    }
    var best: Location? = null
    for (p in providers) {
        val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
        if (loc != null) {
            if (!precise || loc.provider == LocationManager.GPS_PROVIDER || loc.accuracy <= 60f) {
                return loc
            }
            if (best == null || loc.accuracy < best.accuracy) {
                best = loc
            }
        }
    }
    val activeProvider = providers.firstOrNull { p ->
        runCatching { lm.isProviderEnabled(p) }.getOrDefault(false)
    } ?: return best
    return withTimeoutOrNull(4000L) {
        suspendCancellableCoroutine { cont ->
            val signal = CancellationSignal()
            cont.invokeOnCancellation { signal.cancel() }
            runCatching {
                LocationManagerCompat.getCurrentLocation(
                    lm,
                    activeProvider,
                    signal,
                    ContextCompat.getMainExecutor(context)
                ) { location ->
                    if (cont.isActive) cont.resume(location ?: best)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(best)
            }
        }
    } ?: best
}

@Suppress("DEPRECATION")
private fun reverseLocationLabel(
    context: Context,
    lat: Double,
    lon: Double,
    precise: Boolean
): String {
    return runCatching {
        val geocoder = Geocoder(context, Locale.FRANCE)
        val list = geocoder.getFromLocation(lat, lon, 1)
        val addr = list?.firstOrNull()
        if (precise && addr != null) {
            val street = listOfNotNull(addr.subThoroughfare, addr.thoroughfare)
                .joinToString(" ")
                .ifBlank { addr.subLocality ?: "" }
            val city = addr.locality ?: addr.adminArea ?: ""
            listOf(street, city).filter { it.isNotBlank() }.joinToString(", ")
                .ifBlank { String.format(Locale.US, "%.5f, %.5f", lat, lon) }
        } else {
            addr?.locality ?: addr?.adminArea ?: String.format(Locale.US, "%.2f, %.2f", lat, lon)
        }
    }.getOrElse {
        if (precise) {
            String.format(Locale.US, "%.5f, %.5f", lat, lon)
        } else {
            String.format(Locale.US, "%.2f, %.2f", lat, lon)
        }
    }
}

