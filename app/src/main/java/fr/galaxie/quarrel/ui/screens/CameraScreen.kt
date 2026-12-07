package fr.galaxie.quarrel.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import fr.galaxie.quarrel.R
import fr.galaxie.quarrel.camera.ExternalLensPackItem
import fr.galaxie.quarrel.camera.FilterService
import fr.galaxie.quarrel.camera.PhotoFilter
import fr.galaxie.quarrel.camera.PhotoProcessor
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.components.StreakBadge
import fr.galaxie.quarrel.ui.components.effectiveStreakCount
import fr.galaxie.quarrel.ui.components.isStreakExpiringSoon
import fr.galaxie.quarrel.ui.theme.AmberPulse
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CameraScreen(
    peers: List<PeerEntity>,
    enableExternalFilters: Boolean,
    myLatitude: Double?,
    myLongitude: Double?,
    onPublishToFeed: (
        bitmap: Bitmap,
        filter: PhotoFilter,
        caption: String,
        includeTimeStamp: Boolean,
        weatherBadgeText: String?,
        lensStickerBitmap: Bitmap?,
        targetAudiencePeerIds: List<String>
    ) -> Unit,
    onSendToPeerChat: (
        peerId: String,
        bitmap: Bitmap,
        filter: PhotoFilter,
        caption: String,
        includeTimeStamp: Boolean,
        weatherBadgeText: String?,
        lensStickerBitmap: Bitmap?
    ) -> Unit,
    isActive: Boolean = true,
    targetAudiencePeer: PeerEntity? = null,
    onClearTargetAudience: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    var selectedFilter by remember { mutableStateOf(PhotoFilter.ORIGINAL) }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var captionText by remember { mutableStateOf("") }
    var includeTimeSticker by remember { mutableStateOf(true) }
    var includeWeatherSticker by remember { mutableStateOf(false) }
    var liveWeatherText by remember { mutableStateOf<String?>(null) }
    var isWeatherLoading by remember { mutableStateOf(false) }
    var weatherRetryTick by remember { mutableIntStateOf(0) }
    var selectedLensItem by remember { mutableStateOf<ExternalLensPackItem?>(null) }
    var loadedLensBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashEnabled by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraRetryTick by remember { mutableIntStateOf(0) }
    var showPeerPicker by remember { mutableStateOf(false) }
    var showAudienceDialog by remember { mutableStateOf(false) }
    var selectedAudiencePeerIds by remember {
        mutableStateOf(setOfNotNull(targetAudiencePeer?.peerId))
    }

    LaunchedEffect(targetAudiencePeer?.peerId) {
        selectedAudiencePeerIds = if (targetAudiencePeer != null) {
            setOf(targetAudiencePeer.peerId)
        } else {
            emptySet()
        }
    }

    val selectedAudiencePeers = remember(peers, selectedAudiencePeerIds) {
        peers.filter { it.peerId in selectedAudiencePeerIds }
    }

    LaunchedEffect(isActive) {
        if (isActive && cameraError != null) {
            cameraError = null
        }
    }

    LaunchedEffect(enableExternalFilters, capturedBitmap != null, myLatitude, myLongitude, weatherRetryTick) {
        if (enableExternalFilters) {
            if (liveWeatherText == null) {
                isWeatherLoading = true
                var targetLat = myLatitude
                var targetLon = myLongitude
                if (targetLat == null || targetLon == null) {
                    val hasPerm = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_FINE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasPerm) {
                        val lm = context.getSystemService(android.content.Context.LOCATION_SERVICE) as? android.location.LocationManager
                        val loc = listOf(
                            android.location.LocationManager.NETWORK_PROVIDER,
                            android.location.LocationManager.GPS_PROVIDER,
                            android.location.LocationManager.PASSIVE_PROVIDER
                        ).firstNotNullOfOrNull { p -> runCatching { lm?.getLastKnownLocation(p) }.getOrNull() }
                        if (loc != null) {
                            targetLat = loc.latitude
                            targetLon = loc.longitude
                        }
                    }
                }
                liveWeatherText = FilterService.fetchLiveWeatherSticker(targetLat, targetLon)
                isWeatherLoading = false
            }
        } else {
            includeWeatherSticker = false
            selectedLensItem = null
            loadedLensBitmap = null
        }
    }

    LaunchedEffect(selectedLensItem, enableExternalFilters) {
        val item = selectedLensItem
        loadedLensBitmap = if (enableExternalFilters && item != null) {
            FilterService.fetchLensStickerBitmap(item)
        } else {
            null
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)?.let { raw ->
                            PhotoProcessor.rotateAndScaleBitmap(raw, 0f, false, 1080)
                        }
                    }
                }
                if (bmp != null) {
                    capturedBitmap = bmp
                }
            }
        }
    }

    if (capturedBitmap != null) {
        val effectiveWeather = if (enableExternalFilters && includeWeatherSticker) liveWeatherText else null
        val effectiveSticker = if (enableExternalFilters) loadedLensBitmap else null

        PhotoEditorView(
            bitmap = capturedBitmap!!,
            selectedFilter = selectedFilter,
            onFilterSelected = { selectedFilter = it },
            caption = captionText,
            onCaptionChange = { if (it.length <= 240) captionText = it },
            includeTimeSticker = includeTimeSticker,
            onToggleTimeSticker = { includeTimeSticker = !includeTimeSticker },
            enableExternalFilters = enableExternalFilters,
            weatherText = liveWeatherText,
            isWeatherLoading = isWeatherLoading,
            includeWeatherSticker = includeWeatherSticker,
            onToggleWeatherSticker = {
                if (liveWeatherText != null) {
                    includeWeatherSticker = !includeWeatherSticker
                } else if (!isWeatherLoading) {
                    includeWeatherSticker = true
                    weatherRetryTick++
                }
            },
            selectedLensItem = selectedLensItem,
            loadedLensBitmap = effectiveSticker,
            onSelectLensItem = { item ->
                selectedLensItem = if (selectedLensItem?.id == item.id) null else item
            },
            canSendToPeer = peers.isNotEmpty(),
            selectedAudiencePeers = selectedAudiencePeers,
            onOpenAudiencePicker = { showAudienceDialog = true },
            onClearTargetAudience = {
                selectedAudiencePeerIds = emptySet()
                onClearTargetAudience()
            },
            onDiscard = {
                capturedBitmap = null
                captionText = ""
                selectedLensItem = null
                loadedLensBitmap = null
            },
            onPublishToFeed = {
                val bmp = capturedBitmap ?: return@PhotoEditorView
                val targetIds = selectedAudiencePeers.map { it.peerId }
                onPublishToFeed(
                    bmp,
                    selectedFilter,
                    captionText,
                    includeTimeSticker,
                    effectiveWeather,
                    effectiveSticker,
                    targetIds
                )
                capturedBitmap = null
                captionText = ""
                selectedLensItem = null
                loadedLensBitmap = null
                selectedAudiencePeerIds = emptySet()
            },
            onOpenPeerSend = { showPeerPicker = true },
            modifier = modifier
        )

        if (showPeerPicker) {
            AlertDialog(
                onDismissRequest = { showPeerPicker = false },
                title = { Text("Envoyer à un ami ou groupe") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Choisis à qui envoyer cette photo :",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        peers.forEach { peer ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        val bmp = capturedBitmap
                                        showPeerPicker = false
                                        if (bmp != null) {
                                            onSendToPeerChat(
                                                peer.peerId,
                                                bmp,
                                                selectedFilter,
                                                captionText,
                                                includeTimeSticker,
                                                effectiveWeather,
                                                effectiveSticker
                                            )
                                            capturedBitmap = null
                                            captionText = ""
                                            selectedLensItem = null
                                            loadedLensBitmap = null
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    PeerAvatar(
                                        name = peer.displayName,
                                        peerId = peer.peerId,
                                        size = 36.dp,
                                        isOnline = if (peer.isGroup) null else peer.isOnline,
                                        avatarPath = peer.avatarPath,
                                        isGroup = peer.isGroup
                                    )
                                    Text(
                                        text = peer.displayName,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showPeerPicker = false }) {
                        Text("Annuler")
                    }
                }
            )
        }
                if (showAudienceDialog && peers.isNotEmpty()) {
                    AudiencePickerDialog(
                        peers = peers,
                        selectedIds = selectedAudiencePeerIds,
                        onDismiss = { showAudienceDialog = false },
                        onConfirm = { nextIds ->
                            selectedAudiencePeerIds = nextIds
                            if (nextIds.isEmpty()) onClearTargetAudience()
                            showAudienceDialog = false
                        }
                    )
                }
                return
            }

            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                if (hasCameraPermission && cameraError == null) {
                    if (isActive) {
                        CameraLivePreview(
                            lensFacing = lensFacing,
                            flashEnabled = flashEnabled,
                            retryTick = cameraRetryTick,
                            selectedFilter = selectedFilter,
                            onSelectFilter = { selectedFilter = it },
                            onFlipCamera = {
                                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                    CameraSelector.LENS_FACING_FRONT
                                } else {
                                    CameraSelector.LENS_FACING_BACK
                                }
                            },
                            onToggleFlash = { flashEnabled = !flashEnabled },
                            onPickFromGallery = {
                                galleryLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            onPhotoCaptured = { bmp ->
                                capturedBitmap = bmp
                            },
                            onCameraError = { err ->
                                cameraError = err
                            },
                            canPickAudience = peers.isNotEmpty(),
                            selectedAudiencePeers = selectedAudiencePeers,
                            onOpenAudiencePicker = { showAudienceDialog = true },
                            onClearTargetAudience = {
                                selectedAudiencePeerIds = emptySet()
                                onClearTargetAudience()
                            }
                        )
                    }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(SnapYellow.copy(alpha = 0.16f))
                        .border(2.dp, SnapYellow, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = null,
                        tint = SnapYellow,
                        modifier = Modifier.size(38.dp)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = if (cameraError != null) "Caméra indisponible" else "Caméra",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = cameraError ?: stringResource(R.string.camera_permission_rationale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(22.dp))
                if (cameraError == null) {
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("grant_camera_button"),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SnapYellow,
                            contentColor = SnapYellowInk
                        )
                    ) {
                        Text(stringResource(R.string.grant_camera), fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                } else {
                    Button(
                        onClick = {
                            cameraError = null
                            cameraRetryTick++
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("retry_camera_button"),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SnapYellow,
                            contentColor = SnapYellowInk
                        )
                    ) {
                        Text("Réessayer la caméra", fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                OutlinedButton(
                    onClick = {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("pick_photo_fallback_button"),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Choisir une photo dans la galerie")
                }
            }
        }
        if (showAudienceDialog && peers.isNotEmpty()) {
            AudiencePickerDialog(
                peers = peers,
                selectedIds = selectedAudiencePeerIds,
                onDismiss = { showAudienceDialog = false },
                onConfirm = { nextIds ->
                    selectedAudiencePeerIds = nextIds
                    if (nextIds.isEmpty()) onClearTargetAudience()
                    showAudienceDialog = false
                }
            )
        }
    }
}

@Composable
private fun CameraLivePreview(
    lensFacing: Int,
    flashEnabled: Boolean,
    retryTick: Int,
    selectedFilter: PhotoFilter,
    onSelectFilter: (PhotoFilter) -> Unit,
    onFlipCamera: () -> Unit,
    onToggleFlash: () -> Unit,
    onPickFromGallery: () -> Unit,
    onPhotoCaptured: (Bitmap) -> Unit,
    onCameraError: (String) -> Unit,
    canPickAudience: Boolean = false,
    selectedAudiencePeers: List<PeerEntity> = emptyList(),
    onOpenAudiencePicker: () -> Unit = {},
    onClearTargetAudience: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    LaunchedEffect(flashEnabled, imageCapture) {
        imageCapture?.flashMode = if (flashEnabled) {
            ImageCapture.FLASH_MODE_ON
        } else {
            ImageCapture.FLASH_MODE_OFF
        }
    }

    DisposableEffect(previewView, lensFacing, lifecycleOwner, retryTick) {
        val pv = previewView ?: return@DisposableEffect onDispose {}
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var boundProvider: ProcessCameraProvider? = null
        var isDisposed = false

        cameraProviderFuture.addListener({
            if (isDisposed) return@addListener
            runCatching {
                val provider = cameraProviderFuture.get()
                if (isDisposed) return@addListener
                boundProvider = provider

                val requestedSelector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()
                val effectiveSelector = when {
                    provider.hasCamera(requestedSelector) -> requestedSelector
                    provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> requestedSelector
                }

                val preview = Preview.Builder().build().apply {
                    surfaceProvider = pv.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setFlashMode(
                        if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
                    )
                    .build()
                imageCapture = capture

                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, effectiveSelector, preview, capture)
            }.onFailure {
                if (!isDisposed) {
                    onCameraError("Aucun capteur caméra détecté. Tu peux importer une photo depuis ta galerie.")
                }
            }
        }, executor)

        onDispose {
            isDisposed = true
            imageCapture = null
            boundProvider?.unbindAll()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }.also { created ->
                    previewView = created
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (selectedFilter != PhotoFilter.ORIGINAL) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(selectedFilter.badgeColor.copy(alpha = 0.16f))
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectedAudiencePeers.isNotEmpty()) {
                val hasGroup = selectedAudiencePeers.any { it.isGroup }
                val audienceLabel = selectedAudiencePeers.joinToString(", ") { it.displayName }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = SnapYellow.copy(alpha = 0.92f),
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = canPickAudience, onClick = onOpenAudiencePicker)
                        .testTag("camera_target_audience_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (hasGroup) Icons.Filled.Group else Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            tint = SnapYellowInk,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = audienceLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = SnapYellowInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Partager à tous les amis",
                            tint = SnapYellowInk,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onClearTargetAudience)
                                .testTag("camera_clear_target_audience")
                        )
                    }
                }
            } else if (canPickAudience) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenAudiencePicker)
                        .testTag("camera_audience_picker_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Group,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Tous mes amis ▾",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            } else if (selectedFilter != PhotoFilter.ORIGINAL) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = selectedFilter.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(8.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(
                    onClick = onToggleFlash,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.48f))
                ) {
                    Icon(
                        imageVector = if (flashEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = "Flash",
                        tint = if (flashEnabled) SnapYellow else Color.White
                    )
                }
                IconButton(
                    onClick = onFlipCamera,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.48f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Cameraswitch,
                        contentDescription = "Retourner la caméra",
                        tint = Color.White
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                    )
                )
                .padding(bottom = 18.dp, top = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            FilterCarousel(
                selectedFilter = selectedFilter,
                onSelectFilter = onSelectFilter
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onPickFromGallery,
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoLibrary,
                        contentDescription = "Galerie",
                        tint = Color.White
                    )
                }

                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .border(
                            width = 5.dp,
                            color = if (selectedFilter == PhotoFilter.ORIGINAL) SnapYellow else selectedFilter.badgeColor,
                            shape = CircleShape
                        )
                        .padding(7.dp)
                        .clip(CircleShape)
                        .border(2.dp, Color.White.copy(alpha = 0.9f), CircleShape)
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(
                            if (selectedFilter == PhotoFilter.ORIGINAL) Color.White.copy(alpha = 0.25f)
                            else selectedFilter.badgeColor.copy(alpha = 0.6f)
                        )
                        .clickable {
                            val capture = imageCapture ?: return@clickable
                            capture.takePicture(
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        val rotation = image.imageInfo.rotationDegrees.toFloat()
                                        val raw = image.toBitmap()
                                        image.close()
                                        scope.launch {
                                            val processed = withContext(Dispatchers.Default) {
                                                PhotoProcessor.rotateAndScaleBitmap(
                                                    source = raw,
                                                    rotationDegrees = rotation,
                                                    mirrorHorizontally = lensFacing == CameraSelector.LENS_FACING_FRONT,
                                                    maxDimension = 1080
                                                )
                                            }
                                            onPhotoCaptured(processed)
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        onCameraError("Impossible de prendre la photo : ${exception.message}")
                                    }
                                }
                            )
                        }
                        .testTag("camera_shutter_button")
                )

                Spacer(modifier = Modifier.size(50.dp))
            }
        }
    }
}

@Composable
private fun PhotoEditorView(
    bitmap: Bitmap,
    selectedFilter: PhotoFilter,
    onFilterSelected: (PhotoFilter) -> Unit,
    caption: String,
    onCaptionChange: (String) -> Unit,
    includeTimeSticker: Boolean,
    onToggleTimeSticker: () -> Unit,
    enableExternalFilters: Boolean,
    weatherText: String?,
    isWeatherLoading: Boolean,
    includeWeatherSticker: Boolean,
    onToggleWeatherSticker: () -> Unit,
    selectedLensItem: ExternalLensPackItem?,
    loadedLensBitmap: Bitmap?,
    onSelectLensItem: (ExternalLensPackItem) -> Unit,
    canSendToPeer: Boolean,
    selectedAudiencePeers: List<PeerEntity> = emptyList(),
    onOpenAudiencePicker: () -> Unit = {},
    onClearTargetAudience: () -> Unit = {},
    onDiscard: () -> Unit,
    onPublishToFeed: () -> Unit,
    onOpenPeerSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currentTimeText = remember {
        SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date())
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Aperçu de la photo",
            colorFilter = if (selectedFilter == PhotoFilter.ORIGINAL) null else selectedFilter.toComposeColorFilter(),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        if (loadedLensBitmap != null) {
            Image(
                bitmap = loadedLensBitmap.asImageBitmap(),
                contentDescription = "Sticker OpenMoji",
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 68.dp, end = 22.dp)
                    .size(84.dp)
            )
        } else if (enableExternalFilters && selectedLensItem != null) {
            Text(
                text = selectedLensItem.fallbackEmoji,
                fontSize = 54.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 68.dp, end = 22.dp)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 66.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (selectedAudiencePeers.isNotEmpty()) {
                val hasGroup = selectedAudiencePeers.any { it.isGroup }
                val audienceNames = selectedAudiencePeers.joinToString(", ") { it.displayName }
                val todayDay = remember { NexoRepository.epochDayLocal(System.currentTimeMillis()) }
                val streakPeers = selectedAudiencePeers.filter {
                    effectiveStreakCount(it, todayDay) > 0 || it.lastPeerSnapDay == todayDay
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = SnapYellow.copy(alpha = 0.94f),
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = canSendToPeer, onClick = onOpenAudiencePicker)
                        .testTag("editor_target_audience_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 6.dp, end = 8.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (hasGroup) Icons.Filled.Group else Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            tint = SnapYellowInk,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Pour : $audienceNames",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = SnapYellowInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Partager à tous les amis",
                            tint = SnapYellowInk,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onClearTargetAudience)
                        )
                    }
                }
                if (streakPeers.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.62f)
                    ) {
                        Text(
                            text = "🔥 Entretient ta flamme avec ${streakPeers.joinToString(", ") { it.displayName }}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = AmberPulse,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }
            } else if (canSendToPeer) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onOpenAudiencePicker)
                        .testTag("editor_audience_picker_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Group,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Pour : Tous mes amis ▾",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }
            }
            if (includeTimeSticker) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = currentTimeText,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                }
            }
            if (enableExternalFilters && includeWeatherSticker && !weatherText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = weatherText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDiscard,
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Annuler",
                    tint = Color.White
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (enableExternalFilters) {
                    val activeWeather = includeWeatherSticker && !weatherText.isNullOrBlank()
                    val weatherChipLabel = when {
                        weatherText != null -> weatherText
                        isWeatherLoading -> "Météo…"
                        else -> "Météo ↻"
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (activeWeather) SnapYellow else Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onToggleWeatherSticker)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WbSunny,
                                contentDescription = "Météo",
                                tint = if (activeWeather) SnapYellowInk else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = weatherChipLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (activeWeather) SnapYellowInk else Color.White
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (includeTimeSticker) SnapYellow else Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable(onClick = onToggleTimeSticker)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccessTime,
                            contentDescription = "Heure",
                            tint = if (includeTimeSticker) SnapYellowInk else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (includeTimeSticker) "Heure ✓" else "Heure",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (includeTimeSticker) SnapYellowInk else Color.White
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))
                    )
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (enableExternalFilters) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(FilterService.availableLensStickers) { item ->
                        val isSel = selectedLensItem?.id == item.id
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isSel) SnapYellow else Color.Black.copy(alpha = 0.55f),
                            border = BorderStroke(
                                1.dp,
                                if (isSel) SnapYellow else Color.White.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { onSelectLensItem(item) }
                        ) {
                            Text(
                                text = "${item.fallbackEmoji} ${item.label}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) SnapYellowInk else Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            FilterCarousel(
                selectedFilter = selectedFilter,
                onSelectFilter = onFilterSelected
            )

            OutlinedTextField(
                value = caption,
                onValueChange = onCaptionChange,
                placeholder = { Text("Ajouter une légende…") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("snap_caption_input"),
                maxLines = 2,
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Black.copy(alpha = 0.6f),
                    unfocusedContainerColor = Color.Black.copy(alpha = 0.5f),
                    focusedBorderColor = SnapYellow,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (canSendToPeer) {
                    Button(
                        onClick = onOpenPeerSend,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("snap_send_chat_button"),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SnapBlue,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Chat,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("À un ami", fontWeight = FontWeight.Bold)
                    }
                }

                Button(
                    onClick = onPublishToFeed,
                    modifier = Modifier
                        .weight(1.25f)
                        .height(50.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("snap_publish_feed_button"),
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SnapYellow,
                        contentColor = SnapYellowInk
                    )
                ) {
                    val hasGroup = selectedAudiencePeers.any { it.isGroup }
                    Icon(
                        imageVector = when {
                            selectedAudiencePeers.isEmpty() -> Icons.AutoMirrored.Filled.Send
                            hasGroup -> Icons.Filled.Group
                            else -> Icons.AutoMirrored.Filled.Chat
                        },
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            selectedAudiencePeers.isEmpty() -> "Publier"
                            selectedAudiencePeers.size == 1 -> "Amis (${selectedAudiencePeers.first().displayName})"
                            else -> "Publier (${selectedAudiencePeers.size})"
                        },
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun AudiencePickerDialog(
    peers: List<PeerEntity>,
    selectedIds: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit
) {
    var draftIds by remember(selectedIds) { mutableStateOf(selectedIds) }
    val todayDay = remember { NexoRepository.epochDayLocal(System.currentTimeMillis()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Publier pour…") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Choisis un ou plusieurs chats/groupes, ou partage à tous tes amis.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (draftIds.isEmpty()) SnapYellow.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { draftIds = emptySet() }
                        .testTag("audience_option_all_friends")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Group,
                                contentDescription = null,
                                tint = if (draftIds.isEmpty()) SnapYellow else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Tous mes amis",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Checkbox(
                            checked = draftIds.isEmpty(),
                            onCheckedChange = { draftIds = emptySet() },
                            colors = CheckboxDefaults.colors(
                                checkedColor = SnapYellow,
                                checkmarkColor = SnapYellowInk
                            )
                        )
                    }
                }

                peers.forEach { peer ->
                    val checked = peer.peerId in draftIds
                    val activeStreak = effectiveStreakCount(peer, todayDay)
                    val expiringStreak = isStreakExpiringSoon(peer, todayDay)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (checked) SnapBlue.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                draftIds = if (checked) draftIds - peer.peerId else draftIds + peer.peerId
                            }
                            .testTag("audience_option_peer_${peer.peerId}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PeerAvatar(
                                name = peer.displayName,
                                peerId = peer.peerId,
                                size = 34.dp,
                                isOnline = if (peer.isGroup) null else peer.isOnline,
                                avatarPath = peer.avatarPath,
                                isGroup = peer.isGroup
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = peer.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (activeStreak > 0) {
                                        StreakBadge(
                                            streakCount = activeStreak,
                                            isExpiringSoon = expiringStreak
                                        )
                                    }
                                }
                                Text(
                                    text = if (peer.isGroup) "Groupe" else "Chat privé",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    draftIds = if (checked) draftIds - peer.peerId else draftIds + peer.peerId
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
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(draftIds) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SnapYellow,
                    contentColor = SnapYellowInk
                ),
                modifier = Modifier.testTag("audience_confirm_button")
            ) {
                Text("Valider", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annuler")
            }
        }
    )
}

@Composable
private fun FilterCarousel(
    selectedFilter: PhotoFilter,
    onSelectFilter: (PhotoFilter) -> Unit
) {
    val absorbHorizontalPagerSwipe = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = Offset(available.x, 0f)

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                return Velocity(available.x, 0f)
            }
        }
    }
    LazyRow(
        modifier = Modifier.nestedScroll(absorbHorizontalPagerSwipe),
        contentPadding = PaddingValues(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(PhotoFilter.entries) { filter ->
            val isSelected = filter == selectedFilter
            Surface(
                shape = RoundedCornerShape(50),
                color = if (isSelected) Color.White else Color.Black.copy(alpha = 0.5f),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onSelectFilter(filter) }
                    .testTag("filter_chip_${filter.id}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(filter.badgeColor)
                    )
                    Text(
                        text = filter.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) SnapYellowInk else Color.White
                    )
                }
            }
        }
    }
}
