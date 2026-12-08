package fr.galaxie.quarrel.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class PhotoFilter(
    val id: String,
    val label: String,
    val badgeColor: Color,
    val matrixValues: FloatArray
) {
    ORIGINAL(
        id = "original",
        label = "Original",
        badgeColor = Color(0xFF94A3B8),
        matrixValues = floatArrayOf(
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    CYBER_NEON(
        id = "cyber",
        label = "Cyber Néon",
        badgeColor = Color(0xFF00D4FF),
        matrixValues = floatArrayOf(
            1.15f, 0f, 0.12f, 0f, -8f,
            0f, 1.25f, 0.15f, 0f, 6f,
            0.12f, 0.15f, 1.35f, 0f, 18f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    VINTAGE_98(
        id = "vintage",
        label = "Vintage 98",
        badgeColor = Color(0xFFFFB84D),
        matrixValues = floatArrayOf(
            1.1f, 0.12f, 0f, 0f, 12f,
            0.05f, 1.0f, 0.05f, 0f, 8f,
            0f, 0.1f, 0.8f, 0f, 15f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    GLITCH_VHS(
        id = "vhs",
        label = "VHS Glitch",
        badgeColor = Color(0xFFFF3E6C),
        matrixValues = floatArrayOf(
            1.22f, 0.05f, 0.08f, 0f, -6f,
            0.04f, 0.96f, 0.04f, 0f, 4f,
            0.14f, 0.02f, 1.25f, 0f, 12f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    CINEMA_VIGNETTE(
        id = "cinema",
        label = "Cinéma",
        badgeColor = Color(0xFFEAB308),
        matrixValues = floatArrayOf(
            1.08f, 0.04f, 0f, 0f, -10f,
            0.02f, 1.02f, 0.02f, 0f, -8f,
            0f, 0.06f, 0.92f, 0f, -4f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    THERMIQUE(
        id = "thermal",
        label = "Thermique",
        badgeColor = Color(0xFFF97316),
        matrixValues = floatArrayOf(
            1.5f, -0.3f, 0.1f, 0f, 20f,
            -0.2f, 1.1f, 0.4f, 0f, -15f,
            0.2f, -0.4f, 1.4f, 0f, 30f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    PIXEL_ART(
        id = "pixel",
        label = "Pixel Retro",
        badgeColor = Color(0xFFA855F7),
        matrixValues = floatArrayOf(
            1.15f, 0f, 0f, 0f, 4f,
            0f, 1.15f, 0f, 0f, 4f,
            0f, 0f, 1.15f, 0f, 4f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    NOIR_BLANC(
        id = "bw",
        label = "Noir & Blanc",
        badgeColor = Color(0xFFE2E8F0),
        matrixValues = floatArrayOf(
            0.38f, 0.72f, 0.12f, 0f, -15f,
            0.38f, 0.72f, 0.12f, 0f, -15f,
            0.38f, 0.72f, 0.12f, 0f, -15f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    SEPIA_DORE(
        id = "sepia",
        label = "Sépia",
        badgeColor = Color(0xFFD97706),
        matrixValues = floatArrayOf(
            0.393f, 0.769f, 0.189f, 0f, 8f,
            0.349f, 0.686f, 0.168f, 0f, 4f,
            0.272f, 0.534f, 0.131f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    EMERAUDE(
        id = "emerald",
        label = "Émeraude",
        badgeColor = Color(0xFF10F2A4),
        matrixValues = floatArrayOf(
            0.85f, 0.05f, 0f, 0f, -6f,
            0.05f, 1.25f, 0.08f, 0f, 12f,
            0.05f, 0.12f, 1.05f, 0f, 6f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    CREPUSCULE(
        id = "sunset",
        label = "Crépuscule",
        badgeColor = Color(0xFFFF6B6B),
        matrixValues = floatArrayOf(
            1.28f, 0.1f, 0f, 0f, 16f,
            0.04f, 0.92f, 0.06f, 0f, -4f,
            0.12f, 0f, 1.15f, 0f, 10f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    POLAIRE(
        id = "arctic",
        label = "Polaire",
        badgeColor = Color(0xFF60A5FA),
        matrixValues = floatArrayOf(
            0.88f, 0f, 0.08f, 0f, 0f,
            0.04f, 1.05f, 0.12f, 0f, 8f,
            0.1f, 0.12f, 1.3f, 0f, 22f,
            0f, 0f, 0f, 1f, 0f
        )
    );

    fun toComposeColorFilter(): ColorFilter {
        return ColorFilter.colorMatrix(
            androidx.compose.ui.graphics.ColorMatrix(matrixValues)
        )
    }
}

object PhotoProcessor {
    fun rotateAndScaleBitmap(
        source: Bitmap,
        rotationDegrees: Float,
        mirrorHorizontally: Boolean = false,
        maxDimension: Int = 1080
    ): Bitmap {
        val matrix = Matrix().apply {
            if (rotationDegrees != 0f) postRotate(rotationDegrees)
            if (mirrorHorizontally) postScale(-1f, 1f)
        }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        val longest = maxOf(rotated.width, rotated.height)
        if (longest <= maxDimension) return rotated
        val scale = maxDimension.toFloat() / longest.toFloat()
        val targetW = (rotated.width * scale).toInt().coerceAtLeast(1)
        val targetH = (rotated.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(rotated, targetW, targetH, true).also {
            if (rotated != source) rotated.recycle()
        }
    }

    private fun computeInSampleSize(rawWidth: Int, rawHeight: Int, maxDimension: Int): Int {
        if (rawWidth <= 0 || rawHeight <= 0 || maxDimension <= 0) return 1
        var inSampleSize = 1
        val maxRaw = maxOf(rawWidth, rawHeight)
        while ((maxRaw / inSampleSize) > maxDimension * 2) {
            inSampleSize *= 2
        }
        return inSampleSize.coerceAtLeast(1)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDimension || maxDimension <= 0) return bitmap
        val scale = maxDimension.toFloat() / longest.toFloat()
        val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true).also {
            if (it != bitmap) bitmap.recycle()
        }
    }

    fun decodeSampledBitmapFromBytes(
        bytes: ByteArray,
        maxDimension: Int = 1280,
        preferRgb565: Boolean = true
    ): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        return scaleDownIfNeeded(decoded, maxDimension)
    }

    fun decodeSampledBitmapFromFile(
        path: String,
        maxDimension: Int = 1280,
        preferRgb565: Boolean = true
    ): Bitmap? {
        if (path.isBlank()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
        return scaleDownIfNeeded(decoded, maxDimension)
    }

    fun decodeSampledBitmapFromUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = 1280,
        preferRgb565: Boolean = true
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = if (preferRgb565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        } ?: return null
        return scaleDownIfNeeded(decoded, maxDimension)
    }

    fun applyFilterAndEncodeJpeg(
        source: Bitmap,
        filter: PhotoFilter,
        includeSnapTimeStamp: Boolean,
        weatherBadgeText: String? = null,
        lensStickerBitmap: Bitmap? = null,
        quality: Int = 82
    ): ByteArray {
        val baseBitmap = if (filter == PhotoFilter.PIXEL_ART) {
            val tinyW = (source.width / 16).coerceAtLeast(24)
            val tinyH = (source.height / 16).coerceAtLeast(24)
            val tiny = Bitmap.createScaledBitmap(source, tinyW, tinyH, false)
            Bitmap.createScaledBitmap(tiny, source.width, source.height, false).also {
                tiny.recycle()
            }
        } else source

        val output = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (filter != PhotoFilter.ORIGINAL) {
                colorFilter = ColorMatrixColorFilter(ColorMatrix(filter.matrixValues))
            }
        }
        canvas.drawBitmap(baseBitmap, 0f, 0f, paint)
        if (baseBitmap != source) {
            baseBitmap.recycle()
        }

        if (filter == PhotoFilter.GLITCH_VHS) {
            drawVhsScanlines(canvas, source.width, source.height)
        }
        if (filter == PhotoFilter.CINEMA_VIGNETTE || filter == PhotoFilter.VINTAGE_98) {
            drawVignette(canvas, source.width, source.height)
        }

        if (lensStickerBitmap != null) {
            val stickerSize = (minOf(source.width, source.height) * 0.22f).coerceIn(72f, 220f)
            val left = source.width - stickerSize - (source.width * 0.06f)
            val top = source.height * 0.08f
            val dest = RectF(left, top, left + stickerSize, top + stickerSize)
            canvas.drawBitmap(lensStickerBitmap, null, dest, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }

        if (includeSnapTimeStamp) {
            val label = SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date())
            drawBadgePill(canvas, source.width, source.height, label, yRatio = 0.14f)
        }

        if (!weatherBadgeText.isNullOrBlank()) {
            val yRatio = if (includeSnapTimeStamp) 0.23f else 0.14f
            drawBadgePill(canvas, source.width, source.height, weatherBadgeText, yRatio = yRatio)
        }

        val stream = ByteArrayOutputStream()
        output.compress(Bitmap.CompressFormat.JPEG, quality, stream)
        output.recycle()
        return stream.toByteArray()
    }

    private fun drawVhsScanlines(canvas: Canvas, width: Int, height: Int) {
        val linePaint = Paint().apply {
            color = android.graphics.Color.argb(38, 0, 240, 255)
            strokeWidth = (height / 240f).coerceAtLeast(1.5f)
        }
        val step = (height / 55).coerceAtLeast(6)
        var y = 0
        while (y < height) {
            canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), linePaint)
            y += step
        }
    }

    private fun drawVignette(canvas: Canvas, width: Int, height: Int) {
        val radius = maxOf(width, height) * 0.72f
        val gradient = RadialGradient(
            width / 2f,
            height / 2f,
            radius,
            intArrayOf(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.argb(40, 0, 0, 0),
                android.graphics.Color.argb(155, 0, 0, 0)
            ),
            floatArrayOf(0.45f, 0.78f, 1.0f),
            Shader.TileMode.CLAMP
        )
        val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = gradient
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignettePaint)
    }

    private fun drawBadgePill(canvas: Canvas, width: Int, height: Int, text: String, yRatio: Float) {
        val textSize = (width * 0.052f).coerceIn(26f, 60f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            this.textSize = textSize
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val textWidth = textPaint.measureText(text)
        val padH = textSize * 0.65f
        val padV = textSize * 0.38f
        val pillWidth = textWidth + padH * 2
        val pillHeight = textSize + padV * 2
        val cx = width / 2f
        val cy = height * yRatio

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(150, 11, 17, 30)
        }
        val rect = RectF(
            cx - pillWidth / 2f,
            cy - pillHeight / 2f,
            cx + pillWidth / 2f,
            cy + pillHeight / 2f
        )
        canvas.drawRoundRect(rect, pillHeight / 2f, pillHeight / 2f, bgPaint)
        val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, baseline, textPaint)
    }
}
