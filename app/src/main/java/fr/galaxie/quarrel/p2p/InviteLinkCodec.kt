package fr.galaxie.quarrel.p2p

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Base64
import androidx.camera.core.ImageProxy
import fr.galaxie.quarrel.crypto.CryptoManager
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets

data class PeerInvitePayload(
    val peerId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val host: String,
    val port: Int,
    val nostrPubHex: String = ""
)

object InviteLinkCodec {
    private const val SCHEME = "quarrel"
    private const val LEGACY_SCHEME = "nexo"
    private const val HOST_PATH = "peer"
    private const val COMPACT_PREFIX = "QUARREL1:"
    private const val LEGACY_COMPACT_PREFIX = "NEXO1:"

    fun encodeUri(payload: PeerInvitePayload): String {
        val builder = Uri.Builder()
            .scheme(SCHEME)
            .authority(HOST_PATH)
            .appendQueryParameter("id", payload.peerId)
            .appendQueryParameter("name", payload.displayName)
            .appendQueryParameter("pub", payload.publicKeyBase64)
            .appendQueryParameter("host", payload.host)
            .appendQueryParameter("port", payload.port.toString())
        if (payload.nostrPubHex.isNotBlank()) {
            builder.appendQueryParameter("npub", payload.nostrPubHex)
        }
        return builder.build().toString()
    }

    fun encodeCompactCode(payload: PeerInvitePayload): String {
        val json = JSONObject().apply {
            put("id", payload.peerId)
            put("name", payload.displayName)
            put("pub", payload.publicKeyBase64)
            put("host", payload.host)
            put("port", payload.port)
            if (payload.nostrPubHex.isNotBlank()) {
                put("npub", payload.nostrPubHex)
            }
        }.toString()
        val b64 = Base64.encodeToString(
            json.toByteArray(StandardCharsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return "$COMPACT_PREFIX$b64"
    }

    fun decode(rawInput: String): PeerInvitePayload? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        // 1. Try compact code QUARREL1:... or legacy NEXO1:...
        val matchedPrefix = when {
            trimmed.startsWith(COMPACT_PREFIX, ignoreCase = true) -> COMPACT_PREFIX
            trimmed.startsWith(LEGACY_COMPACT_PREFIX, ignoreCase = true) -> LEGACY_COMPACT_PREFIX
            else -> null
        }
        if (matchedPrefix != null) {
            return runCatching {
                val b64 = trimmed.substring(matchedPrefix.length)
                val decoded = Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP)
                val json = JSONObject(String(decoded, StandardCharsets.UTF_8))
                parseFromJson(json)
            }.getOrNull()
        }

        // 2. Try raw JSON
        if (trimmed.startsWith("{")) {
            return runCatching { parseFromJson(JSONObject(trimmed)) }.getOrNull()
        }

        // 3. Try quarrel://peer?... or legacy nexo://peer?... URI
        return runCatching {
            val uri = Uri.parse(trimmed)
            if ((uri.scheme != SCHEME && uri.scheme != LEGACY_SCHEME) || uri.host != HOST_PATH) return null
            val pub = uri.getQueryParameter("pub")?.takeIf { it.isNotBlank() } ?: return null
            val id = uri.getQueryParameter("id")?.takeIf { it.isNotBlank() }
                ?: CryptoManager.derivePeerIdFromBase64(pub)
            val name = uri.getQueryParameter("name")?.takeIf { it.isNotBlank() } ?: "Contact $id"
            val host = uri.getQueryParameter("host") ?: ""
            val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 0
            val nostrPubHex = uri.getQueryParameter("npub") ?: ""
            PeerInvitePayload(
                peerId = id,
                displayName = name,
                publicKeyBase64 = pub,
                host = host,
                port = port,
                nostrPubHex = nostrPubHex
            )
        }.getOrNull()
    }

    private fun parseFromJson(json: JSONObject): PeerInvitePayload? {
        val pub = json.optString("pub", "").takeIf { it.isNotBlank() } ?: return null
        val id = json.optString("id", "").takeIf { it.isNotBlank() }
            ?: CryptoManager.derivePeerIdFromBase64(pub)
        val name = json.optString("name", "").takeIf { it.isNotBlank() } ?: "Contact $id"
        val host = json.optString("host", "")
        val port = json.optInt("port", 0)
        val nostrPubHex = json.optString("npub", "")
        return PeerInvitePayload(
            peerId = id,
            displayName = name,
            publicKeyBase64 = pub,
            host = host,
            port = port,
            nostrPubHex = nostrPubHex
        )
    }

    fun generateQrBitmap(content: String, sizePx: Int = 640): Bitmap {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        val fg = Color.parseColor("#0D1012")
        val bg = Color.WHITE
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix[x, y]) fg else bg
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    fun decodeQrFromImageProxy(imageProxy: ImageProxy): String? {
        return try {
            val plane = imageProxy.planes.firstOrNull() ?: return null
            val buffer = plane.buffer
            val data = ByteArray(buffer.remaining())
            buffer.get(data)
            val width = imageProxy.width
            val height = imageProxy.height
            val source = PlanarYUVLuminanceSource(
                data,
                plane.rowStride,
                height,
                0,
                0,
                width.coerceAtMost(plane.rowStride),
                height,
                false
            )
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            val hints = mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true
            )
            QRCodeReader().decode(binaryBitmap, hints).text
        } catch (_: Exception) {
            null
        }
    }

    fun getLocalIpv4Address(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val candidates = mutableListOf<String>()
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (addr in intf.inetAddresses.toList()) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (addr.isSiteLocalAddress) {
                            return ip
                        }
                        candidates.add(ip)
                    }
                }
            }
            candidates.firstOrNull() ?: "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }
}
