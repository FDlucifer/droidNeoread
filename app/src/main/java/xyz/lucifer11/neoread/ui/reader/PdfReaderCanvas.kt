package xyz.lucifer11.neoread.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette
import kotlin.math.abs

/**
 * Hardware-fast supersampled PDF viewport featuring:
 *  - True Left-Swipe (next page) & Right-Swipe (previous page) gesture with live slide preview
 *  - 2-finger pinch-to-zoom (1x..4x) & smooth pan when zoomed
 *  - Double-tap zoom toggle + left/right edge tap paging + center HUD toggle
 *  - Smart luminance-aware high-contrast obsidian dark mode (never blinds you by inverting dark covers)
 */
@Composable
fun PdfReaderCanvas(
    bitmap: Bitmap?,
    applyNightFilter: Boolean,
    onWidthMeasured: (Int) -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onTapCenter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var swipePreviewX by remember(bitmap) { mutableFloatStateOf(0f) }

    val shouldInvert = remember(bitmap, applyNightFilter, palette.isDark) {
        applyNightFilter && palette.isDark && bitmap != null && !bitmap.isRecycled && isBrightPage(bitmap)
    }

    // High-contrast crisp obsidian dark inversion: bright white paper -> #0E0A10, black text -> bright #F2E4E9!
    val nightFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -0.92f, 0f, 0f, 0f, 246f,
                    0f, -0.92f, 0f, 0f, 234f,
                    0f, 0f, -0.92f, 0f, 240f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
            .onSizeChanged { size -> onWidthMeasured(size.width) }
            .pointerInput(bitmap) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var totalDragX = 0f
                    var totalDragY = 0f
                    var multiTouch = false

                    do {
                        val event = awaitPointerEvent()
                        val pointersDown = event.changes.count { it.pressed }
                        if (pointersDown >= 2) {
                            multiTouch = true
                            swipePreviewX = 0f
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (scale * zoomChange).coerceIn(1f, 4.5f)
                            scale = nextScale
                            offset = if (nextScale > 1.02f) {
                                val maxX = (size.width * (nextScale - 1f)) / 2f
                                val maxY = (size.height * (nextScale - 1f)) / 2f
                                Offset(
                                    (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                )
                            } else {
                                Offset.Zero
                            }
                            event.changes.forEach { it.consume() }
                        } else if (pointersDown == 1 && !multiTouch) {
                            val pan = event.calculatePan()
                            if (pan != Offset.Zero) {
                                totalDragX += pan.x
                                totalDragY += pan.y
                                if (scale > 1.05f) {
                                    val maxX = (size.width * (scale - 1f)) / 2f
                                    val maxY = (size.height * (scale - 1f)) / 2f
                                    offset = Offset(
                                        (offset.x + pan.x).coerceIn(-maxX, maxX),
                                        (offset.y + pan.y).coerceIn(-maxY, maxY)
                                    )
                                    event.changes.forEach { it.consume() }
                                } else if (abs(totalDragX) > 16f && abs(totalDragX) > abs(totalDragY) * 1.15f) {
                                    swipePreviewX = (totalDragX * 0.35f).coerceIn(-160f, 160f)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    if (!multiTouch && scale <= 1.05f && abs(totalDragX) > 85f && abs(totalDragX) > abs(totalDragY) * 1.2f) {
                        swipePreviewX = 0f
                        if (totalDragX < 0f) onNextPage() else onPrevPage()
                    } else {
                        swipePreviewX = 0f
                    }
                }
            }
            .pointerInput(bitmap) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.2f
                        }
                    },
                    onTap = { pos ->
                        if (scale > 1.1f) {
                            onTapCenter()
                        } else {
                            val ratio = pos.x / size.width.coerceAtLeast(1).toFloat()
                            when {
                                ratio < 0.22f -> onPrevPage()
                                ratio > 0.78f -> onNextPage()
                                else -> onTapCenter()
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (bitmap == null || bitmap.isRecycled) {
            Text(
                text = "[ RENDERING HD PDF PAGE... ]",
                color = palette.accentSoft,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp
            )
        } else {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "PDF Page",
                contentScale = ContentScale.Fit,
                filterQuality = FilterQuality.High,
                colorFilter = if (shouldInvert) nightFilter else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp)
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x + swipePreviewX,
                        translationY = offset.y
                    )
            )
        }
    }
}

private fun isBrightPage(bitmap: Bitmap): Boolean {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 4 || h <= 4) return true
    var sumLuma = 0L
    var count = 0
    val steps = 4
    for (iy in 1..steps) {
        val y = (h * iy) / (steps + 1)
        for (ix in 1..steps) {
            val x = (w * ix) / (steps + 1)
            val px = bitmap.getPixel(x, y)
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            sumLuma += (r * 299 + g * 587 + b * 114) / 1000
            count++
        }
    }
    return count == 0 || (sumLuma / count) >= 135
}
