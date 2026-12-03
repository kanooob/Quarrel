package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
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
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.example.data.identity.LocalIdentity
import com.example.data.local.ActivityType
import com.example.data.local.PeerEntity
import com.example.ui.components.GlobePin
import com.example.ui.components.PeerAvatar
import com.example.ui.components.WorldGlobeView
import com.example.ui.theme.CyberEmerald
import com.example.ui.theme.SnapYellow
import com.example.ui.theme.SnapYellowInk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

@Composable
fun MapGlobeScreen(
    identity: LocalIdentity,
    peers: List<PeerEntity>,
    onUpdateMyLocation: (lat: Double?, lon: Double?, label: String) -> Unit,
    onToggleShareLocation: (Boolean) -> Unit,
    onOpenPeerProfile: (PeerEntity) -> Unit,
    onOpenSettings: () -> Unit,
    onShowFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var focusLat by remember { mutableStateOf(identity.myLatitude ?: 48.8566) }
    var focusLon by remember { mutableStateOf(identity.myLongitude ?: 2.3522) }

    fun resolveApproxLocation() {
        scope.launch {
            val loc = withContext(Dispatchers.IO) { readBestApproxLocation(context) }
            if (loc != null) {
                val city = withContext(Dispatchers.IO) { reverseCityLabel(context, loc.latitude, loc.longitude) }
                onToggleShareLocation(true)
                onUpdateMyLocation(loc.latitude, loc.longitude, city)
                focusLat = loc.latitude
                focusLon = loc.longitude
                onShowFeedback("Position partagée : $city")
            } else {
                onShowFeedback("Position du téléphone introuvable. Active le GPS ou le Wi‑Fi.")
            }
        }
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            resolveApproxLocation()
        } else {
            onShowFeedback("Autorise la localisation pour afficher ta position sur la carte.")
        }
    }

    val friendPins = remember(peers, identity) {
        buildList {
            if (identity.shareLocation && identity.myLatitude != null && identity.myLongitude != null) {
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
            peers.filter { !it.isGroup && it.latitude != null && it.longitude != null }.forEach { peer ->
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

    Box(modifier = modifier.fillMaxSize()) {
        WorldGlobeView(
            pins = friendPins,
            focusLat = focusLat,
            focusLon = focusLon,
            onPinClick = { pin ->
                if (!pin.isMe) {
                    peerById[pin.id]?.let(onOpenPeerProfile)
                } else {
                    focusLat = pin.lat
                    focusLon = pin.lon
                }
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
                Surface(
                    shape = RoundedCornerShape(50),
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

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = {
                            val hasPerm = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED
                            if (hasPerm) {
                                resolveApproxLocation()
                            } else {
                                locationPermLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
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
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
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
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (identity.shareLocation) {
                                    "Position automatique de ton téléphone"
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
                                val hasPerm = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasPerm) {
                                    resolveApproxLocation()
                                } else {
                                    locationPermLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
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
            }
        }

        val friendsWithLoc = remember(peers) {
            peers.filter { !it.isGroup }
                .sortedByDescending { it.latitude != null }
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
                    val hasLoc = friend.latitude != null && friend.longitude != null
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        border = if (hasLoc) BorderStroke(1.dp, CyberEmerald.copy(alpha = 0.45f)) else null,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                if (hasLoc) {
                                    focusLat = friend.latitude!!
                                    focusLon = friend.longitude!!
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
private suspend fun readBestApproxLocation(context: Context): Location? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val providers = listOf(
        LocationManager.NETWORK_PROVIDER,
        LocationManager.PASSIVE_PROVIDER,
        LocationManager.GPS_PROVIDER
    )
    for (p in providers) {
        val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull()
        if (loc != null) return loc
    }
    val activeProvider = providers.firstOrNull { p ->
        runCatching { lm.isProviderEnabled(p) }.getOrDefault(false)
    } ?: return null
    return withTimeoutOrNull(3500L) {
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
                    if (cont.isActive) cont.resume(location)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun reverseCityLabel(context: Context, lat: Double, lon: Double): String {
    return runCatching {
        val geocoder = Geocoder(context, Locale.FRANCE)
        val list = geocoder.getFromLocation(lat, lon, 1)
        val addr = list?.firstOrNull()
        addr?.locality ?: addr?.adminArea ?: String.format(Locale.US, "%.2f, %.2f", lat, lon)
    }.getOrElse {
        String.format(Locale.US, "%.2f, %.2f", lat, lon)
    }
}
