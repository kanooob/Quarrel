package fr.galaxie.quarrel.crypto

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class NostrKeyPair(
    val privateKeyHex: String,
    val publicKeyHex: String,
    val npub: String,
    val nsec: String
)

data class NostrSignedEvent(
    val id: String,
    val pubkey: String,
    val createdAt: Long,
    val kind: Int,
    val tags: List<List<String>>,
    val content: String,
    val sig: String
) {
    fun toJsonString(): String {
        val tagsStr = tags.joinToString(prefix = "[", postfix = "]", separator = ",") { tag ->
            tag.joinToString(prefix = "[", postfix = "]", separator = ",") { NostrCrypto.jsonEscape(it) }
        }
        return buildString {
            append('{')
            append("\"id\":").append(NostrCrypto.jsonEscape(id)).append(',')
            append("\"pubkey\":").append(NostrCrypto.jsonEscape(pubkey)).append(',')
            append("\"created_at\":").append(createdAt).append(',')
            append("\"kind\":").append(kind).append(',')
            append("\"tags\":").append(tagsStr).append(',')
            append("\"content\":").append(NostrCrypto.jsonEscape(content)).append(',')
            append("\"sig\":").append(NostrCrypto.jsonEscape(sig))
            append('}')
        }
    }

    fun toJsonObject(): JSONObject {
        val tagsJson = JSONArray().apply {
            tags.forEach { tag ->
                put(JSONArray().apply { tag.forEach { put(it) } })
            }
        }
        return JSONObject().apply {
            put("id", id)
            put("pubkey", pubkey)
            put("created_at", createdAt)
            put("kind", kind)
            put("tags", tagsJson)
            put("content", content)
            put("sig", sig)
        }
    }
}

data class NostrRumor(
    val id: String,
    val pubkey: String,
    val createdAt: Long,
    val kind: Int,
    val tags: List<List<String>>,
    val content: String
) {
    fun toJsonString(): String {
        val tagsStr = tags.joinToString(prefix = "[", postfix = "]", separator = ",") { tag ->
            tag.joinToString(prefix = "[", postfix = "]", separator = ",") { NostrCrypto.jsonEscape(it) }
        }
        return buildString {
            append('{')
            append("\"id\":").append(NostrCrypto.jsonEscape(id)).append(',')
            append("\"pubkey\":").append(NostrCrypto.jsonEscape(pubkey)).append(',')
            append("\"created_at\":").append(createdAt).append(',')
            append("\"kind\":").append(kind).append(',')
            append("\"tags\":").append(tagsStr).append(',')
            append("\"content\":").append(NostrCrypto.jsonEscape(content))
            append('}')
        }
    }
}

data class UnwrappedNostrMessage(
    val eventId: String,
    val senderPubHex: String,
    val recipientPubHex: String,
    val content: String,
    val createdAtMillis: Long,
    val rumorKind: Int
)

/**
 * Pure-Kotlin implementation of secp256k1 BIP-340 Schnorr signatures,
 * Bech32 (npub/nsec), NIP-01 event signing, and NIP-04 ECDH AES-CBC DMs.
 */
object NostrCrypto {
    private val P = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16)
    private val N = BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16)
    private val GX = BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16)
    private val GY = BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)
    private val SEVEN = BigInteger.valueOf(7L)
    private val TWO = BigInteger.valueOf(2L)
    private val THREE = BigInteger.valueOf(3L)
    private val SQRT_EXP = P.add(BigInteger.ONE).shiftRight(2) // (p + 1) / 4

    private val secureRandom = SecureRandom()

    private data class ECPoint(val x: BigInteger, val y: BigInteger) {
        val hasEvenY: Boolean get() = !y.testBit(0)
    }

    private val G = ECPoint(GX, GY)

    fun generateKeyPair(): NostrKeyPair {
        var d: BigInteger
        do {
            val bytes = ByteArray(32).also { secureRandom.nextBytes(it) }
            d = BigInteger(1, bytes)
        } while (d <= BigInteger.ZERO || d >= N)

        val point = pointMul(G, d)!!
        val privBytes = d.toBytes32()
        val pubBytes = point.x.toBytes32()
        val privHex = privBytes.toHex()
        val pubHex = pubBytes.toHex()
        return NostrKeyPair(
            privateKeyHex = privHex,
            publicKeyHex = pubHex,
            npub = encodeBech32("npub", pubBytes),
            nsec = encodeBech32("nsec", privBytes)
        )
    }

    fun fromPrivateKeyInput(input: String): NostrKeyPair? {
        val cleaned = input.trim()
        val privBytes = when {
            cleaned.startsWith("nsec1", ignoreCase = true) -> {
                val decoded = decodeBech32(cleaned) ?: return null
                if (decoded.first != "nsec" || decoded.second.size != 32) return null
                decoded.second
            }
            cleaned.matches(Regex("^[0-9a-fA-F]{64}$")) -> cleaned.hexToBytes()
            else -> return null
        }
        val d = BigInteger(1, privBytes)
        if (d <= BigInteger.ZERO || d >= N) return null
        val point = pointMul(G, d) ?: return null
        val pubBytes = point.x.toBytes32()
        return NostrKeyPair(
            privateKeyHex = privBytes.toHex(),
            publicKeyHex = pubBytes.toHex(),
            npub = encodeBech32("npub", pubBytes),
            nsec = encodeBech32("nsec", privBytes)
        )
    }

    fun decodeNpubToHex(input: String): String? {
        val cleaned = input.trim()
        return when {
            cleaned.startsWith("npub1", ignoreCase = true) -> {
                val decoded = decodeBech32(cleaned) ?: return null
                if (decoded.first != "npub" || decoded.second.size != 32) return null
                decoded.second.toHex()
            }
            cleaned.matches(Regex("^[0-9a-fA-F]{64}$")) -> cleaned.lowercase()
            else -> null
        }
    }

    fun hexToNpub(pubHex: String): String {
        return runCatching {
            val bytes = pubHex.hexToBytes()
            if (bytes.size == 32) encodeBech32("npub", bytes) else pubHex
        }.getOrDefault(pubHex)
    }

    fun createSignedEvent(
        privateKeyHex: String,
        kind: Int,
        content: String,
        tags: List<List<String>> = emptyList(),
        createdAtSeconds: Long = System.currentTimeMillis() / 1000L
    ): NostrSignedEvent {
        val privBytes = privateKeyHex.hexToBytes()
        val d0 = BigInteger(1, privBytes)
        val pubPoint = pointMul(G, d0) ?: error("Invalid Nostr private key")
        val pubHex = pubPoint.x.toBytes32().toHex()

        val tagsStr = tags.joinToString(prefix = "[", postfix = "]", separator = ",") { tag ->
            tag.joinToString(prefix = "[", postfix = "]", separator = ",") { jsonEscape(it) }
        }

        // Canonical NIP-01 serialization: [0,<pubkey>,<created_at>,<kind>,<tags>,<content>]
        val serialized = buildString {
            append("[0,")
            append(jsonEscape(pubHex))
            append(',')
            append(createdAtSeconds)
            append(',')
            append(kind)
            append(',')
            append(tagsStr)
            append(',')
            append(jsonEscape(content))
            append(']')
        }

        val idBytes = sha256(serialized.toByteArray(StandardCharsets.UTF_8))
        val idHex = idBytes.toHex()
        val sigBytes = signSchnorr(idBytes, privBytes)
        val sigHex = sigBytes.toHex()

        return NostrSignedEvent(
            id = idHex,
            pubkey = pubHex,
            createdAt = createdAtSeconds,
            kind = kind,
            tags = tags,
            content = content,
            sig = sigHex
        )
    }

    internal fun jsonEscape(value: String): String {
        return buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> {
                        if (ch.code < 0x20) {
                            append("\\u%04x".format(ch.code))
                        } else {
                            append(ch)
                        }
                    }
                }
            }
            append('"')
        }
    }

    fun signSchnorr(msg32: ByteArray, priv32: ByteArray): ByteArray {
        val d0 = BigInteger(1, priv32)
        require(d0 > BigInteger.ZERO && d0 < N) { "Invalid private key" }
        val pPoint = pointMul(G, d0)!!
        val d = if (pPoint.hasEvenY) d0 else N.subtract(d0)
        val pBytes = pPoint.x.toBytes32()
        val aux = ByteArray(32).also { secureRandom.nextBytes(it) }

        val t = xorBytes(d.toBytes32(), taggedHash("BIP0340/aux", aux))
        val rand = taggedHash("BIP0340/nonce", t + pBytes + msg32)
        val k0 = BigInteger(1, rand).mod(N)
        require(k0 != BigInteger.ZERO) { "Nonce zero" }

        val rPoint = pointMul(G, k0)!!
        val k = if (rPoint.hasEvenY) k0 else N.subtract(k0)
        val rBytes = rPoint.x.toBytes32()

        val eBytes = taggedHash("BIP0340/challenge", rBytes + pBytes + msg32)
        val e = BigInteger(1, eBytes).mod(N)
        val s = k.add(e.multiply(d)).mod(N)
        return rBytes + s.toBytes32()
    }

    fun verifySchnorr(msg32: ByteArray, pub32: ByteArray, sig64: ByteArray): Boolean {
        if (msg32.size != 32 || pub32.size != 32 || sig64.size != 64) return false
        val pPoint = liftX(BigInteger(1, pub32)) ?: return false
        val r = BigInteger(1, sig64.copyOfRange(0, 32))
        val s = BigInteger(1, sig64.copyOfRange(32, 64))
        if (r >= P || s >= N) return false

        val eBytes = taggedHash("BIP0340/challenge", sig64.copyOfRange(0, 32) + pub32 + msg32)
        val e = BigInteger(1, eBytes).mod(N)

        val sG = pointMul(G, s)
        val eP = pointMul(pPoint, e)
        val negEP = eP?.let { ECPoint(it.x, P.subtract(it.y).mod(P)) }
        val rPoint = pointAdd(sG, negEP) ?: return false
        return rPoint.hasEvenY && rPoint.x == r
    }

    /**
     * NIP-04 encrypt: AES-256-CBC with secp256k1 shared X secret.
     */
    fun nip04Encrypt(myPrivHex: String, theirPubHex: String, plaintext: String): String {
        val secretKey = deriveNip04Key(myPrivHex, theirPubHex)
        val iv = ByteArray(16).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val cipherB64 = base64Encode(encrypted)
        val ivB64 = base64Encode(iv)
        return "$cipherB64?iv=$ivB64"
    }

    /**
     * NIP-04 decrypt: parses "<base64>?iv=<base64>".
     */
    fun nip04Decrypt(myPrivHex: String, theirPubHex: String, payload: String): String? {
        return runCatching {
            val parts = payload.split("?iv=")
            if (parts.size != 2) return null
            val cipherBytes = base64Decode(parts[0])
            val ivBytes = base64Decode(parts[1])
            val secretKey = deriveNip04Key(myPrivHex, theirPubHex)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, IvParameterSpec(ivBytes))
            val plain = cipher.doFinal(cipherBytes)
            String(plain, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun deriveNip04Key(myPrivHex: String, theirPubHex: String): SecretKeySpec {
        val d = BigInteger(1, myPrivHex.hexToBytes())
        val pubPoint = liftX(BigInteger(1, theirPubHex.hexToBytes()))
            ?: error("Invalid recipient public key")
        val sharedPoint = pointMul(pubPoint, d) ?: error("Point at infinity")
        return SecretKeySpec(sharedPoint.x.toBytes32(), "AES")
    }

    // --- NIP-44 v2 (ECDH + HKDF-SHA256 + ChaCha20 + HMAC-SHA256 + Power-of-2 Padding) ---
    private val NIP44_SALT = "nip44-v2".toByteArray(StandardCharsets.UTF_8)

    fun nip44Encrypt(myPrivHex: String, theirPubHex: String, plaintext: String): String {
        val plaintextBytes = plaintext.toByteArray(StandardCharsets.UTF_8)
        require(plaintextBytes.isNotEmpty() && plaintextBytes.size <= 65535) {
            "NIP-44 plaintext length out of range: ${plaintextBytes.size}"
        }
        val conversationKey = deriveNip44ConversationKey(myPrivHex, theirPubHex)
        val nonce = ByteArray(32).also { secureRandom.nextBytes(it) }
        val (chachaKey, chachaNonce, hmacKey) = deriveNip44MessageKeys(conversationKey, nonce)

        val padded = nip44Pad(plaintextBytes)
        val ciphertext = chacha20Xor(chachaKey, chachaNonce, padded)
        val mac = hmacSha256(hmacKey, nonce + ciphertext)

        val payload = ByteArray(1 + 32 + ciphertext.size + 32)
        payload[0] = 2.toByte()
        System.arraycopy(nonce, 0, payload, 1, 32)
        System.arraycopy(ciphertext, 0, payload, 33, ciphertext.size)
        System.arraycopy(mac, 0, payload, 33 + ciphertext.size, 32)
        return base64Encode(payload)
    }

    fun nip44Decrypt(myPrivHex: String, theirPubHex: String, payloadBase64: String): String? {
        return runCatching {
            val cleaned = payloadBase64.trim()
            if (cleaned.isEmpty() || cleaned.startsWith("#")) return null
            val raw = base64Decode(cleaned)
            if (raw.size < 99 || raw[0].toInt() != 2) return null

            val nonce = raw.copyOfRange(1, 33)
            val ciphertext = raw.copyOfRange(33, raw.size - 32)
            val mac = raw.copyOfRange(raw.size - 32, raw.size)

            val conversationKey = deriveNip44ConversationKey(myPrivHex, theirPubHex)
            val (chachaKey, chachaNonce, hmacKey) = deriveNip44MessageKeys(conversationKey, nonce)

            val expectedMac = hmacSha256(hmacKey, nonce + ciphertext)
            if (!MessageDigest.isEqual(mac, expectedMac)) return null

            val padded = chacha20Xor(chachaKey, chachaNonce, ciphertext)
            val plaintextBytes = nip44Unpad(padded) ?: return null
            String(plaintextBytes, StandardCharsets.UTF_8)
        }.getOrNull()
    }

    // --- NIP-59 Gift Wrap (kind 1059) -> Seal (kind 13) -> Unsigned Rumor (kind 14) ---
    fun createGiftWrappedEvent(
        senderPrivHex: String,
        recipientPubHex: String,
        content: String,
        rumorKind: Int = 14,
        rumorTags: List<List<String>> = listOf(listOf("p", recipientPubHex)),
        realCreatedAtSeconds: Long = System.currentTimeMillis() / 1000L
    ): NostrSignedEvent {
        val senderPrivBytes = senderPrivHex.hexToBytes()
        val senderD = BigInteger(1, senderPrivBytes)
        val senderPubHex = (pointMul(G, senderD) ?: error("Invalid sender key")).x.toBytes32().toHex()
        val cleanRecipient = recipientPubHex.trim().lowercase()

        // 1. Unsigned Rumor (provides deniability and hides real timestamp inside encrypted seal)
        val rumorTagsStr = rumorTags.joinToString(prefix = "[", postfix = "]", separator = ",") { tag ->
            tag.joinToString(prefix = "[", postfix = "]", separator = ",") { jsonEscape(it) }
        }
        val rumorSerialized = buildString {
            append("[0,")
            append(jsonEscape(senderPubHex))
            append(',').append(realCreatedAtSeconds)
            append(',').append(rumorKind)
            append(',').append(rumorTagsStr)
            append(',').append(jsonEscape(content))
            append(']')
        }
        val rumorId = sha256(rumorSerialized.toByteArray(StandardCharsets.UTF_8)).toHex()
        val rumor = NostrRumor(
            id = rumorId,
            pubkey = senderPubHex,
            createdAt = realCreatedAtSeconds,
            kind = rumorKind,
            tags = rumorTags,
            content = content
        )

        // 2. Seal (kind 13): signed by sender, empty tags, jittered timestamp up to 48h in the past
        val sealedContent = nip44Encrypt(senderPrivHex, cleanRecipient, rumor.toJsonString())
        val sealEvent = createSignedEvent(
            privateKeyHex = senderPrivHex,
            kind = 13,
            content = sealedContent,
            tags = emptyList(),
            createdAtSeconds = jitteredTimestampSeconds(realCreatedAtSeconds)
        )

        // 3. Gift Wrap (kind 1059): signed by a fresh ephemeral one-time keypair, NO app tags
        val ephemeral = generateKeyPair()
        val wrappedContent = nip44Encrypt(ephemeral.privateKeyHex, cleanRecipient, sealEvent.toJsonString())
        return createSignedEvent(
            privateKeyHex = ephemeral.privateKeyHex,
            kind = 1059,
            content = wrappedContent,
            tags = listOf(listOf("p", cleanRecipient)),
            createdAtSeconds = jitteredTimestampSeconds(realCreatedAtSeconds)
        )
    }

    fun unwrapGiftWrap(recipientPrivHex: String, giftWrapJson: JSONObject): UnwrappedNostrMessage? {
        return runCatching {
            if (giftWrapJson.optInt("kind", -1) != 1059) return null
            val wrapPubHex = giftWrapJson.optString("pubkey").lowercase()
            val wrapContent = giftWrapJson.optString("content")
            if (wrapPubHex.length != 64 || wrapContent.isBlank()) return null
            if (!verifyEventObjectSignature(giftWrapJson)) return null

            val sealJsonStr = nip44Decrypt(recipientPrivHex, wrapPubHex, wrapContent) ?: return null
            val sealJson = JSONObject(sealJsonStr)
            if (sealJson.optInt("kind", -1) != 13) return null
            val sealPubHex = sealJson.optString("pubkey").lowercase()
            val sealContent = sealJson.optString("content")
            if (sealPubHex.length != 64 || sealContent.isBlank()) return null
            if (!verifyEventObjectSignature(sealJson)) return null

            val rumorJsonStr = nip44Decrypt(recipientPrivHex, sealPubHex, sealContent) ?: return null
            val rumorJson = JSONObject(rumorJsonStr)
            val rumorPubHex = rumorJson.optString("pubkey").lowercase()
            // Prevent sender impersonation inside the seal
            if (rumorPubHex != sealPubHex) return null

            val tagsArr = rumorJson.optJSONArray("tags") ?: JSONArray()
            val recipientPubHex = extractFirstPTag(tagsArr)
                ?: extractFirstPTag(giftWrapJson.optJSONArray("tags") ?: JSONArray())
                ?: ""

            val rumorId = rumorJson.optString("id").ifBlank { giftWrapJson.optString("id") }
            val createdAtSec = rumorJson.optLong("created_at", giftWrapJson.optLong("created_at", 0L))
            val rumorKind = rumorJson.optInt("kind", 14)
            val rumorContent = rumorJson.optString("content", "")

            UnwrappedNostrMessage(
                eventId = rumorId,
                senderPubHex = sealPubHex,
                recipientPubHex = recipientPubHex.lowercase(),
                content = rumorContent,
                createdAtMillis = createdAtSec * 1000L,
                rumorKind = rumorKind
            )
        }.getOrNull()
    }

    fun verifyEventObjectSignature(ev: JSONObject): Boolean {
        return runCatching {
            val idHex = ev.optString("id").lowercase()
            val pubHex = ev.optString("pubkey").lowercase()
            val sigHex = ev.optString("sig").lowercase()
            if (idHex.length != 64 || pubHex.length != 64 || sigHex.length != 128) return false
            val createdAt = ev.optLong("created_at", -1L)
            if (createdAt < 0L) return false
            val kind = ev.optInt("kind", -1)
            val tagsArr = ev.optJSONArray("tags") ?: JSONArray()
            val content = ev.optString("content", "")

            val tagsList = buildList {
                for (i in 0 until tagsArr.length()) {
                    val tagArr = tagsArr.optJSONArray(i) ?: continue
                    add(buildList {
                        for (j in 0 until tagArr.length()) {
                            add(tagArr.optString(j))
                        }
                    })
                }
            }
            val tagsStr = tagsList.joinToString(prefix = "[", postfix = "]", separator = ",") { tag ->
                tag.joinToString(prefix = "[", postfix = "]", separator = ",") { jsonEscape(it) }
            }
            val serialized = buildString {
                append("[0,")
                append(jsonEscape(pubHex))
                append(',').append(createdAt)
                append(',').append(kind)
                append(',').append(tagsStr)
                append(',').append(jsonEscape(content))
                append(']')
            }
            val expectedId = sha256(serialized.toByteArray(StandardCharsets.UTF_8)).toHex()
            if (expectedId != idHex) return false
            verifySchnorr(idHex.hexToBytes(), pubHex.hexToBytes(), sigHex.hexToBytes())
        }.getOrDefault(false)
    }

    private fun extractFirstPTag(tags: JSONArray): String? {
        for (i in 0 until tags.length()) {
            val tag = tags.optJSONArray(i) ?: continue
            if (tag.optString(0) == "p") {
                val value = tag.optString(1).trim().lowercase()
                if (value.length == 64) return value
            }
        }
        return null
    }

    private fun jitteredTimestampSeconds(nowSeconds: Long): Long {
        val twoDaysSec = 2 * 24 * 60 * 60
        val offset = (secureRandom.nextInt(twoDaysSec) and 0x7FFFFFFF).toLong()
        return (nowSeconds - offset).coerceAtLeast(1L)
    }

    private fun deriveNip44ConversationKey(myPrivHex: String, theirPubHex: String): ByteArray {
        val d = BigInteger(1, myPrivHex.hexToBytes())
        val pubPoint = liftX(BigInteger(1, theirPubHex.hexToBytes()))
            ?: error("Invalid recipient public key")
        val sharedPoint = pointMul(pubPoint, d) ?: error("Point at infinity")
        return hmacSha256(NIP44_SALT, sharedPoint.x.toBytes32())
    }

    private fun deriveNip44MessageKeys(
        conversationKey: ByteArray,
        nonce: ByteArray
    ): Triple<ByteArray, ByteArray, ByteArray> {
        val keys = hkdfExpand(conversationKey, nonce, 76)
        return Triple(
            keys.copyOfRange(0, 32),
            keys.copyOfRange(32, 44),
            keys.copyOfRange(44, 76)
        )
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun hkdfExpand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        val out = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val input = ByteArray(t.size + info.size + 1)
            System.arraycopy(t, 0, input, 0, t.size)
            System.arraycopy(info, 0, input, t.size, info.size)
            input[t.size + info.size] = counter.toByte()
            t = hmacSha256(prk, input)
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, out, offset, copyLen)
            offset += copyLen
            counter++
        }
        return out
    }

    internal fun nip44CalcPaddedLen(unpaddedLen: Int): Int {
        if (unpaddedLen <= 32) return 32
        val nextPower = 1 shl (32 - Integer.numberOfLeadingZeros(unpaddedLen - 1))
        val chunk = maxOf(32, nextPower / 8)
        return chunk * (((unpaddedLen - 1) / chunk) + 1)
    }

    private fun nip44Pad(plaintext: ByteArray): ByteArray {
        val paddedLen = nip44CalcPaddedLen(plaintext.size)
        val out = ByteArray(2 + paddedLen)
        out[0] = ((plaintext.size ushr 8) and 0xFF).toByte()
        out[1] = (plaintext.size and 0xFF).toByte()
        System.arraycopy(plaintext, 0, out, 2, plaintext.size)
        return out
    }

    private fun nip44Unpad(padded: ByteArray): ByteArray? {
        if (padded.size < 2 + 32) return null
        val unpaddedLen = ((padded[0].toInt() and 0xFF) shl 8) or (padded[1].toInt() and 0xFF)
        if (unpaddedLen !in 1..65535) return null
        if (padded.size != 2 + nip44CalcPaddedLen(unpaddedLen)) return null
        if (2 + unpaddedLen > padded.size) return null
        return padded.copyOfRange(2, 2 + unpaddedLen)
    }

    private fun chacha20Xor(key32: ByteArray, nonce12: ByteArray, data: ByteArray): ByteArray {
        val out = ByteArray(data.size)
        var counter = 0
        var offset = 0
        val state = IntArray(16)
        val working = IntArray(16)
        val block = ByteArray(64)

        state[0] = 0x61707865
        state[1] = 0x3320646e
        state[2] = 0x79622d32
        state[3] = 0x6b206574
        for (i in 0 until 8) {
            state[4 + i] = littleEndianInt(key32, i * 4)
        }
        state[13] = littleEndianInt(nonce12, 0)
        state[14] = littleEndianInt(nonce12, 4)
        state[15] = littleEndianInt(nonce12, 8)

        while (offset < data.size) {
            state[12] = counter
            System.arraycopy(state, 0, working, 0, 16)
            for (round in 0 until 10) {
                quarterRound(working, 0, 4, 8, 12)
                quarterRound(working, 1, 5, 9, 13)
                quarterRound(working, 2, 6, 10, 14)
                quarterRound(working, 3, 7, 11, 15)
                quarterRound(working, 0, 5, 10, 15)
                quarterRound(working, 1, 6, 11, 12)
                quarterRound(working, 2, 7, 8, 13)
                quarterRound(working, 3, 4, 9, 14)
            }
            for (i in 0 until 16) {
                val word = working[i] + state[i]
                block[i * 4] = (word and 0xFF).toByte()
                block[i * 4 + 1] = ((word ushr 8) and 0xFF).toByte()
                block[i * 4 + 2] = ((word ushr 16) and 0xFF).toByte()
                block[i * 4 + 3] = ((word ushr 24) and 0xFF).toByte()
            }
            val chunk = minOf(64, data.size - offset)
            for (i in 0 until chunk) {
                out[offset + i] = (data[offset + i].toInt() xor block[i].toInt()).toByte()
            }
            offset += chunk
            counter++
        }
        return out
    }

    private fun quarterRound(x: IntArray, a: Int, b: Int, c: Int, d: Int) {
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 16)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 12)
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] xor x[a], 8)
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] xor x[c], 7)
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun liftX(x: BigInteger): ECPoint? {
        if (x < BigInteger.ZERO || x >= P) return null
        val ySq = x.modPow(THREE, P).add(SEVEN).mod(P)
        val y = ySq.modPow(SQRT_EXP, P)
        if (y.modPow(TWO, P) != ySq) return null
        val evenY = if (!y.testBit(0)) y else P.subtract(y)
        return ECPoint(x, evenY)
    }

    private fun pointAdd(p1: ECPoint?, p2: ECPoint?): ECPoint? {
        if (p1 == null) return p2
        if (p2 == null) return p1
        if (p1.x == p2.x) {
            if (p1.y != p2.y) return null
            if (p1.y == BigInteger.ZERO) return null
            val lam = THREE.multiply(p1.x).multiply(p1.x)
                .multiply(TWO.multiply(p1.y).modInverse(P))
                .mod(P)
            val x3 = lam.multiply(lam).subtract(TWO.multiply(p1.x)).mod(P)
            val y3 = lam.multiply(p1.x.subtract(x3)).subtract(p1.y).mod(P)
            return ECPoint(x3, y3)
        }
        val lam = p2.y.subtract(p1.y)
            .multiply(p2.x.subtract(p1.x).modInverse(P))
            .mod(P)
        val x3 = lam.multiply(lam).subtract(p1.x).subtract(p2.x).mod(P)
        val y3 = lam.multiply(p1.x.subtract(x3)).subtract(p1.y).mod(P)
        return ECPoint(x3, y3)
    }

    private fun pointMul(point: ECPoint, scalar: BigInteger): ECPoint? {
        var result: ECPoint? = null
        var addend: ECPoint? = point
        var k = scalar
        while (k > BigInteger.ZERO) {
            if (k.testBit(0)) {
                result = pointAdd(result, addend)
            }
            addend = pointAdd(addend, addend)
            k = k.shiftRight(1)
        }
        return result
    }

    private fun taggedHash(tag: String, msg: ByteArray): ByteArray {
        val tagHash = sha256(tag.toByteArray(StandardCharsets.UTF_8))
        return sha256(tagHash + tagHash + msg)
    }

    fun sha256(data: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(data)

    private fun xorBytes(a: ByteArray, b: ByteArray): ByteArray =
        ByteArray(a.size) { i -> (a[i].toInt() xor b[i].toInt()).toByte() }

    private fun BigInteger.toBytes32(): ByteArray {
        val raw = toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size > 32 -> raw.copyOfRange(raw.size - 32, raw.size)
            else -> ByteArray(32 - raw.size) + raw
        }
    }

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    fun String.hexToBytes(): ByteArray {
        val clean = trim()
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    // --- Pure-Kotlin Base64 (RFC 4648) ---
    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun base64Encode(data: ByteArray): String {
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            val triplet = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_ALPHABET[(triplet ushr 18) and 0x3F])
            sb.append(B64_ALPHABET[(triplet ushr 12) and 0x3F])
            sb.append(if (i + 1 < data.size) B64_ALPHABET[(triplet ushr 6) and 0x3F] else '=')
            sb.append(if (i + 2 < data.size) B64_ALPHABET[triplet and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun base64Decode(input: String): ByteArray {
        val clean = input.filter { !it.isWhitespace() }
        val out = ArrayList<Byte>((clean.length * 3) / 4)
        var i = 0
        while (i < clean.length) {
            val c0 = B64_ALPHABET.indexOf(clean[i])
            val c1 = B64_ALPHABET.indexOf(clean[i + 1])
            val c2 = if (clean[i + 2] == '=') -1 else B64_ALPHABET.indexOf(clean[i + 2])
            val c3 = if (clean[i + 3] == '=') -1 else B64_ALPHABET.indexOf(clean[i + 3])
            val triplet = (c0 shl 18) or (c1 shl 12) or ((if (c2 < 0) 0 else c2) shl 6) or (if (c3 < 0) 0 else c3)
            out.add(((triplet ushr 16) and 0xFF).toByte())
            if (c2 >= 0) out.add(((triplet ushr 8) and 0xFF).toByte())
            if (c3 >= 0) out.add((triplet and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }

    // --- Bech32 (BIP-173) for npub / nsec ---
    private const val BECH32_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"

    fun encodeBech32(hrp: String, data8: ByteArray): String {
        val data5 = convertBits(data8, 8, 5, true) ?: return ""
        val values = IntArray(data5.size + 6)
        data5.forEachIndexed { i, b -> values[i] = b.toInt() and 0x1F }
        val mod = polymod(hrpExpand(hrp) + values) xor 1
        for (i in 0 until 6) {
            values[data5.size + i] = (mod ushr (5 * (5 - i))) and 31
        }
        return buildString {
            append(hrp)
            append('1')
            values.forEach { append(BECH32_CHARSET[it]) }
        }
    }

    fun decodeBech32(bech: String): Pair<String, ByteArray>? {
        val lower = bech.lowercase()
        val sep = lower.lastIndexOf('1')
        if (sep < 1 || sep + 7 > lower.length) return null
        val hrp = lower.substring(0, sep)
        val dataPart = lower.substring(sep + 1)
        val values = IntArray(dataPart.length)
        for (i in dataPart.indices) {
            val idx = BECH32_CHARSET.indexOf(dataPart[i])
            if (idx == -1) return null
            values[i] = idx
        }
        if (polymod(hrpExpand(hrp) + values) != 1) return null
        val payload5 = values.copyOfRange(0, values.size - 6)
        val bytes5 = ByteArray(payload5.size) { payload5[it].toByte() }
        val bytes8 = convertBits(bytes5, 5, 8, false) ?: return null
        return hrp to bytes8
    }

    private fun hrpExpand(hrp: String): IntArray {
        val ret = IntArray(hrp.length * 2 + 1)
        for (i in hrp.indices) {
            val c = hrp[i].code
            ret[i] = c ushr 5
            ret[i + hrp.length + 1] = c and 31
        }
        ret[hrp.length] = 0
        return ret
    }

    private fun polymod(values: IntArray): Int {
        val gen = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var chk = 1
        for (v in values) {
            val top = chk ushr 25
            chk = ((chk and 0x1ffffff) shl 5) xor v
            for (i in 0 until 5) {
                if (((top ushr i) and 1) != 0) chk = chk xor gen[i]
            }
        }
        return chk
    }

    private fun convertBits(data: ByteArray, fromBits: Int, toBits: Int, pad: Boolean): ByteArray? {
        var acc = 0
        var bits = 0
        val out = ArrayList<Byte>()
        val maxV = (1 shl toBits) - 1
        for (b in data) {
            val value = b.toInt() and 0xFF
            acc = (acc shl fromBits) or value
            bits += fromBits
            while (bits >= toBits) {
                bits -= toBits
                out.add(((acc ushr bits) and maxV).toByte())
            }
        }
        if (pad) {
            if (bits > 0) {
                out.add(((acc shl (toBits - bits)) and maxV).toByte())
            }
        } else if (bits >= fromBits || ((acc shl (toBits - bits)) and maxV) != 0) {
            return null
        }
        return out.toByteArray()
    }
}
