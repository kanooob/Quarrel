package fr.galaxie.quarrel.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import fr.galaxie.quarrel.data.identity.BiometricLockHelper
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.ui.theme.QuarrelOlive
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.WarmCoral

@Composable
fun AppLockScreen(
    identity: LocalIdentity,
    onVerifyPin: (String) -> Boolean,
    onUnlocked: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val hasPin = identity.appLockPinHash.isNotBlank()
    val biometricReady = remember(identity.appLockBiometricEnabled) {
        identity.appLockBiometricEnabled && BiometricLockHelper.isBiometricAvailable(context)
    }

    var enteredPin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var launchedOnce by remember { mutableStateOf(false) }

    fun triggerBiometric() {
        BiometricLockHelper.authenticate(
            context = context,
            title = "Déverrouiller Quarrel",
            subtitle = "Confirme ton identité pour accéder à tes conversations",
            negativeButtonText = if (hasPin) "Utiliser le code PIN" else "Annuler",
            onSuccess = onUnlocked,
            onError = { msg -> errorText = msg }
        )
    }

    LaunchedEffect(biometricReady) {
        if (biometricReady && !launchedOnce) {
            launchedOnce = true
            triggerBiometric()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(top = 28.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(QuarrelOlive.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Verrouillage",
                        tint = QuarrelOlive,
                        modifier = Modifier.size(34.dp)
                    )
                }
                Text(
                    text = "Quarrel verrouillé",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (hasPin) "Entre ton code PIN à 4 chiffres" else "Utilise la biométrie pour continuer",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }

            if (hasPin) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(4) { index ->
                            val filled = index < enteredPin.length
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            errorText != null -> WarmCoral
                                            filled -> QuarrelOlive
                                            else -> MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    )
                                    .border(
                                        width = 1.5.dp,
                                        color = if (filled) QuarrelOlive else MaterialTheme.colorScheme.outline,
                                        shape = CircleShape
                                    )
                            )
                        }
                    }

                    if (errorText != null) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = WarmCoral,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        Spacer(modifier = Modifier.height(18.dp))
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val rows = listOf(
                        listOf("1", "2", "3"),
                        listOf("4", "5", "6"),
                        listOf("7", "8", "9")
                    )
                    rows.forEach { rowDigits ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            rowDigits.forEach { digit ->
                                KeypadDigitButton(
                                    label = digit,
                                    onClick = {
                                        if (enteredPin.length < 4) {
                                            errorText = null
                                            val next = enteredPin + digit
                                            enteredPin = next
                                            if (next.length == 4) {
                                                if (onVerifyPin(next)) {
                                                    onUnlocked()
                                                } else {
                                                    errorText = "Code incorrect"
                                                    enteredPin = ""
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (biometricReady) {
                            Surface(
                                shape = CircleShape,
                                color = SnapBlue.copy(alpha = 0.16f),
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .clickable { triggerBiometric() }
                                    .testTag("lock_biometric_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Fingerprint,
                                        contentDescription = "Déverrouiller par biométrie",
                                        tint = SnapBlue,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.size(72.dp))
                        }

                        KeypadDigitButton(
                            label = "0",
                            onClick = {
                                if (enteredPin.length < 4) {
                                    errorText = null
                                    val next = enteredPin + "0"
                                    enteredPin = next
                                    if (next.length == 4) {
                                        if (onVerifyPin(next)) {
                                            onUnlocked()
                                        } else {
                                            errorText = "Code incorrect"
                                            enteredPin = ""
                                        }
                                    }
                                }
                            }
                        )

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .clickable {
                                    if (enteredPin.isNotEmpty()) {
                                        enteredPin = enteredPin.dropLast(1)
                                        errorText = null
                                    }
                                }
                                .testTag("lock_backspace_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = "Effacer",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(bottom = 48.dp)
                ) {
                    if (errorText != null) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = WarmCoral,
                            textAlign = TextAlign.Center
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = SnapBlue.copy(alpha = 0.16f),
                        modifier = Modifier
                            .size(92.dp)
                            .clip(CircleShape)
                            .clickable { triggerBiometric() }
                            .testTag("lock_biometric_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Fingerprint,
                                contentDescription = "Déverrouiller par biométrie",
                                tint = SnapBlue,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                    TextButton(
                        onClick = { triggerBiometric() },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Text("Déverrouiller maintenant", color = QuarrelOlive, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun KeypadDigitButton(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag("lock_digit_$label")
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
