package fr.galaxie.quarrel.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ExternalLensPackItem(
    val id: String,
    val label: String,
    val fallbackEmoji: String,
    val openMojiHexCode: String
) {
    val imageUrl: String
        get() = "https://cdn.jsdelivr.net/gh/hfg-gmuend/openmoji@15.0.0/color/72x72/$openMojiHexCode.png"
}

/**
 * Free, zero-API-key third-party services for Camera Filters & Geofilters:
 * 1. OpenMoji CDN (open-source CC BY-SA 4.0 lens/sticker overlays via jsDelivr)
 * 2. Open-Meteo API (open-source live weather geofilter badge, no key required)
 */
object FilterService {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val stickerCache = ConcurrentHashMap<String, Bitmap>()

    val availableLensStickers: List<ExternalLensPackItem> = listOf(
        ExternalLensPackItem("cool", "Lunettes", "😎", "1F60E"),
        ExternalLensPackItem("fire", "Flamme", "🔥", "1F525"),
        ExternalLensPackItem("sparkle", "Étoiles", "✨", "2728"),
        ExternalLensPackItem("crown", "Couronne", "👑", "1F451"),
        ExternalLensPackItem("music", "Vibes", "🎵", "1F3B5"),
        ExternalLensPackItem("flower", "Fleurs", "🌸", "1F338"),
        ExternalLensPackItem("alien", "Alien", "👽", "1F47D"),
        ExternalLensPackItem("heart", "Cœur", "❤️", "2764")
    )

    suspend fun fetchLensStickerBitmap(item: ExternalLensPackItem): Bitmap? = withContext(Dispatchers.IO) {
        stickerCache[item.id]?.let { if (!it.isRecycled) return@withContext it }
        runCatching {
            val req = Request.Builder()
                .url(item.imageUrl)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val bytes = resp.body?.bytes() ?: return@runCatching null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { bmp ->
                    stickerCache[item.id] = bmp
                }
            }
        }.getOrNull()
    }

    /**
     * Fetches live temperature & weather emoji from Open-Meteo (free, no API key).
     */
    suspend fun fetchLiveWeatherSticker(lat: Double?, lon: Double?): String? = withContext(Dispatchers.IO) {
        val targetLat = lat ?: 48.8566
        val targetLon = lon ?: 2.3522
        val latStr = String.format(java.util.Locale.US, "%.4f", targetLat)
        val lonStr = String.format(java.util.Locale.US, "%.4f", targetLon)
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$latStr&longitude=$lonStr&current=temperature_2m,weather_code&current_weather=true&timezone=auto"
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "QuarrelAndroid/2.0.0")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val body = resp.body?.string() ?: return@runCatching null
                val root = JSONObject(body)
                val current = root.optJSONObject("current")
                val legacy = root.optJSONObject("current_weather")
                val temp = when {
                    current != null && current.has("temperature_2m") -> current.optDouble("temperature_2m", Double.NaN)
                    legacy != null -> legacy.optDouble("temperature", Double.NaN)
                    else -> Double.NaN
                }
                val code = when {
                    current != null && current.has("weather_code") -> current.optInt("weather_code", -1)
                    legacy != null -> legacy.optInt("weathercode", -1)
                    else -> -1
                }
                if (temp.isNaN()) return@runCatching null
                val icon = weatherCodeToEmoji(code)
                "$icon ${kotlin.math.round(temp).toInt()}°C"
            }
        }.getOrNull()
    }

    private fun weatherCodeToEmoji(code: Int): String = when (code) {
        0 -> "☀️"
        1, 2 -> "🌤️"
        3 -> "☁️"
        45, 48 -> "🌫️"
        51, 53, 55, 61, 63, 65, 80, 81, 82 -> "🌧️"
        71, 73, 75, 77, 85, 86 -> "❄️"
        95, 96, 99 -> "⛈️"
        else -> "🌡️"
    }
}
