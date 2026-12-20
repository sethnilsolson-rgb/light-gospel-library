package com.thelightphone.gospellibrary.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.thelightphone.gospellibrary.data.SheetMusicReflowAnalyzer
import com.thelightphone.gospellibrary.data.SheetMusicStrip
import com.thelightphone.gospellibrary.data.SheetMusicViewMode
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeColors
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val MIN_SHEET_ZOOM = 1.0f
internal const val MAX_SHEET_ZOOM = 3.5f

private val SHEET_DARK_INVERT_FILTER = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
    )
)

/**
 * Displays crisp auto-cropped vector-rendered hymn sheet music with smart barline-aligned
 * Reflow Zoom (2× half-systems & 3× measure groups that fit 100% of screen width for pure
 * vertical scrolling while singing), Fit (1×), and optional free 2D Pan mode, plus pure-black
 * AMOLED inversion (or Paper mode) and double-tap full-screen toggle.
 */
@Composable
internal fun HymnSheetMusicViewer(
    pages: List<Bitmap>,
    isLoading: Boolean,
    errorMessage: String?,
    paperMode: Boolean,
    isFullScreen: Boolean,
    viewMode: SheetMusicViewMode,
    onViewModeChange: (SheetMusicViewMode) -> Unit,
    zoomScale: Float,
    onZoomScaleChange: (Float) -> Unit,
    scrollState: ScrollState,
    prevLabel: String?,
    nextLabel: String?,
    onPrevHymn: (() -> Unit)?,
    onNextHymn: (() -> Unit)?,
    onSingleTap: () -> Unit = {},
    onDoubleTap: () -> Unit,
    onRetry: () -> Unit,
    onSwitchToLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LightThemeTokens.colors
    val isDarkTheme = colors == LightThemeColors.Dark
    val useInvert = isDarkTheme && !paperMode
    val surfaceBg = if (paperMode) Color.White else colors.background
    val inkColor = if (paperMode) Color.Black else colors.content
    val density = LocalDensity.current

    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var panX by remember { mutableFloatStateOf(0f) }

    // Cache computed reflow strips per (pages, splitsPerSystem) on background dispatcher
    var reflowStrips by remember(pages, viewMode.reflowSplitsPerSystem) {
        mutableStateOf<List<SheetMusicStrip>?>(null)
    }

    LaunchedEffect(pages, viewMode) {
        if (viewMode.isReflow && pages.isNotEmpty()) {
            val splits = viewMode.reflowSplitsPerSystem
            reflowStrips = withContext(Dispatchers.Default) {
                SheetMusicReflowAnalyzer.analyzePages(pages, splits)
            }
        } else {
            reflowStrips = null
        }
    }

    // Preserve approximate vertical reading position when switching between Fit / 2× / 3× / Pan
    var lastScrollFraction by remember(pages) { mutableFloatStateOf(0f) }
    var previousMode by remember(pages) { mutableStateOf(viewMode) }

    LaunchedEffect(scrollState, viewMode) {
        snapshotFlow {
            val maxV = scrollState.maxValue
            if (viewMode == previousMode && maxV > 0) {
                (scrollState.value.toFloat() / maxV.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
        }.collect { frac ->
            if (frac != null) {
                lastScrollFraction = frac
            }
        }
    }

    LaunchedEffect(viewMode, reflowStrips) {
        if (viewMode != previousMode) {
            if (viewMode.isReflow && reflowStrips == null) return@LaunchedEffect
            val targetFraction = lastScrollFraction
            previousMode = viewMode
            if (targetFraction > 0.01f) {
                withFrameNanos { }
                val settledMax = withTimeoutOrNull(600L) {
                    snapshotFlow { scrollState.maxValue }.first { it > 0 }
                } ?: scrollState.maxValue
                if (settledMax > 0) {
                    scrollState.scrollTo((targetFraction * settledMax).roundToInt().coerceIn(0, settledMax))
                }
            }
        }
    }

    LaunchedEffect(viewMode, zoomScale, viewportWidthPx) {
        if (viewMode != SheetMusicViewMode.PAN || zoomScale <= 1.02f) {
            panX = 0f
        } else {
            val maxPan = (viewportWidthPx * (zoomScale - 1f) / 2f).coerceAtLeast(0f)
            panX = panX.coerceIn(-maxPan, maxPan)
        }
    }

    when {
        isLoading && pages.isEmpty() -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(colors.background),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    LightText(
                        text = "Loading sheet music...",
                        variant = LightTextVariant.Subheading,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    LightText(
                        text = "Saved permanently offline after first view",
                        variant = LightTextVariant.Detail,
                        lighten = true,
                        align = TextAlign.Center,
                    )
                }
            }
        }

        errorMessage != null && pages.isEmpty() -> {
            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(colors.background),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    LightText(
                        text = errorMessage,
                        variant = LightTextVariant.Paragraph,
                        align = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = colors.content.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(4.dp),
                                )
                                .lightClickable { onRetry() }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            LightText(text = "Retry", variant = LightTextVariant.Detail)
                        }
                        Box(
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = colors.content.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(4.dp),
                                )
                                .lightClickable { onSwitchToLyrics() }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            LightText(text = "Lyrics", variant = LightTextVariant.Detail)
                        }
                    }
                }
            }
        }

        else -> {
            val isPanMode = viewMode == SheetMusicViewMode.PAN
            val currentZoom = if (isPanMode) zoomScale.coerceIn(MIN_SHEET_ZOOM, MAX_SHEET_ZOOM) else 1.0f
            val currentViewportW = viewportWidthPx
            val imageBitmaps = remember(pages) {
                pages.map { it.asImageBitmap() }
            }

            Box(
                modifier = modifier
                    .fillMaxSize()
                    .background(surfaceBg)
                    .clipToBounds()
                    .onSizeChanged { viewportWidthPx = it.width }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { onSingleTap() },
                            onDoubleTap = { onDoubleTap() },
                        )
                    }
                    .pointerInput(viewMode, currentZoom, currentViewportW) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var workingScale = currentZoom
                            var workingPanX = panX
                            var isPinching = false
                            var cumulativePinch = 1.0f
                            var steppedThisGesture = false

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 0) break

                                if (pressedCount >= 2) {
                                    isPinching = true
                                    val zoomChange = event.calculateZoom()
                                    val pan = event.calculatePan()

                                    if (isPanMode) {
                                        val newScale = (workingScale * zoomChange)
                                            .coerceIn(MIN_SHEET_ZOOM, MAX_SHEET_ZOOM)
                                        val clampedScale = if (newScale < 1.04f) 1.0f else newScale
                                        val maxPan = (currentViewportW * (clampedScale - 1f) / 2f).coerceAtLeast(0f)
                                        workingScale = clampedScale
                                        workingPanX = if (clampedScale <= 1.02f) {
                                            0f
                                        } else {
                                            (workingPanX + pan.x).coerceIn(-maxPan, maxPan)
                                        }
                                        onZoomScaleChange(workingScale)
                                        panX = workingPanX
                                        if (abs(pan.y) > 0.5f) {
                                            scrollState.dispatchRawDelta(-pan.y)
                                        }
                                    } else if (!steppedThisGesture) {
                                        // In Fit / Reflow modes, pinch smoothly steps between Fit <-> 2× <-> 3×
                                        // so the sheet music always stays fitted & vertically scrollable!
                                        cumulativePinch *= zoomChange
                                        if (cumulativePinch >= 1.24f) {
                                            val next = when (viewMode) {
                                                SheetMusicViewMode.FIT -> SheetMusicViewMode.REFLOW_2X
                                                SheetMusicViewMode.REFLOW_2X -> SheetMusicViewMode.REFLOW_3X
                                                else -> viewMode
                                            }
                                            if (next != viewMode) {
                                                onViewModeChange(next)
                                            }
                                            steppedThisGesture = true
                                        } else if (cumulativePinch <= 0.80f) {
                                            val prev = when (viewMode) {
                                                SheetMusicViewMode.REFLOW_3X -> SheetMusicViewMode.REFLOW_2X
                                                SheetMusicViewMode.REFLOW_2X -> SheetMusicViewMode.FIT
                                                else -> viewMode
                                            }
                                            if (prev != viewMode) {
                                                onViewModeChange(prev)
                                            }
                                            steppedThisGesture = true
                                        }
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (isPanMode && workingScale > 1.02f && !isPinching) {
                                    val change = event.changes.firstOrNull { it.pressed } ?: break
                                    val delta = change.positionChange()
                                    if (abs(delta.x) > 0.5f || abs(delta.y) > 0.5f) {
                                        val maxPan = (currentViewportW * (workingScale - 1f) / 2f).coerceAtLeast(0f)
                                        workingPanX = (workingPanX + delta.x).coerceIn(-maxPan, maxPan)
                                        panX = workingPanX
                                        if (abs(delta.y) > 0.5f) {
                                            scrollState.dispatchRawDelta(-delta.y)
                                        }
                                        change.consume()
                                    }
                                }
                            }
                        }
                    },
            ) {
                val baseWidthDp = if (viewportWidthPx > 0) {
                    with(density) { viewportWidthPx.toDp() }
                } else {
                    360.dp
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(modifier = Modifier.height(if (isFullScreen) 8.dp else 4.dp))

                    val activeStrips = reflowStrips
                    if (viewMode.isReflow && activeStrips != null) {
                        val contentPadPx = with(density) { 4.dp.toPx() }
                        val usableWidthPx = (viewportWidthPx.toFloat() - contentPadPx * 2f).coerceAtLeast(100f)

                        activeStrips.forEachIndexed { idx, strip ->
                            val img = imageBitmaps.getOrNull(strip.pageIndex) ?: return@forEachIndexed
                            if (idx > 0) {
                                when {
                                    strip.isSystemStart -> {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        HorizontalDivider(
                                            color = inkColor.copy(alpha = 0.14f),
                                            thickness = 0.5.dp,
                                            modifier = Modifier.padding(horizontal = 12.dp),
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                    strip.isContinuation -> {
                                        Spacer(modifier = Modifier.height(4.dp))
                                    }
                                    else -> {
                                        Spacer(modifier = Modifier.height(8.dp))
                                    }
                                }
                            }

                            val scale = usableWidthPx / strip.virtualWidthPx.coerceAtLeast(1).toFloat()
                            val drawWidthPx = (strip.srcWidth * scale).roundToInt().coerceAtLeast(1)
                            val drawHeightPx = (strip.srcHeight * scale).roundToInt().coerceAtLeast(1)
                            val stripHeightDp = with(density) { drawHeightPx.toDp() }
                            val filter = if (useInvert) SHEET_DARK_INVERT_FILTER else null
                            val continuationAccent = inkColor.copy(alpha = 0.28f)

                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(stripHeightDp),
                            ) {
                                val offsetX = if (strip.isFullWidthBlock) {
                                    ((size.width - drawWidthPx) / 2f).roundToInt().coerceAtLeast(0)
                                } else {
                                    contentPadPx.roundToInt()
                                }
                                drawImage(
                                    image = img,
                                    srcOffset = IntOffset(strip.srcLeft, strip.srcTop),
                                    srcSize = IntSize(strip.srcWidth, strip.srcHeight),
                                    dstOffset = IntOffset(offsetX, 0),
                                    dstSize = IntSize(drawWidthPx, drawHeightPx),
                                    colorFilter = filter,
                                    filterQuality = FilterQuality.High,
                                )
                                // Subtle left continuation bar so your eye instantly links halves of the same line
                                if (strip.isContinuation) {
                                    val barW = 2.dp.toPx()
                                    val insetY = size.height * 0.14f
                                    drawRect(
                                        color = continuationAccent,
                                        topLeft = Offset(0f, insetY),
                                        size = Size(barW, size.height - insetY * 2f),
                                    )
                                }
                            }
                        }
                    } else {
                        val scaledWidthDp = baseWidthDp * currentZoom
                        pages.forEachIndexed { idx, bmp ->
                            val img = imageBitmaps.getOrNull(idx) ?: return@forEachIndexed
                            val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1).toFloat()
                            val scaledHeightDp = scaledWidthDp * aspect
                            Image(
                                bitmap = img,
                                contentDescription = "Sheet music page ${idx + 1}",
                                contentScale = ContentScale.FillBounds,
                                colorFilter = if (useInvert) SHEET_DARK_INVERT_FILTER else null,
                                modifier = Modifier
                                    .requiredWidth(scaledWidthDp)
                                    .height(scaledHeightDp)
                                    .graphicsLayer {
                                        translationX = panX
                                    },
                            )
                            if (idx < pages.lastIndex) {
                                Spacer(modifier = Modifier.height(6.dp))
                            }
                        }
                    }

                    if (!isFullScreen && (onPrevHymn != null || onNextHymn != null)) {
                        val sidePadDp = 1.5f.gridUnitsAsDp()
                        Spacer(modifier = Modifier.height(14.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = sidePadDp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (onPrevHymn != null) {
                                LightText(
                                    text = "← ${prevLabel ?: "Prev"}",
                                    variant = LightTextVariant.Detail,
                                    color = inkColor.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .lightClickable { onPrevHymn() },
                                )
                            } else {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                if (onNextHymn != null) {
                                    LightText(
                                        text = "${nextLabel ?: "Next"} →",
                                        variant = LightTextVariant.Detail,
                                        color = inkColor.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.lightClickable { onNextHymn() },
                                    )
                                }
                            }
                        }
                    } else {
                        Spacer(modifier = Modifier.height(18.dp))
                    }
                }
            }
        }
    }
}
