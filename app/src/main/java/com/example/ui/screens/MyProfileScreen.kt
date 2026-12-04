package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.crypto.KeyBackupCodec
import com.example.data.identity.CredentialManagerHelper
import com.example.data.identity.LocalIdentity
import com.example.data.local.ActivityType
import com.example.federation.DiscordClient
import com.example.notifications.NexoNotificationHelper
import com.example.ui.components.ActivityStatusPill
import com.example.ui.components.PeerAvatar
import com.example.ui.theme.CyberEmerald
import com.example.ui.theme.DiscordGreen
import com.example.ui.theme.OlivePrimaryLight
import com.example.ui.theme.SnapBlue
import com.example.ui.theme.SnapYellow
import com.example.ui.theme.SnapYellowInk
import com.example.ui.theme.WarmCoral
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

private val PROFILE_ACTIVITY_TYPES = listOf(
    ActivityType.NONE,
    ActivityType.GAMING,
    ActivityType.MUSIC,
    ActivityType.VIDEO,
    ActivityType.STREAMING,
    ActivityType.COMPETING,
    ActivityType.CHILL,
    ActivityType.WORK
)

@Composable
fun MyProfileScreen(
    identity: LocalIdentity,
    isSelfOnline: Boolean,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onUpdateDisplayName: (String) -> Unit,
    onCheckHandleAvailability: (rawHandle: String, onResult: (Result<String>) -> Unit) -> Unit,
    onUpdateHandle: (rawHandle: String, onResult: (Result<String>) -> Unit) -> Unit,
    onToggleUseHandle: (Boolean) -> Unit,
    onSaveProfilePhoto: (Bitmap) -> Unit,
    onSetActivityStatus: (type: String, detail: String) -> Unit,
    onSetRichActivityStatus: (type: String, appName: String, details: String, state: String, withTimer: Boolean) -> Unit,
    onToggleAutoDetectAudio: (Boolean) -> Unit,
    onConnectDiscordByUserId: (String) -> Unit,
    onRefreshDiscordAndAudio: () -> Unit,
    onDisconnectDiscord: () -> Unit,
    onImportNostrKey: (String) -> Unit,
    onLogoutToWelcome: () -> Unit,
    onShowFeedback: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pseudoEdit by remember(identity.displayName) { mutableStateOf(identity.displayName) }
    var handleEdit by remember(identity.handle) { mutableStateOf(identity.normalizedHandle) }
    var handleError by remember { mutableStateOf<String?>(null) }
    var handleAvailableNotice by remember { mutableStateOf<String?>(null) }
    var isCheckingHandle by remember { mutableStateOf(false) }
    var showNsec by remember { mutableStateOf(false) }
    var showImportNsecDialog by remember { mutableStateOf(false) }
    var showDiscordDialog by remember { mutableStateOf(false) }
    var selectedActivityType by remember(identity.activityType) { mutableStateOf(identity.activityType) }
    var activityAppEdit by remember(identity.activityDetail) { mutableStateOf(identity.activityParts.appName) }
    var activityDetailEdit by remember(identity.activityDetail) { mutableStateOf(identity.activityParts.details) }
    var activityStateEdit by remember(identity.activityDetail) { mutableStateOf(identity.activityParts.state) }
    var activityWithTimer by remember(identity.activityDetail) {
        mutableStateOf(identity.activityParts.startedAt > 0L || identity.activityType == ActivityType.NONE)
    }
    var hasNotifPermission by remember {
        mutableStateOf(NexoNotificationHelper.hasNotificationPermission(context))
    }

    LaunchedEffect(handleEdit, identity.normalizedHandle, identity.useHandle) {
        handleError = null
        handleAvailableNotice = null
        val trimmed = handleEdit.trim().removePrefix("@")
        if (!identity.useHandle || trimmed.isBlank() || trimmed.equals(identity.normalizedHandle, ignoreCase = true)) {
            return@LaunchedEffect
        }
        delay(450L)
        isCheckingHandle = true
        onCheckHandleAvailability(trimmed) { res ->
            isCheckingHandle = false
            res.onSuccess { norm ->
                handleError = null
                handleAvailableNotice = "Nom d'utilisateur « $norm » disponible"
            }.onFailure { err ->
                handleAvailableNotice = null
                handleError = err.message ?: "Ce nom d'utilisateur est déjà pris."
            }
        }
    }

    val mediaNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = granted || NexoNotificationHelper.hasNotificationPermission(context)
        if (granted) {
            onToggleAutoDetectAudio(true)
            onRefreshDiscordAndAudio()
            onShowFeedback("Accès notifications autorisé • Détection audio activée")
        } else {
            onShowFeedback("Permission notification refusée. Tu peux l’activer dans les réglages Android.")
        }
    }

    val avatarGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()
                }
                if (bmp != null) {
                    onSaveProfilePhoto(bmp)
                } else {
                    onShowFeedback("Impossible de lire cette image.")
                }
            }
        }
    }

    val avatarCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null) onSaveProfilePhoto(bmp)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) avatarCameraLauncher.launch(null)
        else onShowFeedback("Permission caméra requise pour prendre un selfie.")
    }

    val downloadKeyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val content = KeyBackupCodec.formatBackupContent(
                    displayName = identity.displayName,
                    nostrNsec = identity.nostrNsec,
                    nostrNpub = identity.nostrNpub,
                    handle = identity.normalizedHandle
                )
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(StandardCharsets.UTF_8))
                }
            }.onSuccess {
                onShowFeedback("Fichier de clé téléchargé !")
            }.onFailure {
                onShowFeedback("Échec de l’enregistrement du fichier.")
            }
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .statusBarsPadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "profile_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("profile_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Retour"
                            )
                        }
                        Text(
                            text = stringResource(R.string.profile_title),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .minimumInteractiveComponentSize()
                            .testTag("profile_open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "Paramètres",
                            tint = SnapYellow,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (identity.showStreaksAndScore) {
                item(key = "nexoscore_card") {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Bolt,
                                    contentDescription = null,
                                    tint = SnapYellow,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Score Quarrel",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = SnapYellow.copy(alpha = 0.18f),
                                modifier = Modifier.testTag("profile_snapscore_badge")
                            ) {
                                Text(
                                    text = "${identity.snapScore}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = SnapYellow,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            item(key = "identity_card") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                PeerAvatar(
                                    name = identity.displayName,
                                    peerId = identity.peerId,
                                    avatarPath = identity.avatarPath,
                                    isOnline = isSelfOnline,
                                    presenceStatus = if (!isSelfOnline) "offline" else if (identity.discordUserId.isNotBlank()) identity.discordStatus else "online",
                                    size = 58.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = identity.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (identity.normalizedHandle.isNotBlank()) {
                                            "Nom d'utilisateur : ${identity.normalizedHandle}"
                                        } else {
                                            "Profil discret (QR code ou lien)"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (identity.normalizedHandle.isNotBlank()) {
                                            OlivePrimaryLight
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                            TextButton(onClick = { showImportNsecDialog = true }) {
                                Text("Restaurer", color = SnapBlue)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    avatarGalleryLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("profile_pp_gallery_button"),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = SnapBlue
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Galerie", color = SnapBlue)
                            }
                            Button(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CAMERA
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) avatarCameraLauncher.launch(null)
                                    else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("profile_pp_camera_button"),
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SnapYellow,
                                    contentColor = SnapYellowInk
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CameraAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Selfie", fontWeight = FontWeight.Bold)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = pseudoEdit,
                                onValueChange = { if (it.length <= 28) pseudoEdit = it },
                                label = { Text("Mon pseudo") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(16.dp)
                            )
                            IconButton(
                                onClick = { onUpdateDisplayName(pseudoEdit) },
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(SnapYellow)
                                    .minimumInteractiveComponentSize()
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = "Enregistrer le pseudo",
                                    tint = SnapYellowInk,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "Nom d'utilisateur",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (identity.useHandle) {
                                        "Activé • Tes amis peuvent te trouver automatiquement par nom d'utilisateur"
                                    } else {
                                        "Désactivé • Ajout uniquement par QR code ou lien"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = identity.useHandle,
                                onCheckedChange = onToggleUseHandle,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = SnapYellow,
                                    checkedThumbColor = SnapYellowInk
                                ),
                                modifier = Modifier.testTag("profile_use_handle_switch")
                            )
                        }

                        if (identity.useHandle) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = handleEdit,
                                    onValueChange = {
                                        if (it.length <= 25) {
                                            handleEdit = it.removePrefix("@")
                                            handleError = null
                                            handleAvailableNotice = null
                                        }
                                    },
                                    label = { Text("Mon nom d'utilisateur") },
                                    placeholder = { Text("camille.b") },
                                    singleLine = true,
                                    isError = handleError != null,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("profile_handle_input"),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                IconButton(
                                    enabled = !isCheckingHandle && handleEdit.isNotBlank(),
                                    onClick = {
                                        isCheckingHandle = true
                                        handleError = null
                                        handleAvailableNotice = null
                                        onUpdateHandle(handleEdit) { res ->
                                            isCheckingHandle = false
                                            res.onSuccess { norm ->
                                                handleEdit = norm
                                                handleError = null
                                                handleAvailableNotice = "Nom d'utilisateur « $norm » enregistré !"
                                            }.onFailure { err ->
                                                handleAvailableNotice = null
                                                handleError = err.message ?: "Ce nom d'utilisateur est déjà pris."
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(SnapYellow)
                                        .minimumInteractiveComponentSize()
                                        .testTag("profile_save_handle_button")
                                ) {
                                    if (isCheckingHandle) {
                                        CircularProgressIndicator(
                                            color = SnapYellowInk,
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.Edit,
                                            contentDescription = "Vérifier et enregistrer le nom d'utilisateur",
                                            tint = SnapYellowInk,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }

                            if (handleError != null) {
                                Text(
                                    text = handleError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WarmCoral,
                                    modifier = Modifier.testTag("profile_handle_error_text")
                                )
                            } else if (handleAvailableNotice != null) {
                                Text(
                                    text = handleAvailableNotice!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CyberEmerald,
                                    modifier = Modifier.testTag("profile_handle_available_text")
                                )
                            }

                            if (identity.normalizedHandle.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Mon nom d'utilisateur à partager",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                text = identity.normalizedHandle,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = OlivePrimaryLight
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                copyProfileText(context, "Nom d'utilisateur Quarrel", identity.normalizedHandle)
                                                onShowFeedback("Nom d'utilisateur ${identity.normalizedHandle} copié !")
                                            },
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.ContentCopy,
                                                contentDescription = "Copier mon nom d'utilisateur",
                                                tint = OlivePrimaryLight,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Mon code ami",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = identity.nostrNpub,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CyberEmerald,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        copyProfileText(context, "Code ami Quarrel", identity.nostrNpub)
                                        onShowFeedback("Code ami copié !")
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Copier code ami",
                                        tint = CyberEmerald,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (showNsec) identity.nostrNsec else "Code secret : ••••••••••••",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row {
                                IconButton(
                                    onClick = { showNsec = !showNsec },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = if (showNsec) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = "Afficher ou masquer clé secrète",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        copyProfileText(context, "Clé secrète Quarrel", identity.nostrNsec)
                                        onShowFeedback("Clé secrète copiée")
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = "Copier clé secrète",
                                        tint = SnapBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = CredentialManagerHelper.savePasswordCredential(
                                        context = context,
                                        username = identity.displayHandle.ifBlank { identity.displayName },
                                        privateKeySecret = identity.nostrNsec
                                    )
                                    res.onSuccess {
                                        onShowFeedback("Clé enregistrée dans le gestionnaire de mots de passe")
                                    }.onFailure { err ->
                                        onShowFeedback(err.message ?: "Impossible d'enregistrer dans le gestionnaire")
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("profile_save_password_manager_button"),
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Password,
                                contentDescription = null,
                                tint = SnapYellow,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Enregistrer dans le gestionnaire de mots de passe", color = SnapYellow)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    downloadKeyLauncher.launch(
                                        KeyBackupCodec.buildBackupFileName(identity.displayName)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("profile_download_key_button"),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = SnapBlue
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Télécharger clé", color = SnapBlue)
                            }

                            OutlinedButton(
                                onClick = onLogoutToWelcome,
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("profile_logout_button"),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, WarmCoral.copy(alpha = 0.6f))
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Logout,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = WarmCoral
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Déconnexion", color = WarmCoral)
                            }
                        }
                    }
                }
            }

            item(key = "activity_discord_card") {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Statut d’activité (Kizzy) & Discord",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (identity.activityType.isNotBlank()) {
                                ActivityStatusPill(
                                    activityType = identity.activityType,
                                    activityDetail = identity.activityDetail
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PROFILE_ACTIVITY_TYPES.forEach { type ->
                                val selected = selectedActivityType == type
                                val emoji = ActivityType.emoji(type)
                                val chipLabel = if (emoji.isNotBlank()) "$emoji ${ActivityType.label(type)}"
                                else ActivityType.label(type)
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        selectedActivityType = type
                                        if (type == ActivityType.NONE) {
                                            activityAppEdit = ""
                                            activityDetailEdit = ""
                                            activityStateEdit = ""
                                            onSetActivityStatus(ActivityType.NONE, "")
                                        }
                                    },
                                    label = { Text(chipLabel) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = SnapBlue.copy(alpha = 0.2f),
                                        selectedLabelColor = SnapBlue
                                    ),
                                    modifier = Modifier.testTag("activity_chip_${type.ifBlank { "none" }}")
                                )
                            }
                        }

                        if (selectedActivityType != ActivityType.NONE) {
                            OutlinedTextField(
                                value = activityAppEdit,
                                onValueChange = { if (it.length <= 40) activityAppEdit = it },
                                label = { Text("Application / Jeu (ex : Spotify, Minecraft…)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("activity_app_input"),
                                shape = RoundedCornerShape(14.dp)
                            )

                            OutlinedTextField(
                                value = activityDetailEdit,
                                onValueChange = { if (it.length <= 64) activityDetailEdit = it },
                                label = { Text("Titre / Activité (détails)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("activity_detail_input"),
                                shape = RoundedCornerShape(14.dp)
                            )

                            OutlinedTextField(
                                value = activityStateEdit,
                                onValueChange = { if (it.length <= 56) activityStateEdit = it },
                                label = { Text("Artiste, mode ou état (optionnel)") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("activity_state_input"),
                                shape = RoundedCornerShape(14.dp)
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Chrono en direct (timestamps)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "Affiche le temps écoulé comme Kizzy / Discord",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = activityWithTimer,
                                    onCheckedChange = { activityWithTimer = it },
                                    colors = SwitchDefaults.colors(
                                        checkedTrackColor = SnapBlue,
                                        checkedThumbColor = SnapYellowInk
                                    )
                                )
                            }

                            val mediaPresets = when (selectedActivityType) {
                                ActivityType.MUSIC -> listOf("Spotify", "Apple Music", "Deezer", "YouTube Music")
                                ActivityType.VIDEO -> listOf("YouTube", "Netflix", "Twitch", "Crunchyroll")
                                ActivityType.GAMING -> listOf("Minecraft", "Valorant", "Fortnite", "GTA V")
                                ActivityType.STREAMING -> listOf("Twitch", "YouTube Live", "Kick")
                                ActivityType.COMPETING -> listOf("Tournoi", "Classé", "Clash")
                                else -> emptyList()
                            }
                            if (mediaPresets.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    mediaPresets.forEach { preset ->
                                        FilterChip(
                                            selected = activityAppEdit.equals(preset, ignoreCase = true),
                                            onClick = {
                                                activityAppEdit = preset
                                                onSetRichActivityStatus(
                                                    selectedActivityType,
                                                    preset,
                                                    activityDetailEdit,
                                                    activityStateEdit,
                                                    activityWithTimer
                                                )
                                            },
                                            label = { Text(preset, style = MaterialTheme.typography.labelSmall) }
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    onSetRichActivityStatus(
                                        selectedActivityType,
                                        activityAppEdit,
                                        activityDetailEdit,
                                        activityStateEdit,
                                        activityWithTimer
                                    )
                                },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SnapYellow,
                                    contentColor = SnapYellowInk
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .minimumInteractiveComponentSize()
                                    .testTag("save_activity_button")
                            ) {
                                Text("Appliquer le statut d’activité", fontWeight = FontWeight.Bold)
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.MusicNote,
                                        contentDescription = null,
                                        tint = DiscordGreen,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "Détection auto média & jeux",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Met à jour ton statut et te met en ligne pendant la lecture",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Switch(
                                    checked = identity.autoDetectAudioActivity,
                                    onCheckedChange = onToggleAutoDetectAudio,
                                    colors = SwitchDefaults.colors(
                                        checkedTrackColor = DiscordGreen,
                                        checkedThumbColor = SnapYellowInk
                                    ),
                                    modifier = Modifier.testTag("profile_auto_audio_switch")
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF5865F2).copy(alpha = 0.14f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.SportsEsports,
                                            contentDescription = null,
                                            tint = Color(0xFF7983F5),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column {
                                            Text(
                                                text = if (identity.discordUserId.isNotBlank()) {
                                                    "Discord : @${identity.discordUsername.ifBlank { identity.discordUserId }}"
                                                } else {
                                                    "Connecter Discord"
                                                },
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = if (identity.discordUserId.isNotBlank()) {
                                                    "Synchronisation d’activité & pastille active"
                                                } else {
                                                    "Affiche ton jeu, musique ou statut Discord sur Quarrel"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }

                                    if (identity.discordUserId.isNotBlank()) {
                                        IconButton(
                                            onClick = onRefreshDiscordAndAudio,
                                            modifier = Modifier.minimumInteractiveComponentSize()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Refresh,
                                                contentDescription = "Synchroniser Discord",
                                                tint = Color(0xFF7983F5)
                                            )
                                        }
                                    }
                                }

                                if (identity.discordUserId.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = onDisconnectDiscord,
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, WarmCoral.copy(alpha = 0.5f))
                                    ) {
                                        Text("Déconnecter Discord", color = WarmCoral)
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        val authUrl = DiscordClient.buildAuthorizeUrl()
                                        if (authUrl != null) {
                                            Button(
                                                onClick = {
                                                    runCatching {
                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                                                    }
                                                },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("profile_discord_oauth_button"),
                                                shape = RoundedCornerShape(50),
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5865F2))
                                            ) {
                                                Text("Se connecter avec Discord", color = Color.White, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        OutlinedButton(
                                            onClick = { showDiscordDialog = true },
                                            modifier = Modifier
                                                .weight(1f)
                                                .minimumInteractiveComponentSize()
                                                .testTag("profile_discord_connect_button"),
                                            shape = RoundedCornerShape(50),
                                            border = BorderStroke(1.dp, Color(0xFF5865F2))
                                        ) {
                                            Text(
                                                text = if (authUrl != null) "Via ID Discord" else "Se connecter avec Discord",
                                                color = Color(0xFF9AA3FF)
                                            )
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Notifications,
                                                    contentDescription = null,
                                                    tint = SnapYellow,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Text(
                                                    text = "Accès notifications & titre du média",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            Text(
                                                text = "Active les notifications pour détecter la musique en cours, ou relie Discord.",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            OutlinedButton(
                                                onClick = {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotifPermission) {
                                                        mediaNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                    } else if (!hasNotifPermission) {
                                                        runCatching {
                                                            context.startActivity(
                                                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                                                }
                                                            )
                                                        }
                                                    } else {
                                                        onToggleAutoDetectAudio(true)
                                                        onRefreshDiscordAndAudio()
                                                        onShowFeedback("Détection audio & notifications synchronisées")
                                                    }
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("profile_notification_access_button"),
                                                shape = RoundedCornerShape(50),
                                                border = BorderStroke(1.dp, SnapYellow.copy(alpha = 0.7f))
                                            ) {
                                                Text(
                                                    text = if (hasNotifPermission) {
                                                        "Notifications OK • Synchroniser la lecture"
                                                    } else {
                                                        "Autoriser l’accès notifications"
                                                    },
                                                    color = SnapYellow,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImportNsecDialog) {
        var nsecInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportNsecDialog = false },
            title = { Text("Restaurer un compte") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Colle ton code secret pour retrouver un autre compte.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = nsecInput,
                        onValueChange = { nsecInput = it },
                        label = { Text("Code secret") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onImportNostrKey(nsecInput)
                        showImportNsecDialog = false
                    },
                    enabled = nsecInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = SnapYellow, contentColor = SnapYellowInk)
                ) {
                    Text("Restaurer", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportNsecDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }

    if (showDiscordDialog) {
        var discordIdInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDiscordDialog = false },
            title = { Text("Relier Discord") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Entre ton identifiant Discord (17-20 chiffres) pour synchroniser ton statut en direct.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = discordIdInput,
                        onValueChange = { discordIdInput = it.filter { ch -> ch.isDigit() }.take(22) },
                        label = { Text("ID utilisateur Discord") },
                        placeholder = { Text("Ex : 123456789012345678") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("discord_id_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onConnectDiscordByUserId(discordIdInput)
                        showDiscordDialog = false
                    },
                    enabled = discordIdInput.length >= 15,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5865F2))
                ) {
                    Text("Connecter", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscordDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }
}

private fun copyProfileText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
