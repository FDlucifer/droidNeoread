package xyz.lucifer11.neoread.ui.telemetry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.lucifer11.neoread.system.HardwareSnapshot
import xyz.lucifer11.neoread.ui.theme.CyberColors
import xyz.lucifer11.neoread.ui.theme.LocalReaderPalette
import java.util.Locale

/**
 * 8x8 Retro Pixel Art Bitmap Icons drawn razor-sharp in Compose Canvas.
 */
enum class PixelIconType(val rows: Array<String>) {
    CPU(
        arrayOf(
            "01010100",
            "11111110",
            "01000100",
            "11010110",
            "01010100",
            "11000110",
            "01111100",
            "01010100"
        )
    ),
    RAM(
        arrayOf(
            "00000000",
            "11111111",
            "10110111",
            "10110111",
            "11111111",
            "01010101",
            "01010101",
            "00000000"
        )
    ),
    THERM(
        arrayOf(
            "00111000",
            "00101000",
            "00101000",
            "00111000",
            "01111100",
            "01111100",
            "00111000",
            "00000000"
        )
    ),
    BATTERY(
        arrayOf(
            "00111100",
            "01111110",
            "01000010",
            "01011010",
            "01011010",
            "01011010",
            "01111110",
            "00000000"
        )
    ),
    SENSOR(
        arrayOf(
            "00111100",
            "01000010",
            "10011001",
            "10100101",
            "00011000",
            "00011000",
            "00111100",
            "01111110"
        )
    ),
    ROOT(
        arrayOf(
            "01001000",
            "11111110",
            "01001000",
            "01001000",
            "11111110",
            "01001000",
            "01001000",
            "00000000"
        )
    )
}

@Composable
fun PixelSpriteIcon(
    type: PixelIconType,
    tint: Color,
    size: Dp = 16.dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(size)) {
        val cell = this.size.minDimension / 8f
        type.rows.forEachIndexed { y, row ->
            row.forEachIndexed { x, ch ->
                if (ch == '1') {
                    drawRect(
                        color = tint,
                        topLeft = Offset(x * cell, y * cell),
                        size = Size(cell, cell)
                    )
                }
            }
        }
    }
}

/**
 * 8-bit Segmented Pixel LED Meter Bar ([████████░░░░]).
 */
@Composable
fun PixelMeterBar(
    fraction: Float,
    segments: Int = 16,
    activeColor: Color = CyberColors.Red,
    warnColor: Color = CyberColors.Warning,
    lowColor: Color = CyberColors.Success,
    useThermalRamp: Boolean = false,
    height: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val clamped = fraction.coerceIn(0f, 1f)
    val litCount = (clamped * segments).toInt().coerceIn(0, segments)

    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val gap = 2.dp.toPx()
        val segW = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(2f)
        for (i in 0 until segments) {
            val x = i * (segW + gap)
            val isLit = i < litCount
            val color = if (!isLit) {
                palette.border.copy(alpha = 0.55f)
            } else if (useThermalRamp) {
                val pos = i.toFloat() / segments.toFloat()
                when {
                    pos >= 0.72f -> activeColor
                    pos >= 0.45f -> warnColor
                    else -> lowColor
                }
            } else {
                activeColor
            }
            drawRect(
                color = color,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height)
            )
        }
    }
}

/**
 * Retro CRT 8-bit Stepped Pixel Oscilloscope / Sparkline with scanline grid.
 */
@Composable
fun PixelSparkline(
    values: List<Float>,
    minVal: Float = 0f,
    maxVal: Float = 100f,
    lineColor: Color = CyberColors.Red,
    height: Dp = 46.dp,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .background(palette.codeBg)
            .border(1.dp, palette.border)
    ) {
        // Horizontal retro CRT scanlines
        val scanRows = 5
        for (r in 1 until scanRows) {
            val y = size.height * r / scanRows
            drawLine(
                color = palette.border.copy(alpha = 0.45f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f
            )
        }

        if (values.isEmpty()) return@Canvas
        val range = (maxVal - minVal).coerceAtLeast(1f)
        val slots = 28
        val colW = size.width / slots
        val pxBlock = 3.dp.toPx()
        val offsetIdx = (slots - values.size).coerceAtLeast(0)

        values.forEachIndexed { idx, v ->
            val norm = ((v - minVal) / range).coerceIn(0f, 1f)
            val x = (offsetIdx + idx) * colW
            val barH = (norm * (size.height - 6f)).coerceAtLeast(pxBlock)
            val yTop = size.height - barH - 2f

            // Faint under-fill
            drawRect(
                color = lineColor.copy(alpha = 0.22f),
                topLeft = Offset(x + 1f, yTop),
                size = Size((colW - 2f).coerceAtLeast(2f), barH)
            )
            // Bright 8-bit pixel cap
            drawRect(
                color = lineColor,
                topLeft = Offset(x + 1f, yTop),
                size = Size((colW - 2f).coerceAtLeast(2f), pxBlock)
            )
        }
    }
}

/**
 * Ultra-compact Live Retro Pixel HUD Strip pinned below the 4dp Headband on main screens.
 * Tapping opens the full HW_MON Retro Pixel Cyberdeck telemetry view!
 */
@Composable
fun PixelHudTicker(
    hw: HardwareSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val tempColor = when {
        hw.peakTempC >= 52f -> CyberColors.Red
        hw.peakTempC >= 40f -> CyberColors.Warning
        else -> CyberColors.Success
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF070508))
            .border(1.dp, palette.border)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        PixelSpriteIcon(
            type = if (hw.isRootGranted) PixelIconType.ROOT else PixelIconType.CPU,
            tint = if (hw.isRootGranted) CyberColors.Red else CyberColors.Warning,
            size = 11.dp
        )
        Text(
            text = if (hw.isRootGranted) "UID:0" else "USR",
            color = if (hw.isRootGranted) CyberColors.Red else CyberColors.Warning,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp
        )
        Text(
            text = String.format(Locale.US, "CPU:%2.0f%%", hw.cpuUsagePercent),
            color = CyberColors.Info,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp
        )
        Text(
            text = String.format(Locale.US, "RAM:%.1f/%.0fG", hw.ramUsedMb / 1024f, hw.ramTotalMb / 1024f),
            color = CyberColors.NumberLiteral,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp
        )
        Text(
            text = String.format(Locale.US, "%.1f°C", hw.peakTempC),
            color = tempColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp
        )
        Text(
            text = "${hw.batteryPercent}%",
            color = CyberColors.Success,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp
        )
        hw.ambientLux?.let { lux ->
            Text(
                text = "${lux.toInt()}LX",
                color = palette.muted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Clip
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            text = "HW▶",
            color = palette.accentSoft,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp
        )
    }
}
