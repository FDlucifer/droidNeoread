package xyz.lucifer11.neoread.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/**
 * Exact 4dp signature top headband from lucifer11.xyz:
 * linear-gradient(90deg, #3e1823 0 72%, #ae394f 72% 92%, #f36a78 92% 100%)
 */
@Composable
fun CyberHeadband(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(
                Brush.horizontalGradient(
                    0.0f to CyberColors.HeadbandStart,
                    0.72f to CyberColors.HeadbandStart,
                    0.721f to CyberColors.HeadbandMid,
                    0.92f to CyberColors.HeadbandMid,
                    0.921f to CyberColors.HeadbandEnd,
                    1.0f to CyberColors.HeadbandEnd
                )
            )
    )
}

/**
 * Ambient Gargantua black-hole accretion glow & subtle obsidian horizon matching lucifer11.xyz.
 */
@Composable
fun GargantuaAmbientBackdrop(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    if (!enabled || !palette.isDark) {
        Box(modifier = modifier.fillMaxSize().background(palette.bg))
        return
    }
    val transition = rememberInfiniteTransition(label = "gargantua_breath")
    val breath by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath_alpha"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        // Base obsidian void
        drawRect(color = palette.bg)

        // Subtle crimson radial city/horizon glow at upper right (matching body::before)
        val cx = size.width * 0.84f
        val cy = size.height * 0.13f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    CyberColors.HorizonGlow.copy(alpha = 0.34f * breath),
                    CyberColors.HorizonMid.copy(alpha = 0.25f),
                    Color.Transparent
                ),
                center = Offset(cx, cy),
                radius = size.width * 0.62f
            ),
            radius = size.width * 0.62f,
            center = Offset(cx, cy)
        )

        // Minimalist Gargantua photon ring + inclined accretion disk
        val lensR = size.minDimension * 0.13f
        // Outer accretion halo
        drawOval(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0xFFFF9157).copy(alpha = 0.26f * breath),
                    CyberColors.Red.copy(alpha = 0.42f * breath),
                    Color(0xFFFF9157).copy(alpha = 0.20f * breath),
                    Color.Transparent
                ),
                startX = cx - lensR * 2.1f,
                endX = cx + lensR * 2.1f
            ),
            topLeft = Offset(cx - lensR * 2.0f, cy - lensR * 0.34f),
            size = Size(lensR * 4.0f, lensR * 0.68f),
            style = Stroke(width = 3.5f)
        )
        // Photon ring
        drawCircle(
            color = CyberColors.RedLight.copy(alpha = 0.28f * breath),
            radius = lensR * 0.72f,
            center = Offset(cx, cy),
            style = Stroke(width = 1.8f)
        )
        // Event horizon shadow core (#060408)
        drawCircle(
            color = Color(0xFF060408),
            radius = lensR * 0.62f,
            center = Offset(cx, cy)
        )
    }
}

enum class CrtIntensity {
    /** Full retro CRT monitor feel on navigation chrome, Vault, HW_MON, AI Terminal. */
    CHROME,
    /** Center-protected ultra-light CRT pass in Reader so text glyphs keep 100% razor sharpness. */
    READER_SAFE
}

/**
 * Dynamic Retro CRT Grain Noise + Animated Rolling Scanlines Overlay.
 * Pure visual pass (zero blur, zero distortion, zero touch interception).
 * Uses deterministic zero-allocation XorShift32 phosphor noise (~9 FPS) + smooth vertical refresh beam,
 * with automatic center-column attenuation in READER_SAFE mode so reading typography stays razor sharp.
 */
@Composable
fun RetroCrtOverlay(
    enabled: Boolean,
    intensity: CrtIntensity = CrtIntensity.CHROME,
    modifier: Modifier = Modifier
) {
    if (!enabled) return
    val palette = LocalReaderPalette.current
    val isReader = intensity == CrtIntensity.READER_SAFE

    val transition = rememberInfiniteTransition(label = "crt_scan_beam")
    val beamProgress by transition.animateFloat(
        initialValue = -0.15f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isReader) 9200 else 7400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "crt_beam_y"
    )

    var grainFrame by remember { mutableIntStateOf(1) }
    LaunchedEffect(enabled, intensity) {
        while (true) {
            delay(if (isReader) 140L else 105L)
            grainFrame = (grainFrame + 1) and 0x7FFF
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        // 1) Crisp 1px physical horizontal CRT scanlines
        val pitchPx = (if (isReader) 4.dp else 3.dp).toPx().coerceAtLeast(3f)
        val scanAlpha = when {
            isReader && palette.isDark -> 0.022f
            isReader -> 0.010f
            palette.isDark -> 0.082f
            else -> 0.026f
        }
        val scanColor = Color.Black.copy(alpha = scanAlpha)
        val phosphorLineColor = CyberColors.RedLight.copy(alpha = if (palette.isDark) scanAlpha * 0.22f else 0f)
        var y = 0f
        var rowIdx = 0
        while (y < h) {
            drawLine(
                color = scanColor,
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f
            )
            if (!isReader && palette.isDark && (rowIdx and 3) == 0) {
                drawLine(
                    color = phosphorLineColor,
                    start = Offset(0f, y + 1f),
                    end = Offset(w, y + 1f),
                    strokeWidth = 1f
                )
            }
            y += pitchPx
            rowIdx++
        }

        // 2) Smooth animated vertical CRT refresh scan-beam
        val beamHeight = (if (isReader) 48.dp else 72.dp).toPx()
        val beamTop = beamProgress * h - beamHeight * 0.5f
        val beamAlpha = when {
            isReader && palette.isDark -> 0.017f
            isReader -> 0.008f
            palette.isDark -> 0.048f
            else -> 0.018f
        }
        val beamTint = if (palette.isDark) CyberColors.RedLight else palette.accent
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    beamTint.copy(alpha = beamAlpha),
                    beamTint.copy(alpha = beamAlpha * 1.45f),
                    Color.Transparent
                ),
                startY = beamTop,
                endY = beamTop + beamHeight
            ),
            topLeft = Offset(0f, beamTop),
            size = Size(w, beamHeight)
        )
        // Leading 1px phosphor trace at the beam crest
        val crestY = beamTop + beamHeight * 0.72f
        if (crestY in 0f..h) {
            drawLine(
                color = beamTint.copy(alpha = beamAlpha * (if (isReader) 1.3f else 1.9f)),
                start = Offset(0f, crestY),
                end = Offset(w, crestY),
                strokeWidth = 1.2f
            )
        }

        // 3) Dynamic retro CRT micro-grain phosphor noise (zero heap alloc via XorShift32)
        val speckCount = if (isReader) 130 else 250
        val speckPx = (if (isReader) 1.4.dp else 1.7.dp).toPx()
        val baseGrainAlpha = when {
            isReader && palette.isDark -> 0.036f
            isReader -> 0.016f
            palette.isDark -> 0.056f
            else -> 0.022f
        }
        var rng = (grainFrame * 0x45D9F3B) xor 0x27D4EB2D
        if (rng == 0) rng = 0x1337BEEF
        val safeLeft = w * 0.07f
        val safeRight = w * 0.93f
        val safeTop = h * 0.07f
        val safeBottom = h * 0.93f

        for (i in 0 until speckCount) {
            rng = rng xor (rng shl 13)
            rng = rng xor (rng ushr 17)
            rng = rng xor (rng shl 5)
            val rx = ((rng ushr 16) and 0xFFFF) / 65535f
            val ry = (rng and 0xFFFF) / 65535f
            val px = rx * w
            val py = ry * h
            val inCenterTextZone = isReader && px in safeLeft..safeRight && py in safeTop..safeBottom
            val alpha = if (inCenterTextZone) baseGrainAlpha * 0.24f else baseGrainAlpha
            val warm = (i and 2) == 0
            val grainColor = when {
                !palette.isDark -> Color.Black.copy(alpha = alpha)
                warm -> CyberColors.RedLight.copy(alpha = alpha * 0.95f)
                else -> CyberColors.Text.copy(alpha = alpha * 0.78f)
            }
            drawRect(
                color = grainColor,
                topLeft = Offset(px, py),
                size = Size(speckPx, speckPx)
            )
        }

        // Subtle brief horizontal analog jitter hairlines on CHROME only (never inside Reader text)
        if (!isReader && palette.isDark) {
            for (j in 0 until 5) {
                rng = rng xor (rng shl 13)
                rng = rng xor (rng ushr 17)
                rng = rng xor (rng shl 5)
                val gx = (((rng ushr 16) and 0xFFFF) / 65535f) * w * 0.85f
                val gy = ((rng and 0xFFFF) / 65535f) * h
                val gw = (12f + (j * 5f)).dp.toPx()
                drawLine(
                    color = CyberColors.RedLight.copy(alpha = 0.055f),
                    start = Offset(gx, gy),
                    end = Offset((gx + gw).coerceAtMost(w), gy),
                    strokeWidth = 1f
                )
            }
        }

        // 4) Delicate CRT glass bezel edge vignette (purely peripheral, 0 alpha across central reading zone)
        if (palette.isDark) {
            val edgeAlpha = if (isReader) 0.09f else 0.18f
            val topBand = (if (isReader) 16.dp else 24.dp).toPx()
            val sideBand = (if (isReader) 10.dp else 16.dp).toPx()
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = edgeAlpha), Color.Transparent),
                    startY = 0f,
                    endY = topBand
                ),
                topLeft = Offset.Zero,
                size = Size(w, topBand)
            )
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = edgeAlpha)),
                    startY = h - topBand,
                    endY = h
                ),
                topLeft = Offset(0f, h - topBand),
                size = Size(w, topBand)
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Black.copy(alpha = edgeAlpha * 0.8f), Color.Transparent),
                    startX = 0f,
                    endX = sideBand
                ),
                topLeft = Offset.Zero,
                size = Size(sideBand, h)
            )
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = edgeAlpha * 0.8f)),
                    startX = w - sideBand,
                    endX = w
                ),
                topLeft = Offset(w - sideBand, 0f),
                size = Size(sideBand, h)
            )
        }
    }
}

/**
 * Exact `.post-block` card from lucifer11.xyz:
 * 1dp sharp border (`--line`), 0dp corners, and the stepped 4px crimson pixel notch at top-left!
 */
@Composable
fun CyberPanelCard(
    modifier: Modifier = Modifier,
    highlightTopEdge: Boolean = false,
    showPixelNotch: Boolean = true,
    backgroundColor: Color = LocalReaderPalette.current.panel,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalReaderPalette.current
    val baseMod = modifier
        .background(backgroundColor)
        .border(1.dp, palette.border)
        .drawWithContent {
            drawContent()
            if (highlightTopEdge) {
                drawLine(
                    color = CyberColors.LineActive,
                    start = Offset(0f, 0.5f),
                    end = Offset(size.width, 0.5f),
                    strokeWidth = 2f
                )
            }
            if (showPixelNotch) {
                val px = 4.dp.toPx()
                // Exact .post-block::before stepped crimson pixels
                drawRect(CyberColors.Notch0, Offset(0f, 0f), Size(px, px))
                drawRect(CyberColors.Notch1, Offset(px, 0f), Size(px, px))
                drawRect(CyberColors.Notch2, Offset(px * 2, 0f), Size(px, px))
                drawRect(CyberColors.Notch1, Offset(0f, px), Size(px, px))
                drawRect(CyberColors.Notch2, Offset(0f, px * 2), Size(px, px))
            }
        }
    val finalMod = if (onClick != null) baseMod.clickable(onClick = onClick) else baseMod
    Box(modifier = finalMod, content = content)
}

/**
 * Brand header with the signature 2dp left glowing crimson accent bar (`.brand::before`).
 */
@Composable
fun CyberBrandTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    Row(
        modifier = modifier
            .drawBehind {
                drawRect(
                    color = palette.accent,
                    topLeft = Offset(0f, size.height * 0.1f),
                    size = Size(3.dp.toPx(), size.height * 0.8f)
                )
            }
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = title,
                color = if (palette.isDark) CyberColors.Brand else palette.text,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                letterSpacing = (-0.5).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = palette.accentSoft,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun CyberButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    val palette = LocalReaderPalette.current
    val bg = when {
        !enabled -> palette.panel
        active -> CyberColors.BtnHoverBg
        palette.isDark -> CyberColors.BtnBg
        else -> palette.card
    }
    val borderColor = when {
        !enabled -> palette.border
        active -> palette.accent
        palette.isDark -> CyberColors.BtnBorder
        else -> palette.border
    }
    val textColor = when {
        !enabled -> palette.muted.copy(alpha = 0.5f)
        active -> CyberColors.Brand
        palette.isDark -> CyberColors.BtnText
        else -> palette.text
    }

    Box(
        modifier = modifier
            .background(bg)
            .border(1.dp, borderColor)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(
                horizontal = if (compact) 8.dp else 12.dp,
                vertical = if (compact) 5.dp else 8.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            fontSize = if (compact) 11.sp else 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun HexTagBadge(
    text: String,
    accent: Color = LocalReaderPalette.current.accentSoft,
    bg: Color = CyberColors.MenuActiveBg,
    modifier: Modifier = Modifier
) {
    val palette = LocalReaderPalette.current
    val resolvedBg = if (palette.isDark) bg else palette.panel
    Box(
        modifier = modifier
            .background(resolvedBg)
            .border(1.dp, accent.copy(alpha = 0.55f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = accent,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
fun CyberTextInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Dp = 40.dp
) {
    val palette = LocalReaderPalette.current
    Box(
        modifier = modifier
            .background(palette.codeBg)
            .border(1.dp, palette.border)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                color = palette.muted.copy(alpha = 0.65f),
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = TextStyle(
                color = palette.text,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp
            ),
            cursorBrush = SolidColor(palette.accent),
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!singleLine) Modifier.height(minHeight) else Modifier)
        )
    }
}

/**
 * Hacker / NeoVim `:` Command Palette dialog inside the Reader.
 */
@Composable
fun CommandPaletteDialog(
    onDismiss: () -> Unit,
    onExecute: (String) -> Unit
) {
    var command by remember { mutableStateOf(":") }
    val palette = LocalReaderPalette.current
    val quickCommands = listOf(
        ":goto 1" to "跳页/章",
        ":trall" to "AI整篇翻译",
        ":pdf" to "导出译文PDF",
        ":tr" to "双语对照",
        ":trans" to "精排译文",
        ":orig" to "纯原文",
        ":bm " to "添加书签",
        ":theme oled" to "OLED极夜",
        ":chatgpt" to "切ChatGPT",
        ":gemini" to "切Gemini",
        ":deepseek" to "切DeepSeek",
        ":ai 总结当前内容" to "AI总结"
    )

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            color = palette.panel,
            border = BorderStroke(1.dp, palette.accent)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "0xFD // COMMAND PALETTE (NeoVim Mode)",
                    color = palette.accentSoft,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(10.dp))
                CyberTextInput(
                    value = command,
                    onValueChange = { command = it },
                    placeholder = ":goto 12 | /keyword | :tr | :bm | :ai ...",
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CyberButton(
                        text = "EXEC [ENTER]",
                        active = true,
                        onClick = {
                            onExecute(command)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    CyberButton(
                        text = "ESC",
                        onClick = onDismiss
                    )
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = palette.border)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "QUICK MACROS",
                    color = palette.muted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    quickCommands.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            pair.forEach { (cmd, desc) ->
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .background(palette.card)
                                        .border(1.dp, palette.border)
                                        .clickable {
                                            if (cmd.endsWith(" ")) {
                                                command = cmd
                                            } else {
                                                onExecute(cmd)
                                                onDismiss()
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = cmd,
                                        color = palette.accentSoft,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = desc,
                                        color = palette.muted,
                                        fontSize = 10.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
