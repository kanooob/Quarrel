package fr.galaxie.quarrel.crypto

/**
 * Pure-Kotlin helper to format and parse downloadable Nexo private key backup files.
 */
object KeyBackupCodec {
    private val NSEC_REGEX = Regex("nsec1[02-9ac-hj-np-z]{58}", RegexOption.IGNORE_CASE)
    private val HEX_KEY_REGEX = Regex("\\b[0-9a-fA-F]{64}\\b")
    private val DISPLAY_NAME_REGEX = Regex("^Pseudo\\s*:\\s*(.+)$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
    private val HANDLE_REGEX = Regex("^Identifiant\\s*:\\s*@?([a-z0-9._-]+)$", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

    fun buildBackupFileName(displayName: String): String {
        val safeName = displayName
            .trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_-]+"), "_")
            .trim('_')
            .ifBlank { "compte" }
        return "quarrel-cle-$safeName.txt"
    }

    fun formatBackupContent(
        displayName: String,
        nostrNsec: String,
        nostrNpub: String,
        handle: String = ""
    ): String {
        val normHandle = HandleCodec.normalizeHandle(handle.ifBlank { displayName })
        return buildString {
            appendLine("=== QUARREL - SAUVEGARDE DE CLÉ PRIVÉE ===")
            appendLine("ATTENTION : Gardez ce fichier en sécurité. Ne le partagez à personne.")
            appendLine()
            appendLine("Pseudo : ${displayName.trim()}")
            if (normHandle.isNotBlank()) {
                appendLine("Identifiant : @$normHandle")
            }
            appendLine("Clé publique (npub) : $nostrNpub")
            appendLine("Clé privée (nsec) : $nostrNsec")
            appendLine("========================================")
        }
    }

    fun extractPrivateKey(rawContent: String): String? {
        val trimmed = rawContent.trim()
        if (trimmed.isEmpty()) return null
        val nsecMatch = NSEC_REGEX.find(trimmed)?.value
        if (nsecMatch != null && NostrCrypto.fromPrivateKeyInput(nsecMatch) != null) {
            return nsecMatch.lowercase()
        }
        for (line in trimmed.lines()) {
            val lower = line.lowercase()
            if (lower.contains("npub") || lower.contains("publique")) continue
            val hexMatch = HEX_KEY_REGEX.find(line)?.value
            if (hexMatch != null && NostrCrypto.fromPrivateKeyInput(hexMatch) != null) {
                return hexMatch.lowercase()
            }
        }
        return null
    }

    fun extractDisplayName(rawContent: String): String? {
        return DISPLAY_NAME_REGEX.find(rawContent)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    fun extractHandle(rawContent: String): String? {
        return HANDLE_REGEX.find(rawContent)?.groupValues?.getOrNull(1)?.let {
            HandleCodec.normalizeHandle(it).takeIf { h -> h.isNotBlank() }
        }
    }
}
