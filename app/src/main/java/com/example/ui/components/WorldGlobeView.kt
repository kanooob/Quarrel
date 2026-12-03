package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.ui.theme.CyberEmerald
import com.example.ui.theme.OlivePrimary
import com.example.ui.theme.OlivePrimaryLight
import com.example.ui.theme.SnapYellow
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

data class GlobePin(
    val id: String,
    val name: String,
    val avatarPath: String? = null,
    val lat: Double,
    val lon: Double,
    val label: String = "",
    val activityText: String = "",
    val isMe: Boolean = false
)

private data class ProjectedPoint(val x: Float, val y: Float, val z: Float)

private const val MIN_ZOOM = 0.8f
private const val MAX_ZOOM = 18.0f

// Dark-mode color matrix (luminance inversion + 180° hue rotation) for standard OSM tiles
private val DARK_OSM_COLOR_FILTER = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            0.528f, -1.316f, -0.132f, 0f, 248f,
            -0.392f, -0.396f, -0.132f, 0f, 248f,
            -0.392f, -1.316f, 0.788f, 0f, 248f,
            0f, 0f, 0f, 1f, 0f
        )
    )
)

private fun wrapLonDeg(deg: Double): Double {
    var d = deg % 360.0
    if (d > 180.0) d -= 360.0
    if (d < -180.0) d += 360.0
    return d
}

private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

private fun latToMercatorNormY(latDeg: Double): Double {
    val clamped = latDeg.coerceIn(-85.0511, 85.0511)
    val rad = Math.toRadians(clamped)
    return (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0
}

private fun mercatorNormYToLat(normY: Double): Double {
    val clamped = normY.coerceIn(0.005, 0.995)
    val n = PI - 2.0 * PI * clamped
    return Math.toDegrees(atan(sinh(n)))
}

private fun projectGlobeOnly(
    latDeg: Double,
    lonDeg: Double,
    centerLatDeg: Float,
    centerLonDeg: Float,
    cx: Float,
    cy: Float,
    radius: Float
): ProjectedPoint {
    val phi = Math.toRadians(latDeg)
    val lambda = Math.toRadians(lonDeg)
    val phi0 = Math.toRadians(centerLatDeg.toDouble())
    val lambda0 = Math.toRadians(centerLonDeg.toDouble())

    val dLon = lambda - lambda0
    val cosPhi = cos(phi)
    val sinPhi = sin(phi)
    val cosPhi0 = cos(phi0)
    val sinPhi0 = sin(phi0)
    val cosDLon = cos(dLon)

    val ox = cx + (radius * cosPhi * sin(dLon)).toFloat()
    val oy = cy - (radius * (cosPhi0 * sinPhi - sinPhi0 * cosPhi * cosDLon)).toFloat()
    val oz = (sinPhi0 * sinPhi + cosPhi0 * cosPhi * cosDLon).toFloat()
    return ProjectedPoint(ox, oy, oz)
}

private fun projectMercator(
    latDeg: Double,
    lonDeg: Double,
    centerLatDeg: Float,
    centerLonDeg: Float,
    cx: Float,
    cy: Float,
    worldPx: Double
): Offset {
    val centerWorldX = ((centerLonDeg + 180.0) / 360.0) * worldPx
    val centerWorldY = latToMercatorNormY(centerLatDeg.toDouble()) * worldPx

    val ptWorldX = ((lonDeg + 180.0) / 360.0) * worldPx
    val ptWorldY = latToMercatorNormY(latDeg) * worldPx

    var dx = ptWorldX - centerWorldX
    if (dx > worldPx / 2.0) dx -= worldPx
    if (dx < -worldPx / 2.0) dx += worldPx
    val dy = ptWorldY - centerWorldY
    return Offset(cx + dx.toFloat(), cy + dy.toFloat())
}

private val WORLD_CONTINENTS: List<List<Pair<Double, Double>>> = listOf(
    listOf(
        -168.0 to 65.5, -162.0 to 70.5, -140.0 to 70.0, -125.0 to 71.0, -95.0 to 73.0,
        -80.0 to 70.0, -64.0 to 62.0, -55.0 to 52.0, -60.0 to 46.0, -70.0 to 42.0,
        -76.0 to 35.0, -81.0 to 25.0, -83.0 to 29.0, -90.0 to 29.0, -97.0 to 26.0,
        -96.0 to 19.0, -87.0 to 21.0, -84.0 to 10.0, -78.0 to 8.5, -80.0 to 8.0,
        -86.0 to 11.0, -93.0 to 15.0, -105.0 to 20.0, -112.0 to 28.0, -117.0 to 32.5,
        -124.0 to 40.0, -124.5 to 48.0, -135.0 to 57.0, -150.0 to 60.0, -165.0 to 60.0
    ),
    listOf(
        -78.0 to 9.0, -72.0 to 12.0, -62.0 to 10.5, -50.0 to 1.0, -35.0 to -6.0,
        -38.5 to -13.0, -41.0 to -22.0, -48.0 to -27.0, -53.5 to -34.0, -58.0 to -38.0,
        -65.0 to -43.0, -68.0 to -52.0, -73.0 to -54.0, -75.0 to -46.0, -71.5 to -33.0,
        -70.5 to -18.0, -77.0 to -12.0, -81.0 to -5.0, -79.5 to 2.0
    ),
    listOf(
        -9.5 to 37.0, -9.0 to 43.0, -2.0 to 43.5, -4.5 to 48.0, 2.0 to 51.0,
        8.5 to 54.0, 10.5 to 57.5, 5.0 to 60.5, 14.0 to 68.0, 28.0 to 71.0,
        32.0 to 69.0, 42.0 to 66.0, 60.0 to 68.0, 58.0 to 52.0, 44.0 to 44.0,
        38.0 to 45.0, 29.0 to 41.0, 23.0 to 38.0, 19.0 to 40.0, 16.0 to 38.0,
        12.5 to 42.0, 9.0 to 44.5, 3.0 to 43.0, -5.5 to 36.0
    ),
    listOf(-5.5 to 50.0, 1.8 to 51.2, 1.5 to 53.0, -2.0 to 57.5, -6.0 to 58.2, -5.5 to 54.0),
    listOf(
        -17.5 to 14.7, -13.0 to 28.0, -6.0 to 35.8, 10.5 to 37.0, 12.0 to 33.0,
        25.0 to 31.5, 32.5 to 31.2, 39.0 to 21.0, 43.5 to 12.5, 51.3 to 11.8,
        49.0 to 5.0, 41.0 to -2.0, 40.5 to -11.0, 35.0 to -20.0, 32.5 to -26.0,
        28.0 to -33.0, 18.4 to -34.4, 15.0 to -26.0, 12.0 to -16.0, 12.2 to -6.0,
        9.3 to 4.0, 3.0 to 6.4, -8.0 to 4.5, -13.5 to 8.5
    ),
    listOf(49.3 to -12.0, 50.4 to -15.5, 47.5 to -25.0, 44.0 to -25.2, 43.5 to -20.0, 46.5 to -15.0),
    listOf(
        29.0 to 41.0, 41.0 to 41.5, 49.0 to 37.0, 55.0 to 25.0, 59.5 to 22.0,
        44.0 to 13.0, 35.0 to 29.0, 36.0 to 37.0, 42.0 to 43.0, 58.0 to 52.0,
        60.0 to 68.0, 72.0 to 73.0, 105.0 to 77.0, 140.0 to 73.0, 175.0 to 66.0,
        162.0 to 59.0, 142.0 to 54.0, 135.0 to 44.0, 129.0 to 35.0, 122.0 to 37.0,
        122.0 to 31.0, 114.0 to 22.2, 109.0 to 20.0, 109.0 to 12.0, 103.8 to 1.3,
        98.5 to 8.0, 96.0 to 16.5, 90.0 to 22.0, 80.0 to 13.0, 77.5 to 8.1,
        72.8 to 19.0, 68.0 to 23.5, 62.0 to 25.0, 56.5 to 27.0, 49.0 to 30.0
    ),
    listOf(130.5 to 31.5, 136.0 to 34.0, 140.8 to 36.0, 141.5 to 41.2, 145.0 to 43.5, 141.5 to 45.2, 139.5 to 40.0, 132.0 to 35.0),
    listOf(
        114.0 to -22.0, 122.0 to -17.0, 131.0 to -12.0, 136.5 to -12.3, 141.5 to -16.0,
        142.5 to -10.8, 146.0 to -17.0, 153.5 to -28.0, 150.0 to -37.5, 144.5 to -38.5,
        138.0 to -35.5, 131.0 to -31.8, 121.8 to -34.0, 115.0 to -34.2, 115.8 to -32.0
    ),
    listOf(-44.0 to 60.0, -52.0 to 68.0, -68.0 to 76.5, -35.0 to 83.0, -18.0 to 77.0, -22.0 to 70.0, -38.0 to 65.0)
)

@Composable
fun WorldGlobeView(
    pins: List<GlobePin>,
    focusLat: Double? = null,
    focusLon: Double? = null,
    onPinClick: (GlobePin) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val tileDisplayPx = with(density) { 256.dp.toPx() }

    var centerLon by remember { mutableFloatStateOf((focusLon ?: 2.35).toFloat()) }
    var centerLat by remember { mutableFloatStateOf((focusLat ?: 46.5).toFloat()) }
    var zoom by remember { mutableFloatStateOf(1.1f) }
    var tileReloadTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(focusLat, focusLon) {
        if (focusLat != null && focusLon != null) {
            centerLat = focusLat.toFloat().coerceIn(-82f, 82f)
            centerLon = focusLon.toFloat()
            if (zoom < 4.5f) {
                zoom = 5.5f
            }
        }
    }

    val mapBlend = ((zoom - 1.75f) / 0.65f).coerceIn(0f, 1f)
    val globeAlpha = 1f - mapBlend
    val mercatorWorldPx = tileDisplayPx.toDouble() * 2.0.pow(zoom.toDouble().coerceIn(2.0, MAX_ZOOM.toDouble()))

    val edgeSwipeMarginPx = with(density) { 48.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(tileDisplayPx, edgeSwipeMarginPx) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    val startInEdgeZone = firstDown.position.x < edgeSwipeMarginPx ||
                        firstDown.position.x > (size.width - edgeSwipeMarginPx)
                    var pastTouchSlop = false
                    var panAccum = Offset.Zero
                    var zoomAccum = 1f
                    val touchSlop = viewConfiguration.touchSlop

                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.any { it.isConsumed }) break

                        val pressedCount = event.changes.count { it.pressed }
                        if (startInEdgeZone && pressedCount < 2) {
                            // Allow HorizontalPager tab swipe when dragging from screen edges
                            continue
                        }

                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        if (!pastTouchSlop) {
                            zoomAccum *= zoomChange
                            panAccum += panChange
                            val centroidSize = event.calculateCentroidSize(useCurrent = false)
                            val zoomMotion = kotlin.math.abs(1f - zoomAccum) * centroidSize
                            val panMotion = panAccum.getDistance()
                            if (zoomMotion > touchSlop || panMotion > touchSlop) {
                                pastTouchSlop = true
                            }
                        }

                        if (pastTouchSlop) {
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                val nextZoom = (zoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
                                zoom = nextZoom
                                if (nextZoom >= 2.0f) {
                                    val worldPx = tileDisplayPx.toDouble() * 2.0.pow(nextZoom.toDouble())
                                    centerLon = wrapLonDeg(centerLon - (panChange.x / worldPx) * 360.0).toFloat()
                                    val nextNormY = (latToMercatorNormY(centerLat.toDouble()) - (panChange.y / worldPx))
                                        .coerceIn(0.01, 0.99)
                                    centerLat = mercatorNormYToLat(nextNormY).coerceIn(-83.0, 83.0).toFloat()
                                } else {
                                    val sensitivity = 0.28f / nextZoom.coerceAtLeast(0.7f)
                                    centerLon = wrapLonDeg((centerLon - panChange.x * sensitivity).toDouble()).toFloat()
                                    centerLat = (centerLat + panChange.y * sensitivity).coerceIn(-80f, 80f)
                                }
                            }
                            event.changes.forEach { change ->
                                if (change.positionChanged()) {
                                    change.consume()
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        zoom = if (zoom < 2.2f) 4.5f else (zoom + 2.5f).coerceAtMost(MAX_ZOOM)
                    }
                )
            }
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val cx = widthPx / 2f
        val cy = heightPx / 2f
        val globeRadius = (minOf(widthPx, heightPx) * 0.43f) * zoom.coerceAtMost(2.4f)

        // Read tick so Canvas invalidates whenever new dark map tiles finish loading
        @Suppress("UNUSED_VARIABLE")
        val tick = tileReloadTick

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(color = Color(0xFF090B10))

            // 1. Key-free OpenStreetMap tiles (dark-styled) when zoomed in (zoom >= 1.75)
            if (mapBlend > 0.01f) {
                val tileZ = floor(zoom.coerceIn(2.0f, MAX_ZOOM)).toInt()
                val numTiles = 1 shl tileZ
                val tileDrawSize = tileDisplayPx * 2.0.pow((zoom - tileZ).toDouble()).toFloat()
                val totalWorldPx = tileDrawSize.toDouble() * numTiles

                val centerWorldX = ((centerLon + 180.0) / 360.0) * totalWorldPx
                val centerWorldY = latToMercatorNormY(centerLat.toDouble()) * totalWorldPx
                val topLeftWorldX = centerWorldX - cx
                val topLeftWorldY = centerWorldY - cy

                val minTx = floor(topLeftWorldX / tileDrawSize).toInt() - 1
                val maxTx = ceil((topLeftWorldX + widthPx) / tileDrawSize).toInt()
                val minTy = floor(topLeftWorldY / tileDrawSize).toInt().coerceAtLeast(0)
                val maxTy = ceil((topLeftWorldY + heightPx) / tileDrawSize).toInt().coerceAtMost(numTiles - 1)

                val drawSizeInt = ceil(tileDrawSize.toDouble()).toInt().coerceAtLeast(1)

                for (ty in minTy..maxTy) {
                    for (rawTx in minTx..maxTx) {
                        val tx = ((rawTx % numTiles) + numTiles) % numTiles
                        val dstX = (rawTx * tileDrawSize - topLeftWorldX).roundToInt()
                        val dstY = (ty * tileDrawSize - topLeftWorldY).roundToInt()

                        val tileBmp = OsmMapTileStore.getOrFetchTile(
                            context = context,
                            z = tileZ,
                            x = tx,
                            y = ty,
                            onLoaded = { tileReloadTick++ }
                        )
                        if (tileBmp != null) {
                            drawImage(
                                image = tileBmp,
                                dstOffset = IntOffset(dstX, dstY),
                                dstSize = IntSize(drawSizeInt + 1, drawSizeInt + 1),
                                alpha = mapBlend,
                                colorFilter = DARK_OSM_COLOR_FILTER
                            )
                        } else if (tileZ > 2) {
                            // Draw crisp parent quadrant while sharp zoom tile downloads
                            val pZ = tileZ - 1
                            val pTx = tx shr 1
                            val pTy = ty shr 1
                            val parentBmp = OsmMapTileStore.getCachedOnly(pZ, pTx, pTy)
                            if (parentBmp != null) {
                                val halfW = parentBmp.width / 2
                                val halfH = parentBmp.height / 2
                                val srcX = if ((tx and 1) == 1) halfW else 0
                                val srcY = if ((ty and 1) == 1) halfH else 0
                                drawImage(
                                    image = parentBmp,
                                    srcOffset = IntOffset(srcX, srcY),
                                    srcSize = IntSize(halfW, halfH),
                                    dstOffset = IntOffset(dstX, dstY),
                                    dstSize = IntSize(drawSizeInt + 1, drawSizeInt + 1),
                                    alpha = mapBlend,
                                    colorFilter = DARK_OSM_COLOR_FILTER
                                )
                            }
                        }
                    }
                }
            }

            // 2. Dark 3D interactive globe at wide zoom
            if (globeAlpha > 0.01f) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            CyberEmerald.copy(alpha = 0.16f * globeAlpha),
                            Color.Transparent
                        ),
                        center = Offset(cx, cy),
                        radius = globeRadius * 1.18f
                    ),
                    radius = globeRadius * 1.18f,
                    center = Offset(cx, cy)
                )

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF152A2C).copy(alpha = globeAlpha),
                            Color(0xFF0C1A1C).copy(alpha = globeAlpha),
                            Color(0xFF070D11).copy(alpha = globeAlpha)
                        ),
                        center = Offset(cx - globeRadius * 0.25f, cy - globeRadius * 0.28f),
                        radius = globeRadius * 1.3f
                    ),
                    radius = globeRadius,
                    center = Offset(cx, cy)
                )

                for (lat in -60..60 step 30) {
                    val p = Path()
                    var started = false
                    for (lon in -180..180 step 8) {
                        val pt = projectGlobeOnly(lat.toDouble(), lon.toDouble(), centerLat, centerLon, cx, cy, globeRadius)
                        if (pt.z >= 0f) {
                            if (!started) {
                                p.moveTo(pt.x, pt.y)
                                started = true
                            } else {
                                p.lineTo(pt.x, pt.y)
                            }
                        } else {
                            started = false
                        }
                    }
                    drawPath(
                        path = p,
                        color = (if (lat == 0) CyberEmerald.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.08f))
                            .copy(alpha = (if (lat == 0) 0.28f else 0.08f) * globeAlpha),
                        style = Stroke(width = if (lat == 0) 2.0f else 1.0f)
                    )
                }

                for (lon in -150..180 step 30) {
                    val p = Path()
                    var started = false
                    for (lat in -82..82 step 6) {
                        val pt = projectGlobeOnly(lat.toDouble(), lon.toDouble(), centerLat, centerLon, cx, cy, globeRadius)
                        if (pt.z >= 0f) {
                            if (!started) {
                                p.moveTo(pt.x, pt.y)
                                started = true
                            } else {
                                p.lineTo(pt.x, pt.y)
                            }
                        } else {
                            started = false
                        }
                    }
                    drawPath(
                        path = p,
                        color = Color.White.copy(alpha = 0.08f * globeAlpha),
                        style = Stroke(width = 1.0f)
                    )
                }

                for (continent in WORLD_CONTINENTS) {
                    val poly = Path()
                    var anyVisible = false
                    var started = false
                    for ((lon, lat) in continent) {
                        val pt = projectGlobeOnly(lat, lon, centerLat, centerLon, cx, cy, globeRadius)
                        val renderPt = if (pt.z >= 0f) {
                            anyVisible = true
                            pt
                        } else {
                            val dx = pt.x - cx
                            val dy = pt.y - cy
                            val dist = hypot(dx, dy).coerceAtLeast(1f)
                            ProjectedPoint(cx + dx / dist * globeRadius, cy + dy / dist * globeRadius, 0f)
                        }
                        if (!started) {
                            poly.moveTo(renderPt.x, renderPt.y)
                            started = true
                        } else {
                            poly.lineTo(renderPt.x, renderPt.y)
                        }
                    }
                    poly.close()
                    if (anyVisible) {
                        drawPath(
                            path = poly,
                            color = OlivePrimary.copy(alpha = 0.72f * globeAlpha)
                        )
                        drawPath(
                            path = poly,
                            color = OlivePrimaryLight.copy(alpha = 0.85f * globeAlpha),
                            style = Stroke(width = 1.6f)
                        )
                    }
                }

                drawCircle(
                    color = CyberEmerald.copy(alpha = 0.4f * globeAlpha),
                    radius = globeRadius,
                    center = Offset(cx, cy),
                    style = Stroke(width = 2.4f)
                )
            }
        }

        // 3. Friend & self pins smoothly projected across globe <-> OpenStreetMap
        val pinSizePx = with(density) { 46.dp.toPx() }
        pins.forEach { pin ->
            val globePt = projectGlobeOnly(pin.lat, pin.lon, centerLat, centerLon, cx, cy, globeRadius)
            val mercPt = projectMercator(pin.lat, pin.lon, centerLat, centerLon, cx, cy, mercatorWorldPx)

            val drawX = lerpFloat(globePt.x, mercPt.x, mapBlend)
            val drawY = lerpFloat(globePt.y, mercPt.y, mapBlend)
            val visible = (globePt.z > 0.05f || mapBlend > 0.45f) &&
                drawX in -60f..(widthPx + 60f) &&
                drawY in -60f..(heightPx + 60f)

            if (visible) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (drawX - pinSizePx / 2f).roundToInt(),
                                y = (drawY - pinSizePx / 2f).roundToInt()
                            )
                        }
                        .clickable { onPinClick(pin) }
                ) {
                    Surface(
                        shape = CircleShape,
                        border = BorderStroke(
                            2.5.dp,
                            if (pin.isMe) SnapYellow else CyberEmerald
                        ),
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = 6.dp
                    ) {
                        Box(modifier = Modifier.padding(2.dp)) {
                            PeerAvatar(
                                name = pin.name,
                                peerId = pin.id,
                                size = 36.dp,
                                avatarPath = pin.avatarPath
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.78f)
                    ) {
                        Text(
                            text = if (pin.isMe) "Moi" else pin.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (pin.isMe) SnapYellow else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // Attribution + Zoom badge (bottom-start)
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.65f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 14.dp)
        ) {
            Text(
                text = if (zoom >= 2.0f) {
                    "Carte • © OpenStreetMap"
                } else {
                    "Globe • Zoome pour la carte"
                },
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        // Deep Zoom Controls (up to street-level Z=18)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(
                onClick = {
                    zoom = if (zoom < 2.0f) {
                        (zoom * 1.45f).coerceAtMost(MAX_ZOOM)
                    } else {
                        (zoom + 1.5f).coerceAtMost(MAX_ZOOM)
                    }
                },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                    .minimumInteractiveComponentSize()
                    .testTag("map_zoom_in_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Zoom avant", tint = SnapYellow)
            }
            IconButton(
                onClick = {
                    zoom = if (zoom > 3.5f) {
                        (zoom - 1.5f).coerceAtLeast(MIN_ZOOM)
                    } else {
                        (zoom / 1.45f).coerceAtLeast(MIN_ZOOM)
                    }
                },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                    .minimumInteractiveComponentSize()
                    .testTag("map_zoom_out_button")
            ) {
                Icon(Icons.Filled.Remove, contentDescription = "Zoom arrière", tint = Color.White)
            }
        }
    }
}
