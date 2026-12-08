package fr.galaxie.quarrel.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Login
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.galaxie.quarrel.BuildConfig
import fr.galaxie.quarrel.R
import fr.galaxie.quarrel.crypto.HandleCodec
import fr.galaxie.quarrel.crypto.KeyBackupCodec
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.data.identity.CredentialManagerHelper
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.OlivePrimaryLight
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets

private enum class OnboardingStep {
    WELCOME,
    CREATE_KEY_AND_NAME,
    VERIFY_KEY,
    RECONNECT
}

@Composable
fun OnboardingScreen(
    identity: LocalIdentity,
    canCancelAddAccount: Boolean = false,
    onCancelAddAccount: () -> Unit = {},
    onShowMessage: (String) -> Unit,
    onCheckHandleAvailability: (rawHandle: String, onResult: (Result<String>) -> Unit) -> Unit,
    onSaveDraftDisplayName: (displayName: String, handle: String) -> Unit,
    onCompleteAccountCreation: (displayName: String, optionalHandle: String?, useHandle: Boolean) -> Unit,
    onReconnectWithKey: (rawKey: String, optionalDisplayName: String?, optionalHandle: String?, useHandle: Boolean, onResult: (Result<Unit>) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(OnboardingStep.WELCOME) }

    var pseudoInput by remember(identity.peerId) { mutableStateOf("") }
    var useHandle by remember(identity.peerId) { mutableStateOf(true) }
    var handleInput by remember(identity.peerId) { mutableStateOf("") }
    var handleEditedManually by remember(identity.peerId) { mutableStateOf(false) }
    var handleError by remember { mutableStateOf<String?>(null) }
    var isCheckingHandle by remember { mutableStateOf(false) }
    var hasDownloadedFile by remember(identity.nostrPrivateKeyHex) { mutableStateOf(false) }
    var hasCopiedKey by remember(identity.nostrPrivateKeyHex) { mutableStateOf(false) }
    var acceptedTerms by remember(identity.nostrPrivateKeyHex) { mutableStateOf(false) }
    var showPrivateKeyPlain by remember { mutableStateOf(true) }

    var verifyInput by remember { mutableStateOf("") }
    var verifyError by remember { mutableStateOf<String?>(null) }

    var reconnectKeyInput by remember { mutableStateOf("") }
    var reconnectPseudoInput by remember { mutableStateOf("") }
    var reconnectHandleInput by remember { mutableStateOf("") }
    var reconnectUseHandle by remember(identity.peerId) { mutableStateOf(true) }
    var reconnectError by remember { mutableStateOf<String?>(null) }
    var reconnectFromPasswordManager by remember { mutableStateOf(false) }
    var showReconnectKeyPlain by remember { mutableStateOf(false) }
    var showReconnectAdvanced by remember { mutableStateOf(false) }
    var isReconnecting by remember { mutableStateOf(false) }

    val downloadKeyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            runCatching {
                val content = KeyBackupCodec.formatBackupContent(
                    displayName = pseudoInput.ifBlank { identity.displayName },
                    nostrNsec = identity.nostrNsec,
                    nostrNpub = identity.nostrNpub,
                    handle = if (useHandle) handleInput.ifBlank { pseudoInput.ifBlank { identity.normalizedHandle } } else ""
                )
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(StandardCharsets.UTF_8))
                }
            }.onSuccess {
                hasDownloadedFile = true
                onShowMessage("Fichier de clé enregistré !")
            }.onFailure {
                onShowMessage("Impossible d'enregistrer le fichier.")
            }
        }
    }

    val importForVerifyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            }.onSuccess { text ->
                val extracted = KeyBackupCodec.extractPrivateKey(text)
                if (extracted != null) {
                    verifyInput = extracted
                    verifyError = null
                } else {
                    verifyError = "Aucune clé trouvée dans ce fichier."
                }
            }.onFailure {
                verifyError = "Impossible de lire ce fichier."
            }
        }
    }

    val importForReconnectLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            }.onSuccess { text ->
                val extracted = KeyBackupCodec.extractPrivateKey(text)
                if (extracted != null) {
                    reconnectKeyInput = extracted
                    reconnectFromPasswordManager = false
                    KeyBackupCodec.extractDisplayName(text)?.let { name ->
                        if (reconnectPseudoInput.isBlank()) reconnectPseudoInput = name
                    }
                    KeyBackupCodec.extractHandle(text)?.let { h ->
                        if (reconnectHandleInput.isBlank()) reconnectHandleInput = h
                    }
                    reconnectError = null
                    onShowMessage("Clé chargée !")
                } else {
                    reconnectError = "Ce fichier ne contient pas de clé valide."
                }
            }.onFailure {
                reconnectError = "Impossible de lire le fichier sélectionné."
            }
        }
    }

    if (step != OnboardingStep.WELCOME) {
        BackHandler {
            step = when (step) {
                OnboardingStep.VERIFY_KEY -> OnboardingStep.CREATE_KEY_AND_NAME
                OnboardingStep.CREATE_KEY_AND_NAME,
                OnboardingStep.RECONNECT -> OnboardingStep.WELCOME
                OnboardingStep.WELCOME -> OnboardingStep.WELCOME
            }
        }
    } else if (canCancelAddAccount) {
        BackHandler(onBack = onCancelAddAccount)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when (step) {
                OnboardingStep.WELCOME -> {
                    Spacer(modifier = Modifier.weight(0.6f))

                    Text(
                        text = "Quarrel",
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Messages privés et photos chiffrés — simple, rapide et pensé pour votre vie privée.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    Button(
                        onClick = { step = OnboardingStep.CREATE_KEY_AND_NAME },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("onboarding_create_account_button"),
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SnapYellow,
                            contentColor = SnapYellowInk
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PersonAdd,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Créer un compte",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            reconnectError = null
                            step = OnboardingStep.RECONNECT
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("onboarding_reconnect_button"),
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Login,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Se reconnecter",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (canCancelAddAccount) {
                        TextButton(
                            onClick = onCancelAddAccount,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("onboarding_cancel_add_account_button")
                        ) {
                            Text(
                                text = "Revenir à mon compte",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = SnapBlue
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                }

                OnboardingStep.CREATE_KEY_AND_NAME -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { step = OnboardingStep.WELCOME },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Retour"
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Nouveau compte (1/2)",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Card(
                        shape = RoundedCornerShape(6.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = if (useHandle) "Choisis ton pseudo & ton nom d'utilisateur" else "Choisis ton pseudo",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            OutlinedTextField(
                                value = pseudoInput,
                                onValueChange = { next ->
                                    if (next.length <= 28) {
                                        pseudoInput = next
                                        handleError = null
                                        if (!handleEditedManually) {
                                            handleInput = HandleCodec.normalizeHandle(next)
                                        }
                                    }
                                },
                                placeholder = { Text("Ex : Alex, Camille…") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_pseudo_input"),
                                shape = RoundedCornerShape(6.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = SnapYellow
                                )
                            )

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
                                        text = "Permet à tes amis de te trouver par nom d'utilisateur",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = useHandle,
                                    onCheckedChange = { checked ->
                                        useHandle = checked
                                        handleError = null
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedTrackColor = SnapYellow,
                                        checkedThumbColor = SnapYellowInk
                                    ),
                                    modifier = Modifier.testTag("onboarding_use_handle_switch")
                                )
                            }

                            if (useHandle) {
                                OutlinedTextField(
                                    value = handleInput,
                                    onValueChange = { next ->
                                        handleEditedManually = true
                                        handleError = null
                                        if (next.length <= 25) {
                                            handleInput = next.removePrefix("@")
                                        }
                                    },
                                    placeholder = { Text("camille.b (nom d'utilisateur unique)") },
                                    singleLine = true,
                                    isError = handleError != null,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("onboarding_handle_input"),
                                    shape = RoundedCornerShape(6.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = SnapYellow
                                    )
                                )
                                if (handleError != null) {
                                    Text(
                                        text = handleError!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = WarmCoral
                                    )
                                } else {
                                    val previewHandle = HandleCodec.normalizeHandle(
                                        handleInput.ifBlank { pseudoInput }
                                    )
                                    if (previewHandle.isNotBlank()) {
                                        Text(
                                            text = "Une seule personne peut posséder « $previewHandle »",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = OlivePrimaryLight
                                        )
                                    }
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = SnapBlue.copy(alpha = 0.12f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Profil discret — ajoute tes amis par QR code ou lien d’invitation.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = SnapBlue,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                    )
                                }
                            }
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(6.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Filled.Key,
                                        contentDescription = null,
                                        tint = SnapYellow,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Code secret de sauvegarde",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                IconButton(
                                    onClick = { showPrivateKeyPlain = !showPrivateKeyPlain },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = if (showPrivateKeyPlain) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = "Afficher ou masquer"
                                    )
                                }
                            }

                            Text(
                                text = "Enregistre ou copie ce code : il te sera demandé juste après et sert à retrouver ton compte.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = if (showPrivateKeyPlain) identity.nostrNsec else "••••••••••••••••••••••••••••••••••••",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = CyberEmerald,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(ClipData.newPlainText("Code secret Quarrel", identity.nostrNsec))
                                            hasCopiedKey = true
                                            onShowMessage("Code copié !")
                                        },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.ContentCopy,
                                            contentDescription = "Copier la clé",
                                            tint = SnapBlue
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = {
                                    downloadKeyLauncher.launch(
                                        KeyBackupCodec.buildBackupFileName(pseudoInput.ifBlank { identity.displayName })
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .minimumInteractiveComponentSize()
                                    .testTag("onboarding_download_key_button"),
                                shape = RoundedCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SnapBlue,
                                    contentColor = SnapYellowInk
                                )
                            ) {
                                Icon(
                                    imageVector = if (hasDownloadedFile) Icons.Filled.CheckCircle else Icons.Filled.Download,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (hasDownloadedFile) "Fichier téléchargé ✓" else "Télécharger ma clé (.txt)",
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { acceptedTerms = !acceptedTerms }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = acceptedTerms,
                                    onCheckedChange = { checked -> acceptedTerms = checked },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = SnapYellow,
                                        checkmarkColor = SnapYellowInk
                                    ),
                                    modifier = Modifier.testTag("onboarding_disclaimer_checkbox")
                                )
                                Text(
                                    text = "J’ai sauvegardé ma clé et j’accepte les conditions : Quarrel n’est pas responsable en cas de perte de mes données ou de ma clé privée.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            if (!useHandle) {
                                onSaveDraftDisplayName(pseudoInput, "")
                                verifyInput = ""
                                verifyError = null
                                step = OnboardingStep.VERIFY_KEY
                            } else {
                                val candidate = handleInput.ifBlank { pseudoInput }
                                isCheckingHandle = true
                                handleError = null
                                onCheckHandleAvailability(candidate) { res ->
                                    isCheckingHandle = false
                                    res.onSuccess { uniqueNorm ->
                                        handleInput = uniqueNorm
                                        onSaveDraftDisplayName(pseudoInput, uniqueNorm)
                                        verifyInput = ""
                                        verifyError = null
                                        step = OnboardingStep.VERIFY_KEY
                                    }.onFailure { err ->
                                        handleError = err.message ?: "Ce nom d'utilisateur est déjà pris par une autre personne."
                                    }
                                }
                            }
                        },
                        enabled = pseudoInput.isNotBlank() && acceptedTerms && !isCheckingHandle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("onboarding_continue_verify_button"),
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SnapYellow,
                            contentColor = SnapYellowInk
                        )
                    ) {
                        if (isCheckingHandle) {
                            CircularProgressIndicator(
                                color = SnapYellowInk,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = "Suivant",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                OnboardingStep.VERIFY_KEY -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { step = OnboardingStep.CREATE_KEY_AND_NAME },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Retour"
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Confirmation (2/2)",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }

                    Card(
                        shape = RoundedCornerShape(6.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Vérifie ton code secret",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Sélectionne le fichier enregistré ou colle ton code secret. Il sera aussi proposé à ton gestionnaire de mots de passe.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            OutlinedButton(
                                onClick = { importForVerifyLauncher.launch(arrayOf("text/plain", "*/*")) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .minimumInteractiveComponentSize()
                                    .testTag("onboarding_verify_import_file_button"),
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, SnapBlue)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FileOpen,
                                    contentDescription = null,
                                    tint = SnapBlue
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Choisir mon fichier de secours", color = SnapBlue)
                            }

                            OutlinedTextField(
                                value = verifyInput,
                                onValueChange = {
                                    verifyInput = it
                                    verifyError = null
                                },
                                placeholder = { Text("Ou colle ton code secret") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_verify_key_input"),
                                shape = RoundedCornerShape(6.dp),
                                isError = verifyError != null
                            )

                            if (verifyError != null) {
                                Text(
                                    text = verifyError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WarmCoral
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val extracted = KeyBackupCodec.extractPrivateKey(verifyInput) ?: verifyInput.trim()
                            val parsed = NostrCrypto.fromPrivateKeyInput(extracted)
                            if (parsed != null && parsed.privateKeyHex.equals(identity.nostrPrivateKeyHex, ignoreCase = true)) {
                                val resolvedHandle = if (useHandle) {
                                    handleInput.ifBlank { pseudoInput }.takeIf { it.isNotBlank() }
                                } else {
                                    null
                                }
                                val credentialUsername = if (useHandle && !resolvedHandle.isNullOrBlank()) {
                                    HandleCodec.normalizeHandle(resolvedHandle)
                                } else {
                                    pseudoInput.trim()
                                }
                                scope.launch {
                                    if (credentialUsername.isNotBlank()) {
                                        runCatching {
                                            CredentialManagerHelper.savePasswordCredential(
                                                context = context,
                                                username = credentialUsername,
                                                privateKeySecret = identity.nostrNsec
                                            )
                                        }
                                    }
                                    onCompleteAccountCreation(pseudoInput, resolvedHandle, useHandle)
                                }
                            } else {
                                verifyError = "Cette clé ne correspond pas à celle du compte créé."
                            }
                        },
                        enabled = verifyInput.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("onboarding_finish_create_button"),
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SnapYellow,
                            contentColor = SnapYellowInk
                        )
                    ) {
                        Text(
                            text = "C’est parti !",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                OnboardingStep.RECONNECT -> {
                    val extractedPreview = remember(reconnectKeyInput) {
                        val extracted = KeyBackupCodec.extractPrivateKey(reconnectKeyInput) ?: reconnectKeyInput.trim()
                        if (extracted.isBlank()) null else NostrCrypto.fromPrivateKeyInput(extracted)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { step = OnboardingStep.WELCOME },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Retour"
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Column {
                            Text(
                                text = "Se reconnecter",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "Retrouve ton compte chiffré, tes amis et tes discussions",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(6.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Connexion rapide",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Utilise ta clé enregistrée sur cet appareil pour restaurer automatiquement ton profil.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Button(
                                onClick = {
                                    reconnectError = null
                                    isReconnecting = true
                                    scope.launch {
                                        val res = CredentialManagerHelper.signInWithPasswordCredential(context)
                                        res.onSuccess { (username, secret) ->
                                            reconnectFromPasswordManager = true
                                            val cleanHandle = if (reconnectUseHandle) {
                                                username.trim().removePrefix("@").takeIf { it.isNotBlank() }
                                            } else {
                                                null
                                            }
                                            onReconnectWithKey(
                                                secret,
                                                reconnectPseudoInput.takeIf { it.isNotBlank() } ?: username.trim().removePrefix("@").takeIf { it.isNotBlank() },
                                                cleanHandle,
                                                reconnectUseHandle
                                            ) { loginRes ->
                                                isReconnecting = false
                                                loginRes.onFailure { err ->
                                                    reconnectError = err.message ?: "Code secret invalide."
                                                }
                                            }
                                        }.onFailure { err ->
                                            isReconnecting = false
                                            reconnectError = err.message ?: "Impossible d’accéder au gestionnaire."
                                        }
                                    }
                                },
                                enabled = !isReconnecting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .minimumInteractiveComponentSize()
                                    .testTag("onboarding_password_manager_signin_button"),
                                shape = RoundedCornerShape(6.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SnapYellow,
                                    contentColor = SnapYellowInk
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Password,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Gestionnaire de mots de passe", fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(6.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Ou avec ton code secret",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            OutlinedButton(
                                onClick = { importForReconnectLauncher.launch(arrayOf("text/plain", "*/*")) },
                                enabled = !isReconnecting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .minimumInteractiveComponentSize()
                                    .testTag("onboarding_import_file_button"),
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, SnapBlue)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FileOpen,
                                    contentDescription = null,
                                    tint = SnapBlue
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Importer un fichier de secours (.txt)", color = SnapBlue)
                            }

                            OutlinedTextField(
                                value = reconnectKeyInput,
                                onValueChange = {
                                    reconnectKeyInput = it
                                    reconnectFromPasswordManager = false
                                    reconnectError = null
                                },
                                label = { Text("Code secret (nsec1…)") },
                                placeholder = { Text("Colle ton code secret ici") },
                                singleLine = true,
                                visualTransformation = if (showReconnectKeyPlain) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(
                                        onClick = { showReconnectKeyPlain = !showReconnectKeyPlain },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(
                                            imageVector = if (showReconnectKeyPlain) {
                                                Icons.Filled.VisibilityOff
                                            } else {
                                                Icons.Filled.Visibility
                                            },
                                            contentDescription = "Afficher ou masquer le code secret"
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("onboarding_reconnect_key_input"),
                                shape = RoundedCornerShape(6.dp),
                                isError = reconnectError != null
                            )

                            if (extractedPreview != null) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = CyberEmerald.copy(alpha = 0.12f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = CyberEmerald,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Clé valide • ${extractedPreview.npub.take(14)}…",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = CyberEmerald,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (reconnectError != null) {
                                Text(
                                    text = reconnectError!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WarmCoral
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { showReconnectAdvanced = !showReconnectAdvanced }
                                    .padding(vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Options avancées (optionnel)",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Icon(
                                    imageVector = if (showReconnectAdvanced) {
                                        Icons.Filled.ExpandLess
                                    } else {
                                        Icons.Filled.ExpandMore
                                    },
                                    contentDescription = "Afficher ou masquer les options avancées",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            AnimatedVisibility(visible = showReconnectAdvanced) {
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    OutlinedTextField(
                                        value = reconnectPseudoInput,
                                        onValueChange = { if (it.length <= 28) reconnectPseudoInput = it },
                                        placeholder = { Text("Pseudo de secours (optionnel)") },
                                        singleLine = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("onboarding_reconnect_pseudo_input"),
                                        shape = RoundedCornerShape(6.dp)
                                    )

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
                                                text = "Restaure ou active la recherche par nom d'utilisateur",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Switch(
                                            checked = reconnectUseHandle,
                                            onCheckedChange = { reconnectUseHandle = it },
                                            colors = SwitchDefaults.colors(
                                                checkedTrackColor = SnapYellow,
                                                checkedThumbColor = SnapYellowInk
                                            ),
                                            modifier = Modifier.testTag("onboarding_reconnect_use_handle_switch")
                                        )
                                    }

                                    if (reconnectUseHandle) {
                                        OutlinedTextField(
                                            value = reconnectHandleInput,
                                            onValueChange = { next ->
                                                if (next.length <= 25) {
                                                    reconnectHandleInput = next.removePrefix("@")
                                                }
                                            },
                                            placeholder = { Text("Nom d'utilisateur (optionnel)") },
                                            singleLine = true,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("onboarding_reconnect_handle_input"),
                                            shape = RoundedCornerShape(6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val extracted = KeyBackupCodec.extractPrivateKey(reconnectKeyInput)
                                ?: reconnectKeyInput.trim()
                            val parsed = NostrCrypto.fromPrivateKeyInput(extracted)
                            if (parsed == null) {
                                reconnectError = "Clé invalide. Vérifie ton code secret."
                                return@Button
                            }
                            isReconnecting = true
                            val secretToSave = parsed.nsec
                            val alreadySaved = reconnectFromPasswordManager ||
                                CredentialManagerHelper.isSecretMarkedSaved(context, secretToSave) ||
                                CredentialManagerHelper.isSecretMarkedSaved(context, extracted)
                            val credentialUsername = when {
                                reconnectUseHandle && reconnectHandleInput.isNotBlank() ->
                                    HandleCodec.normalizeHandle(reconnectHandleInput)
                                reconnectPseudoInput.isNotBlank() -> reconnectPseudoInput.trim()
                                else -> "Quarrel (${parsed.npub.take(10)})"
                            }
                            scope.launch {
                                if (!alreadySaved && credentialUsername.isNotBlank()) {
                                    runCatching {
                                        CredentialManagerHelper.savePasswordCredential(
                                            context = context,
                                            username = credentialUsername,
                                            privateKeySecret = secretToSave
                                        )
                                    }
                                }
                                onReconnectWithKey(
                                    extracted,
                                    reconnectPseudoInput.takeIf { it.isNotBlank() },
                                    if (reconnectUseHandle) reconnectHandleInput.takeIf { it.isNotBlank() } else null,
                                    reconnectUseHandle
                                ) { res ->
                                    isReconnecting = false
                                    res.onFailure { err ->
                                        reconnectError = err.message ?: "Clé invalide."
                                    }
                                }
                            }
                        },
                        enabled = reconnectKeyInput.isNotBlank() && !isReconnecting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("onboarding_submit_reconnect_button"),
                        shape = RoundedCornerShape(6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SnapYellow,
                            contentColor = SnapYellowInk
                        )
                    ) {
                        if (isReconnecting) {
                            CircularProgressIndicator(
                                color = SnapYellowInk,
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = "Se connecter",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
