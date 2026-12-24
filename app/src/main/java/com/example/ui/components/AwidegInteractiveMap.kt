package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.LruCache
import androidx.annotation.VisibleForTesting
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.network.NetworkErrorReason
import com.example.data.network.NetworkFetchResult
import com.example.data.network.SafeHttpBitmapFetcher
import com.example.ui.theme.LocalSharedUiStrings
import com.example.ui.theme.MoroccanNavy
import com.example.ui.theme.MoroccanNavySurface
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeCobalt
import com.example.ui.theme.ZelligeCream
import com.example.ui.theme.ZelligeGold
import com.example.ui.theme.ZelligeTerracottaStart
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

data class MapPin(
    val id: String,
    val lat: Double,
    val lng: Double,
    val title: String,
    val subtitle: String? = null,
    val isSelected: Boolean = false
)

val LocalNetworkOnline = compositionLocalOf { true }

enum class TileLoadOutcome {
    CACHED,
    DOWNLOADED,
    SKIPPED_OFFLINE,
    SKIPPED_BACKOFF,
    IN_FLIGHT,
    FAILED
}

/**
 * Thread-safe slippy-tile loader and cache for OpenStreetMap / CartoDB tiles.
 * Short-circuits when offline, bounds retries with backoff to prevent loops,
 * and retries cleanly once connectivity is restored.
 */
object MapTileStore {
    private const val MAX_TILE_RETRIES = 3
    private val BACKOFF_MS = longArrayOf(0L, 2_000L, 6_000L)

    private data class RetryState(val attempts: Int, val nextRetryAtMillis: Long)

    private val cache = object : LruCache<String, ImageBitmap>(120) {}
    private val permanentlyFailed = Collections.synchronizedSet(mutableSetOf<String>())
    private val retryableFailures = ConcurrentHashMap<String, RetryState>()
    private val inFlight = Collections.synchronizedSet(mutableSetOf<String>())

    @Volatile
    private var clock: () -> Long = { System.currentTimeMillis() }

    @Volatile
    private var tileDownloader: (urlString: String, isOnline: Boolean) -> NetworkFetchResult<ImageBitmap> =
        { urlString, isOnline -> SafeHttpBitmapFetcher.fetchImageBitmap(urlString, isOnline = isOnline) }

    val revision = MutableStateFlow(0)
    val retryEpoch = MutableStateFlow(0)

    fun tileKey(z: Int, wrappedX: Int, y: Int, darkStyle: Boolean): String =
        "${if (darkStyle) "d" else "l"}_${z}_${wrappedX}_${y}"

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun hasFailure(key: String): Boolean =
        permanentlyFailed.contains(key) || retryableFailures.containsKey(key)

    fun onConnectivityRestored() {
        retryableFailures.clear()
        retryEpoch.value = retryEpoch.value + 1
    }

    fun retryFailedTiles() {
        retryableFailures.clear()
        permanentlyFailed.clear()
        retryEpoch.value = retryEpoch.value + 1
    }

    @VisibleForTesting
    fun resetForTesting(
        customDownloader: ((urlString: String, isOnline: Boolean) -> NetworkFetchResult<ImageBitmap>)? = null,
        customClock: () -> Long = { System.currentTimeMillis() }
    ) {
        cache.evictAll()
        permanentlyFailed.clear()
        retryableFailures.clear()
        inFlight.clear()
        clock = customClock
        tileDownloader = customDownloader ?: { urlString, isOnline ->
            SafeHttpBitmapFetcher.fetchImageBitmap(urlString, isOnline = isOnline)
        }
        revision.value = 0
        retryEpoch.value = 0
    }

    suspend fun ensureTile(
        z: Int,
        x: Int,
        y: Int,
        darkStyle: Boolean,
        isOnline: Boolean = true
    ): TileLoadOutcome {
        val maxTile = 1 shl z
        val wrappedX = ((x % maxTile) + maxTile) % maxTile
        if (y < 0 || y >= maxTile) return TileLoadOutcome.FAILED

        val key = tileKey(z, wrappedX, y, darkStyle)
        if (cache.get(key) != null) return TileLoadOutcome.CACHED
        if (!isOnline) return TileLoadOutcome.SKIPPED_OFFLINE
        if (permanentlyFailed.contains(key)) return TileLoadOutcome.FAILED

        val currentRetry = retryableFailures[key]
        if (currentRetry != null) {
            if (currentRetry.attempts >= MAX_TILE_RETRIES) return TileLoadOutcome.FAILED
            if (clock() < currentRetry.nextRetryAtMillis) return TileLoadOutcome.SKIPPED_BACKOFF
        }

        if (!inFlight.add(key)) return TileLoadOutcome.IN_FLIGHT

        return try {
            val result = withContext(Dispatchers.IO) {
                val primaryUrl = if (darkStyle) {
                    "https://basemaps.cartocdn.com/dark_all/$z/$wrappedX/$y@2x.png"
                } else {
                    "https://basemaps.cartocdn.com/rastertiles/voyager/$z/$wrappedX/$y@2x.png"
                }
                val primary = tileDownloader(primaryUrl, isOnline)
                if (primary is NetworkFetchResult.Success) {
                    primary
                } else if (primary is NetworkFetchResult.Failure && primary.reason == NetworkErrorReason.OFFLINE) {
                    primary
                } else {
                    tileDownloader("https://tile.openstreetmap.org/$z/$wrappedX/$y.png", isOnline)
                }
            }
            when (result) {
                is NetworkFetchResult.Success -> {
                    cache.put(key, result.data)
                    retryableFailures.remove(key)
                    permanentlyFailed.remove(key)
                    revision.value = revision.value + 1
                    TileLoadOutcome.DOWNLOADED
                }
                is NetworkFetchResult.Failure -> {
                    if (result.reason == NetworkErrorReason.OFFLINE) {
                        TileLoadOutcome.SKIPPED_OFFLINE
                    } else if (!result.retryable) {
                        permanentlyFailed.add(key)
                        retryableFailures.remove(key)
                        revision.value = revision.value + 1
                        TileLoadOutcome.FAILED
                    } else {
                        val nextAttempt = (currentRetry?.attempts ?: 0) + 1
                        val delayMs = BACKOFF_MS.getOrElse(nextAttempt) { BACKOFF_MS.last() }
                        retryableFailures[key] = RetryState(nextAttempt, clock() + delayMs)
                        revision.value = revision.value + 1
                        TileLoadOutcome.FAILED
                    }
                }
            }
        } finally {
            inFlight.remove(key)
        }
    }
}

private fun latToWorldY(lat: Double, worldPx: Double): Double {
    val clamped = lat.coerceIn(-85.0511, 85.0511)
    val rad = Math.toRadians(clamped)
    return ((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0) * worldPx
}

private fun lngToWorldX(lng: Double, worldPx: Double): Double {
    return ((lng + 180.0) / 360.0) * worldPx
}

private fun worldToLatLng(wx: Double, wy: Double, worldPx: Double): Pair<Double, Double> {
    val lng = ((wx / worldPx) * 360.0 - 180.0).coerceIn(-180.0, 180.0)
    val n = PI * (1.0 - 2.0 * (wy / worldPx))
    val lat = Math.toDegrees(atan(sinh(n))).coerceIn(-85.0511, 85.0511)
    return lat to lng
}

fun openExternalMaps(
    context: Context,
    lat: Double,
    lng: Double,
    label: String,
    isOnline: Boolean = true
): Boolean {
    val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})")
    val geoIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (geoIntent.resolveActivity(context.packageManager) != null) {
        return try {
            context.startActivity(geoIntent)
            true
        } catch (_: Exception) {
            false
        }
    }
    if (!isOnline) {
        return false
    }
    val webUri = Uri.parse("https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=16/$lat/$lng")
    val webIntent = Intent(Intent.ACTION_VIEW, webUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(webIntent)
        true
    } catch (_: Exception) {
        false
    }
}

@Composable
fun AwidegInteractiveMap(
    centerLat: Double,
    centerLng: Double,
    modifier: Modifier = Modifier,
    initialZoom: Float = 13.8f,
    routeStart: Pair<Double, Double>? = null,
    routeEnd: Pair<Double, Double>? = null,
    routeProgress: Float = 0f,
    routeStartLabel: String? = null,
    routeEndLabel: String? = null,
    pins: List<MapPin> = emptyList(),
    pickedLocation: Pair<Double, Double>? = null,
    allowExpand: Boolean = true,
    showNavigateButton: Boolean = true,
    navigateTarget: Triple<Double, Double, String>? = null,
    onMapTap: ((Double, Double) -> Unit)? = null,
    onPinClick: ((MapPin) -> Unit)? = null,
    onNoMapsApp: (() -> Unit)? = null,
    isOnline: Boolean = LocalNetworkOnline.current,
    onRetryTiles: () -> Unit = { MapTileStore.retryFailedTiles() },
    topOverlay: (@Composable () -> Unit)? = null,
    bottomOverlay: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val mStrings = LocalSharedUiStrings.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.45f
    var showFullscreen by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        InteractiveSlippyMapViewport(
            centerLat = centerLat,
            centerLng = centerLng,
            initialZoom = initialZoom,
            darkStyle = isDark,
            isOnline = isOnline,
            routeStart = routeStart,
            routeEnd = routeEnd,
            routeProgress = routeProgress,
            routeStartLabel = routeStartLabel,
            routeEndLabel = routeEndLabel,
            pins = pins,
            pickedLocation = pickedLocation,
            showExpandButton = allowExpand,
            showNavigateButton = showNavigateButton,
            onExpandClick = { showFullscreen = true },
            onRetryTiles = onRetryTiles,
            onNavigateClick = {
                val target = navigateTarget
                    ?: routeEnd?.let { Triple(it.first, it.second, routeEndLabel ?: "Destination") }
                    ?: pickedLocation?.let { Triple(it.first, it.second, "Delivery pin") }
                    ?: Triple(centerLat, centerLng, "Casablanca")
                if (!openExternalMaps(context, target.first, target.second, target.third, isOnline = isOnline)) {
                    onNoMapsApp?.invoke()
                }
            },
            onMapTap = onMapTap,
            onPinClick = onPinClick,
            topOverlay = topOverlay,
            bottomOverlay = bottomOverlay,
            modifier = Modifier.fillMaxSize()
        )
    }

    if (showFullscreen) {
        Dialog(
            onDismissRequest = { showFullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        color = MoroccanNavySurface,
                        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .statusBarsPadding()
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { showFullscreen = false }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = mStrings.close,
                                        tint = ZelligeCream
                                    )
                                }
                                Text(
                                    text = routeStartLabel ?: mStrings.mapViewLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = ZelligeCream,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "© OpenStreetMap",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZelligeArchGold,
                                modifier = Modifier.padding(end = 12.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        InteractiveSlippyMapViewport(
                            centerLat = centerLat,
                            centerLng = centerLng,
                            initialZoom = (initialZoom + 0.5f).coerceAtMost(17f),
                            darkStyle = isDark,
                            isOnline = isOnline,
                            routeStart = routeStart,
                            routeEnd = routeEnd,
                            routeProgress = routeProgress,
                            routeStartLabel = routeStartLabel,
                            routeEndLabel = routeEndLabel,
                            pins = pins,
                            pickedLocation = pickedLocation,
                            showExpandButton = false,
                            showNavigateButton = showNavigateButton,
                            onExpandClick = {},
                            onRetryTiles = onRetryTiles,
                            onNavigateClick = {
                                val target = navigateTarget
                                    ?: routeEnd?.let { Triple(it.first, it.second, routeEndLabel ?: "Destination") }
                                    ?: pickedLocation?.let { Triple(it.first, it.second, "Delivery pin") }
                                    ?: Triple(centerLat, centerLng, "Casablanca")
                                if (!openExternalMaps(context, target.first, target.second, target.third, isOnline = isOnline)) {
                                    onNoMapsApp?.invoke()
                                }
                            },
                            onMapTap = onMapTap,
                            onPinClick = onPinClick,
                            topOverlay = topOverlay,
                            bottomOverlay = bottomOverlay,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveSlippyMapViewport(
    centerLat: Double,
    centerLng: Double,
    initialZoom: Float,
    darkStyle: Boolean,
    isOnline: Boolean,
    routeStart: Pair<Double, Double>?,
    routeEnd: Pair<Double, Double>?,
    routeProgress: Float,
    routeStartLabel: String?,
    routeEndLabel: String?,
    pins: List<MapPin>,
    pickedLocation: Pair<Double, Double>?,
    showExpandButton: Boolean,
    showNavigateButton: Boolean,
    onExpandClick: () -> Unit,
    onRetryTiles: () -> Unit,
    onNavigateClick: () -> Unit,
    onMapTap: ((Double, Double) -> Unit)?,
    onPinClick: ((MapPin) -> Unit)?,
    topOverlay: (@Composable () -> Unit)?,
    bottomOverlay: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier
) {
    val mStrings = LocalSharedUiStrings.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    var mapLat by remember(centerLat, centerLng) { mutableDoubleStateOf(centerLat) }
    var mapLng by remember(centerLat, centerLng) { mutableDoubleStateOf(centerLng) }
    var zoom by remember(initialZoom) { mutableFloatStateOf(initialZoom.coerceIn(10f, 17.5f)) }

    var tileRevision by remember { mutableIntStateOf(0) }
    var tileRetryEpoch by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        MapTileStore.revision.collect { rev ->
            tileRevision = rev
        }
    }
    LaunchedEffect(Unit) {
        MapTileStore.retryEpoch.collect { epoch ->
            tileRetryEpoch = epoch
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = routeProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 850, easing = FastOutSlowInEasing),
        label = "mapRouteProgress"
    )
    val pulseTransition = rememberInfiniteTransition(label = "riderPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    val tileBasePx = with(density) { 256.dp.toPx().toDouble() }
    val tileZ = floor(zoom).toInt().coerceIn(4, 18)
    val worldPx = tileBasePx * 2.0.pow(zoom.toDouble())
    val effectiveTileSpan = worldPx / 2.0.pow(tileZ.toDouble())

    BoxWithConstraints(
        modifier = modifier
            .background(
                if (darkStyle) {
                    Brush.linearGradient(listOf(MoroccanNavy, MoroccanNavySurface))
                } else {
                    Brush.linearGradient(listOf(Color(0xFFF2ECE0), Color(0xFFE7DFCF)))
                }
            )
            .pointerInput(zoom, mapLat, mapLng) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    val currentWorldPx = tileBasePx * 2.0.pow(zoom.toDouble())
                    val cx = lngToWorldX(mapLng, currentWorldPx) - pan.x
                    val cy = latToWorldY(mapLat, currentWorldPx) - pan.y
                    val (newLat, newLng) = worldToLatLng(cx, cy, currentWorldPx)
                    mapLat = newLat
                    mapLng = newLng
                    if (gestureZoom != 1f) {
                        val deltaZoom = ln(gestureZoom.toDouble()) / ln(2.0)
                        zoom = (zoom + deltaZoom.toFloat()).coerceIn(10f, 17.5f)
                    }
                }
            }
            .pointerInput(zoom, mapLat, mapLng, pins, onMapTap, onPinClick) {
                detectTapGestures { tapOffset ->
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val curWorldPx = tileBasePx * 2.0.pow(zoom.toDouble())
                    val cwx = lngToWorldX(mapLng, curWorldPx)
                    val cwy = latToWorldY(mapLat, curWorldPx)

                    if (onPinClick != null && pins.isNotEmpty()) {
                        val hitThresholdPx = with(density) { 28.dp.toPx() }
                        val hit = pins.minByOrNull { pin ->
                            val sx = (lngToWorldX(pin.lng, curWorldPx) - cwx + w / 2.0).toFloat()
                            val sy = (latToWorldY(pin.lat, curWorldPx) - cwy + h / 2.0).toFloat()
                            val dx = sx - tapOffset.x
                            val dy = sy - tapOffset.y
                            dx * dx + dy * dy
                        }
                        if (hit != null) {
                            val sx = (lngToWorldX(hit.lng, curWorldPx) - cwx + w / 2.0).toFloat()
                            val sy = (latToWorldY(hit.lat, curWorldPx) - cwy + h / 2.0).toFloat()
                            val distSq = (sx - tapOffset.x) * (sx - tapOffset.x) +
                                (sy - tapOffset.y) * (sy - tapOffset.y)
                            if (distSq <= hitThresholdPx * hitThresholdPx) {
                                onPinClick(hit)
                                return@detectTapGestures
                            }
                        }
                    }

                    if (onMapTap != null) {
                        val tapWorldX = cwx + (tapOffset.x - w / 2.0)
                        val tapWorldY = cwy + (tapOffset.y - h / 2.0)
                        val (lat, lng) = worldToLatLng(tapWorldX, tapWorldY, curWorldPx)
                        onMapTap(lat, lng)
                    }
                }
            }
    ) {
        val viewportW = with(density) { maxWidth.toPx().toDouble() }
        val viewportH = with(density) { maxHeight.toPx().toDouble() }
        val centerWorldX = lngToWorldX(mapLng, worldPx)
        val centerWorldY = latToWorldY(mapLat, worldPx)

        val minTileX = floor((centerWorldX - viewportW / 2.0) / effectiveTileSpan).toInt()
        val maxTileX = floor((centerWorldX + viewportW / 2.0) / effectiveTileSpan).toInt()
        val minTileY = floor((centerWorldY - viewportH / 2.0) / effectiveTileSpan).toInt().coerceAtLeast(0)
        val maxTileY = floor((centerWorldY + viewportH / 2.0) / effectiveTileSpan).toInt()
            .coerceAtMost((1 shl tileZ) - 1)

        // Prefetch visible OpenStreetMap / Carto tiles asynchronously when online
        LaunchedEffect(tileZ, minTileX, maxTileX, minTileY, maxTileY, darkStyle, isOnline, tileRetryEpoch) {
            if (!isOnline) return@LaunchedEffect
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    scope.launch {
                        MapTileStore.ensureTile(tileZ, tx, ty, darkStyle, isOnline = true)
                    }
                }
            }
        }

        val maxTileCount = 1 shl tileZ
        val hasFailedVisibleTile = remember(
            tileZ, minTileX, maxTileX, minTileY, maxTileY, darkStyle, tileRevision, tileRetryEpoch
        ) {
            var anyFailed = false
            for (tx in minTileX..maxTileX) {
                val wrappedX = ((tx % maxTileCount) + maxTileCount) % maxTileCount
                for (ty in minTileY..maxTileY) {
                    val key = MapTileStore.tileKey(tileZ, wrappedX, ty, darkStyle)
                    if (MapTileStore.get(key) == null && MapTileStore.hasFailure(key)) {
                        anyFailed = true
                        break
                    }
                }
                if (anyFailed) break
            }
            anyFailed
        }

        // 1. Tile + Fallback Vector Canvas + Delivery Route Path
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read tileRevision to ensure redraw whenever a tile completes loading
            val revCheck = tileRevision
            if (revCheck < 0) return@Canvas

            val w = size.width.toDouble()
            val h = size.height.toDouble()
            val gridColor = if (darkStyle) ZelligeCobalt.copy(alpha = 0.28f) else Color(0xFFD5CCB9)

            // Subtle base cartographic grid underneath tiles while tiles load
            for (tx in minTileX..maxTileX) {
                val screenX = (tx * effectiveTileSpan - centerWorldX + w / 2.0).toFloat()
                drawLine(gridColor, Offset(screenX, 0f), Offset(screenX, size.height), strokeWidth = 1.dp.toPx())
            }
            for (ty in minTileY..maxTileY) {
                val screenY = (ty * effectiveTileSpan - centerWorldY + h / 2.0).toFloat()
                drawLine(gridColor, Offset(0f, screenY), Offset(size.width, screenY), strokeWidth = 1.dp.toPx())
            }

            // Render cached slippy tiles aligned by Web Mercator coordinates
            for (tx in minTileX..maxTileX) {
                val wrappedX = ((tx % maxTileCount) + maxTileCount) % maxTileCount
                for (ty in minTileY..maxTileY) {
                    val key = MapTileStore.tileKey(tileZ, wrappedX, ty, darkStyle)
                    val img = MapTileStore.get(key) ?: continue
                    val left = (tx * effectiveTileSpan - centerWorldX + w / 2.0).roundToInt()
                    val top = (ty * effectiveTileSpan - centerWorldY + h / 2.0).roundToInt()
                    val right = ((tx + 1) * effectiveTileSpan - centerWorldX + w / 2.0).roundToInt()
                    val bottom = ((ty + 1) * effectiveTileSpan - centerWorldY + h / 2.0).roundToInt()
                    drawImage(
                        image = img,
                        dstOffset = IntOffset(left, top),
                        dstSize = IntSize((right - left).coerceAtLeast(1), (bottom - top).coerceAtLeast(1))
                    )
                }
            }

            // Draw live delivery route & animated rider marker if provided
            if (routeStart != null && routeEnd != null) {
                val sx = (lngToWorldX(routeStart.second, worldPx) - centerWorldX + w / 2.0).toFloat()
                val sy = (latToWorldY(routeStart.first, worldPx) - centerWorldY + h / 2.0).toFloat()
                val ex = (lngToWorldX(routeEnd.second, worldPx) - centerWorldX + w / 2.0).toFloat()
                val ey = (latToWorldY(routeEnd.first, worldPx) - centerWorldY + h / 2.0).toFloat()

                val start = Offset(sx, sy)
                val end = Offset(ex, ey)
                val mid = Offset((sx + ex) / 2f, (sy + ey) / 2f)
                val dx = ex - sx
                val dy = ey - sy
                // Slight road curve offset perpendicular to vector
                val ctrl = Offset(mid.x - dy * 0.22f, mid.y + dx * 0.22f)

                val fullPath = Path().apply {
                    moveTo(start.x, start.y)
                    quadraticTo(ctrl.x, ctrl.y, end.x, end.y)
                }
                drawPath(
                    path = fullPath,
                    color = ZelligeArchGold.copy(alpha = 0.55f),
                    style = Stroke(
                        width = 4.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                    )
                )

                val t = animatedProgress
                val completedPath = Path().apply {
                    moveTo(start.x, start.y)
                    val steps = 24
                    for (s in 1..steps) {
                        val st = (s / steps.toFloat()) * t
                        val omt = 1f - st
                        val px = omt * omt * start.x + 2 * omt * st * ctrl.x + st * st * end.x
                        val py = omt * omt * start.y + 2 * omt * st * ctrl.y + st * st * end.y
                        lineTo(px, py)
                    }
                }
                drawPath(
                    path = completedPath,
                    color = ZelligeTerracottaStart,
                    style = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round)
                )

                val omt = 1f - t
                val riderPos = Offset(
                    x = omt * omt * start.x + 2 * omt * t * ctrl.x + t * t * end.x,
                    y = omt * omt * start.y + 2 * omt * t * ctrl.y + t * t * end.y
                )

                // Restaurant origin pin
                drawCircle(color = ZelligeArchGold, radius = 11.dp.toPx(), center = start)
                drawCircle(color = MoroccanNavy, radius = 5.5.dp.toPx(), center = start)

                // Customer dropoff pin
                drawCircle(color = ZelligeCream, radius = 11.dp.toPx(), center = end)
                drawCircle(color = ZelligeCobalt, radius = 5.5.dp.toPx(), center = end)

                // Animated pulsing rider pin
                drawCircle(
                    color = ZelligeTerracottaStart.copy(alpha = 0.28f),
                    radius = (18.dp.toPx()) * pulseScale,
                    center = riderPos
                )
                drawCircle(color = Color.White, radius = 12.dp.toPx(), center = riderPos)
                drawCircle(color = ZelligeTerracottaStart, radius = 9.dp.toPx(), center = riderPos)
                drawCircle(color = ZelligeArchGold, radius = 3.5.dp.toPx(), center = riderPos)
            }

            // Draw picked address location pin (if any)
            if (pickedLocation != null) {
                val px = (lngToWorldX(pickedLocation.second, worldPx) - centerWorldX + w / 2.0).toFloat()
                val py = (latToWorldY(pickedLocation.first, worldPx) - centerWorldY + h / 2.0).toFloat()
                val pos = Offset(px, py)
                drawCircle(
                    color = ZelligeTerracottaStart.copy(alpha = 0.25f),
                    radius = 20.dp.toPx() * pulseScale,
                    center = pos
                )
                drawCircle(color = Color.White, radius = 12.dp.toPx(), center = pos)
                drawCircle(color = ZelligeTerracottaStart, radius = 9.dp.toPx(), center = pos)
            }
        }

        // 2. Render interactive Restaurant Pins as Compose Badges
        pins.forEach { pin ->
            val sx = (lngToWorldX(pin.lng, worldPx) - centerWorldX + viewportW / 2.0).toFloat()
            val sy = (latToWorldY(pin.lat, worldPx) - centerWorldY + viewportH / 2.0).toFloat()
            if (sx in -120f..(viewportW.toFloat() + 120f) && sy in -120f..(viewportH.toFloat() + 120f)) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (pin.isSelected) ZelligeTerracottaStart else MoroccanNavySurface.copy(alpha = 0.94f),
                    border = BorderStroke(
                        1.5.dp,
                        if (pin.isSelected) Color.White else ZelligeArchGold.copy(alpha = 0.7f)
                    ),
                    shadowElevation = 6.dp,
                    onClick = { onPinClick?.invoke(pin) },
                    modifier = Modifier.offset {
                        IntOffset((sx - 56f).roundToInt(), (sy - 36f).roundToInt())
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Restaurant,
                            contentDescription = pin.title,
                            tint = if (pin.isSelected) Color.White else ZelligeArchGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = pin.title.take(14),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 3. Top overlay (e.g., restaurant chip + progress badge)
        if (topOverlay != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
            ) {
                topOverlay()
            }
        }

        // 4. Floating Map Controls (Zoom +, Zoom -, Recenter, Expand, Navigate)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.End
        ) {
            MapRoundControlButton(
                icon = Icons.Filled.Add,
                contentDescription = "Zoom in",
                onClick = { zoom = (zoom + 0.8f).coerceAtMost(17.5f) }
            )
            MapRoundControlButton(
                icon = Icons.Filled.Remove,
                contentDescription = "Zoom out",
                onClick = { zoom = (zoom - 0.8f).coerceAtLeast(10f) }
            )
            MapRoundControlButton(
                icon = Icons.Filled.MyLocation,
                contentDescription = mStrings.recenterMap,
                onClick = {
                    mapLat = centerLat
                    mapLng = centerLng
                    zoom = initialZoom.coerceIn(10f, 17.5f)
                }
            )
            if (showExpandButton) {
                MapRoundControlButton(
                    icon = Icons.Filled.Fullscreen,
                    contentDescription = mStrings.expandMap,
                    onClick = onExpandClick
                )
            }
        }

        // 5. Bottom area: offline/tile status + optional Navigate button + attribution + caller bottomOverlay
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!isOnline) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MoroccanNavySurface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.55f)),
                    modifier = Modifier.testTag("map_offline_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudOff,
                            contentDescription = mStrings.mapOfflineFallback,
                            tint = StatusWarning,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = mStrings.mapOfflineFallback,
                            style = MaterialTheme.typography.labelSmall,
                            color = ZelligeCream,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (hasFailedVisibleTile) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MoroccanNavySurface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                    onClick = onRetryTiles,
                    modifier = Modifier.testTag("map_tile_retry_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = mStrings.retryLabel,
                            tint = ZelligeArchGold,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = "${mStrings.mapTilesUnavailable} • ${mStrings.retryLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = ZelligeCream,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (bottomOverlay != null) {
                bottomOverlay()
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    if (routeEndLabel != null) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MoroccanNavySurface.copy(alpha = 0.92f),
                            border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f)),
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocationOn,
                                    contentDescription = null,
                                    tint = ZelligeTerracottaStart,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = routeEndLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ZelligeCream,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MoroccanNavySurface.copy(alpha = 0.72f)
                        ) {
                            Text(
                                text = "© OpenStreetMap",
                                style = MaterialTheme.typography.labelSmall,
                                color = ZelligeCream.copy(alpha = 0.85f),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    if (showNavigateButton) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = ZelligeGold,
                            onClick = onNavigateClick
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Directions,
                                    contentDescription = mStrings.openInMaps,
                                    tint = MoroccanNavy,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = mStrings.openInMaps,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MoroccanNavy
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapRoundControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MoroccanNavySurface.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.35f)),
        shadowElevation = 4.dp,
        onClick = onClick,
        modifier = Modifier.size(34.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = ZelligeCream,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
