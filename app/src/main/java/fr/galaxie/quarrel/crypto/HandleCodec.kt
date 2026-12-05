package fr.galaxie.quarrel.crypto

import java.text.Normalizer

/**
 * Pure-Kotlin helper to normalize and validate Nexo @handles for friend lookup.
 */
object HandleCodec {
    fun normalizeHandle(raw: String): String {
        val noAt = raw.trim().removePrefix("@")
        val decomposed = Normalizer.normalize(noAt, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        val cleaned = decomposed
            .lowercase()
            .replace(Regex("[^a-z0-9._-]+"), ".")
            .replace(Regex("\\.{2,}"), ".")
            .trim('.', '_', '-')
        return cleaned.take(24)
    }

    fun formatDisplayHandle(raw: String): String {
        val norm = normalizeHandle(raw)
        return if (norm.isBlank()) "" else "@$norm"
    }

    fun defaultHandleFromDisplayName(displayName: String, fallbackSuffix: String = ""): String {
        val base = normalizeHandle(displayName)
        if (base.length >= 2) return base
        val suffix = normalizeHandle(fallbackSuffix).take(6)
        return ("ami$suffix").take(24)
    }

    fun isHandleQuery(rawInput: String): Boolean {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("npub1", ignoreCase = true)) return false
        if (trimmed.startsWith("quarrel://", ignoreCase = true)) return false
        if (trimmed.startsWith("QUARREL1:", ignoreCase = true)) return false
        if (trimmed.startsWith("nexo://", ignoreCase = true)) return false
        if (trimmed.startsWith("NEXO1:", ignoreCase = true)) return false
        return normalizeHandle(trimmed).isNotEmpty()
    }
}
