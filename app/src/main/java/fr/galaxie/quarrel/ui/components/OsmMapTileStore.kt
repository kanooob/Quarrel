package fr.galaxie.quarrel.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Fetches and caches key-free OpenStreetMap Web Mercator tiles
 * (`tile.openstreetmap.org` + `tile.openstreetmap.fr` fallback) using OkHttp + LRU + disk cache.
 * Zero API keys required.
 */
object OsmMapTileStore {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val memoryCache = LruCache<String, ImageBitmap>(32)
    private val tileDecodeOptions = BitmapFactory.Options().apply {
        inPreferredConfig = Bitmap.Config.RGB_565
    }
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val downloadSemaphore = Semaphore(5)
    private val cleanedLegacyCache = AtomicBoolean(false)

    fun getOrFetchTile(
        context: Context,
        z: Int,
        x: Int,
        y: Int,
        onLoaded: () -> Unit
    ): ImageBitmap? {
        val key = "${z}_${x}_$y"
        memoryCache.get(key)?.let { return it }

        if (inFlight.add(key)) {
            val appContext = context.applicationContext
            scope.launch {
                try {
                    if (cleanedLegacyCache.compareAndSet(false, true)) {
                        runCatching {
                            File(appContext.cacheDir, "carto_dark_tiles").deleteRecursively()
                        }
                    }
                    val bmp = loadOrDownloadBitmap(appContext, z, x, y, key)
                    if (bmp != null) {
                        memoryCache.put(key, bmp.asImageBitmap())
                        onLoaded()
                    }
                } finally {
                    inFlight.remove(key)
                }
            }
        }
        return null
    }

    fun getCachedOnly(z: Int, x: Int, y: Int): ImageBitmap? {
        return memoryCache.get("${z}_${x}_$y")
    }

    private suspend fun loadOrDownloadBitmap(
        context: Context,
        z: Int,
        x: Int,
        y: Int,
        key: String
    ): Bitmap? {
        val cacheDir = File(context.cacheDir, "osm_map_tiles_v1").apply { mkdirs() }
        val diskFile = File(cacheDir, "$key.png")
        if (diskFile.exists() && diskFile.length() > 128L) {
            val decoded = runCatching {
                BitmapFactory.decodeFile(diskFile.absolutePath, tileDecodeOptions)
            }.getOrNull()
            if (decoded != null) return decoded
            diskFile.delete()
        }

        return downloadSemaphore.withPermit {
            val osmSub = listOf("a", "b", "c")[((x + y) and 3) % 3]
            val urls = listOf(
                "https://tile.openstreetmap.org/$z/$x/$y.png",
                "https://$osmSub.tile.openstreetmap.fr/osmfr/$z/$x/$y.png"
            )
            for (url in urls) {
                val bytes = runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "QuarrelAndroidApp/2.0.0 (https://openstreetmap.org)")
                        .get()
                        .build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val contentType = resp.header("Content-Type").orEmpty()
                        if (contentType.isNotBlank() && !contentType.startsWith("image/")) {
                            return@use null
                        }
                        resp.body?.bytes()
                    }
                }.getOrNull()

                if (bytes != null && bytes.size > 128) {
                    val bmp = runCatching {
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, tileDecodeOptions)
                    }.getOrNull()
                    if (bmp != null) {
                        runCatching { diskFile.writeBytes(bytes) }
                        return@withPermit bmp
                    }
                }
            }
            null
        }
    }
}
