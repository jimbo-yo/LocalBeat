package com.jimboyo.localbeat.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jimboyo.localbeat.tv.player.AudioAnalyzer
import com.jimboyo.localbeat.tv.player.AudioEnergy
import com.jimboyo.localbeat.tv.player.PlayerState
import com.jimboyo.localbeat.tv.player.VisualizerMode
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val PrismStops = listOf(
    Color(0xFF3EE0FF), // cyan
    Color(0xFF5B8CFF), // blue
    Color(0xFFA06BFF), // violet
    Color(0xFFFF5FA8), // magenta
    Color(0xFFFFB547), // amber
    Color(0xFFF2B33D), // brand gold
)

private val VisualizerBg = Color(0xFF0A0D16)

private fun prismColorAt(fraction: Float): Color {
    val f = fraction.coerceIn(0f, 1f) * (PrismStops.size - 1)
    val i = f.toInt().coerceIn(0, PrismStops.size - 2)
    val t = f - i
    val a = PrismStops[i]
    val b = PrismStops[i + 1]
    return Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = 1f,
    )
}

@Composable
fun VisualizerScreen(
    state: PlayerState,
    analyzer: AudioAnalyzer,
    mode: VisualizerMode,
    coverCache: CoverArtCache,
    onModeChange: (VisualizerMode) -> Unit,
) {
    val song = state.currentTrack
    val focusRequester = remember { FocusRequester() }

    // Enable PCM tap only while this screen is visible.
    DisposableEffect(analyzer) {
        analyzer.active = true
        onDispose { analyzer.active = false }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    // Show a brief mode pill whenever the mode changes, then fade out.
    var showModeHud by remember { mutableStateOf(true) }
    var hudTrigger by remember { mutableIntStateOf(0) }
    LaunchedEffect(mode, hudTrigger) {
        showModeHud = true
        delay(2_600L)
        showModeHud = false
    }

    // Mutable audio buffers updated at ~30 fps without per-frame allocations.
    val rawBands = remember { FloatArray(AudioAnalyzer.BAND_COUNT) }
    val smoothBands = remember { FloatArray(AudioAnalyzer.BAND_COUNT) }
    val peakBands = remember { FloatArray(AudioAnalyzer.BAND_COUNT) }
    val wave = remember { FloatArray(AudioAnalyzer.WAVE_POINTS) }
    var energy by remember { mutableStateOf(AudioEnergy()) }
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(analyzer) {
        while (true) {
            val e = analyzer.analyze(rawBands, wave)
            for (i in rawBands.indices) {
                val target = rawBands[i]
                val cur = smoothBands[i]
                // Fast attack, smooth decay for pleasing living-room motion.
                val next = if (target > cur) cur + (target - cur) * 0.55f else cur + (target - cur) * 0.16f
                smoothBands[i] = next
                if (next >= peakBands[i]) {
                    peakBands[i] = next
                } else {
                    peakBands[i] = (peakBands[i] - 0.012f).coerceAtLeast(next)
                }
            }
            energy = e
            frameTick++
            delay(33L)
        }
    }

    val phase = (frameTick % 100_000L) * 0.033f
    // Gentle burn-in-safe drift for the track overlay.
    val driftX = (sin(phase * 0.09f) * 28f).roundToInt()
    val driftY = (cos(phase * 0.07f) * 14f).roundToInt()

    val coverBitmap = song?.let { rememberCoverBitmap(coverCache, it.serverCoverArt, size = 600) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VisualizerBg)
            .focusRequester(focusRequester)
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (ev.key) {
                    Key.DirectionRight -> {
                        onModeChange(mode.next())
                        hudTrigger++
                        true
                    }
                    Key.DirectionLeft -> {
                        onModeChange(mode.previous())
                        hudTrigger++
                        true
                    }
                    else -> false
                }
            }
            .clickable {
                onModeChange(mode.next())
                hudTrigger++
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read frameTick so Compose invalidates the Canvas each frame.
            val t = frameTick * 0.033f
            when (mode) {
                VisualizerMode.PRISM_BARS -> drawPrismBars(smoothBands, peakBands, energy)
                VisualizerMode.PRISM_WAVE -> drawPrismWave(wave, smoothBands, energy, t)
                VisualizerMode.RADIAL_PULSE -> drawRadialPulse(smoothBands, energy, t)
            }
        }

        // In Radial Pulse mode, place the circular album art right inside the pulsing ring.
        if (mode == VisualizerMode.RADIAL_PULSE && song != null) {
            val pulseScale = 1f + energy.bass * 0.06f
            val artSize = (176f * pulseScale).dp
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(artSize)
                    .clip(CircleShape)
                    .border(3.dp, TvColors.gold.copy(alpha = 0.85f), CircleShape)
                    .background(TvColors.navyDark),
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Subtle drifting track overlay (burn-in safe).
        if (song != null) {
            val progress = if (song.durationMs > 0) (state.positionMs.toFloat() / song.durationMs).coerceIn(0f, 1f) else 0f
            val alignment = if (mode == VisualizerMode.RADIAL_PULSE) Alignment.BottomCenter else Alignment.TopStart
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(alignment)
                    .padding(horizontal = 40.dp, vertical = 28.dp)
                    .offset { IntOffset(driftX, driftY) }
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x99101422))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                if (mode != VisualizerMode.RADIAL_PULSE) {
                    CoverBox(
                        cache = coverCache,
                        coverId = song.serverCoverArt,
                        size = 200,
                        modifier = Modifier.size(52.dp),
                    )
                    Spacer(Modifier.width(14.dp))
                }
                Column(modifier = Modifier.width(340.dp)) {
                    Text(
                        text = song.title,
                        color = TvColors.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = listOfNotNull(
                            song.artist.takeIf { it.isNotBlank() },
                            song.album.takeIf { it.isNotBlank() },
                        ).joinToString(" · "),
                        color = TvColors.dim,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color(0x44FFFFFF)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(TvColors.gold),
                        )
                    }
                }
            }
        }

        // Brief mode indicator pill at top-right, fades out automatically.
        AnimatedVisibility(
            visible = showModeHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 36.dp, vertical = 28.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xCC1B2A3A))
                    .border(1.dp, TvColors.gold.copy(alpha = 0.7f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(
                    text = mode.label,
                    color = TvColors.gold,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "·  ◀ ▶ / OK to switch  ·  Back to return",
                    color = TvColors.dim,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

private fun DrawScope.drawPrismBars(
    bands: FloatArray,
    peaks: FloatArray,
    energy: AudioEnergy,
) {
    // Subtle reactive ambient glow behind the bars.
    val glowRadius = size.minDimension * (0.55f + energy.bass * 0.25f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFF5B8CFF).copy(alpha = 0.14f + energy.bass * 0.16f),
                Color(0xFFA06BFF).copy(alpha = 0.06f),
                Color.Transparent,
            ),
            center = Offset(size.width * 0.5f, size.height * 0.65f),
            radius = glowRadius,
        ),
        radius = glowRadius,
        center = Offset(size.width * 0.5f, size.height * 0.65f),
    )

    val count = bands.size
    val padX = size.width * 0.06f
    val baselineY = size.height * 0.78f
    val maxBarH = size.height * 0.54f
    val usableW = size.width - padX * 2f
    val slotW = usableW / count
    val barW = (slotW * 0.68f).coerceAtLeast(4f)
    val radius = CornerRadius(barW * 0.35f, barW * 0.35f)

    for (i in 0 until count) {
        val frac = i.toFloat() / (count - 1).coerceAtLeast(1)
        val col = prismColorAt(frac)
        val h = (bands[i] * maxBarH).coerceAtLeast(4f)
        val x = padX + i * slotW + (slotW - barW) * 0.5f
        val top = baselineY - h

        // Main bar with subtle vertical brightness gradient.
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(col, col.copy(alpha = 0.45f)),
                startY = top,
                endY = baselineY,
            ),
            topLeft = Offset(x, top),
            size = Size(barW, h),
            cornerRadius = radius,
        )

        // Soft mirror reflection beneath the baseline.
        val reflH = (h * 0.24f).coerceAtMost(size.height - baselineY - 8f).coerceAtLeast(0f)
        if (reflH > 1f) {
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(col.copy(alpha = 0.26f), Color.Transparent),
                    startY = baselineY + 3f,
                    endY = baselineY + 3f + reflH,
                ),
                topLeft = Offset(x, baselineY + 3f),
                size = Size(barW, reflH),
                cornerRadius = radius,
            )
        }

        // Falling peak-hold cap.
        val peakH = peaks[i] * maxBarH
        if (peakH > 6f) {
            val peakY = baselineY - peakH - 5f
            drawRoundRect(
                color = Color.White.copy(alpha = 0.85f),
                topLeft = Offset(x, peakY),
                size = Size(barW, 4f),
                cornerRadius = CornerRadius(2f, 2f),
            )
        }
    }
}

private fun DrawScope.drawPrismWave(
    wave: FloatArray,
    bands: FloatArray,
    energy: AudioEnergy,
    time: Float,
) {
    val centerY = size.height * 0.54f
    val amp = size.height * (0.22f + energy.bass * 0.14f)

    // Reactive ambient aurora in the background.
    drawRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFA06BFF).copy(alpha = 0.16f + energy.mid * 0.14f),
                Color(0xFF3EE0FF).copy(alpha = 0.07f + energy.treble * 0.08f),
                Color.Transparent,
            ),
            center = Offset(size.width * 0.5f, centerY),
            radius = size.width * 0.55f,
        ),
    )

    // Subtle frequency-ribbon backdrop bars along the center line.
    val stepX = size.width / bands.size
    for (i in bands.indices) {
        val h = bands[i] * size.height * 0.22f
        val x = i * stepX + stepX * 0.5f
        val col = prismColorAt(i.toFloat() / (bands.size - 1))
        drawLine(
            color = col.copy(alpha = 0.18f),
            start = Offset(x, centerY - h),
            end = Offset(x, centerY + h),
            strokeWidth = (stepX * 0.45f).coerceAtLeast(3f),
            cap = StrokeCap.Round,
        )
    }

    // Three layered glowing oscilloscope ribbons.
    val layers = listOf(
        Triple(0.0f, 1.0f, Brush.horizontalGradient(listOf(Color(0xFF3EE0FF), Color(0xFF5B8CFF), Color(0xFFA06BFF)))),
        Triple(1.4f, 0.72f, Brush.horizontalGradient(listOf(Color(0xFFA06BFF), Color(0xFFFF5FA8), Color(0xFFFFB547)))),
        Triple(2.8f, 0.48f, Brush.horizontalGradient(listOf(Color(0xFFFFB547), Color(0xFFF2B33D), Color(0xFF3EE0FF)))),
    )
    val n = wave.size
    if (n < 2) return
    val dx = size.width / (n - 1)

    for ((idx, layer) in layers.withIndex()) {
        val (phaseOff, scale, brush) = layer
        val path = Path()
        for (i in 0 until n) {
            val x = i * dx
            val edgeFade = sin(PI * i / (n - 1)).toFloat()
            val harmonic = sin(time * (1.8f + idx * 0.6f) + i * 0.12f + phaseOff) * (0.06f + energy.bass * 0.08f)
            val sample = (wave[i] * scale + harmonic) * edgeFade
            val y = centerY + sample * amp
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        // Soft outer glow pass + crisp inner core pass.
        drawPath(path = path, brush = brush, alpha = 0.25f, style = Stroke(width = 14f - idx * 2f, cap = StrokeCap.Round))
        drawPath(path = path, brush = brush, alpha = 0.95f, style = Stroke(width = 4.5f - idx * 0.8f, cap = StrokeCap.Round))
    }
}

private fun DrawScope.drawRadialPulse(
    bands: FloatArray,
    energy: AudioEnergy,
    time: Float,
) {
    val center = Offset(size.width * 0.5f, size.height * 0.5f)
    val baseR = size.minDimension * 0.20f + energy.bass * 18f
    val maxRay = size.minDimension * 0.25f

    // Pulsing concentric bass halos.
    val haloR = baseR + maxRay * (0.65f + energy.bass * 0.55f)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                Color(0xFFA06BFF).copy(alpha = 0.20f + energy.bass * 0.20f),
                Color(0xFF3EE0FF).copy(alpha = 0.08f),
                Color.Transparent,
            ),
            center = center,
            radius = haloR,
        ),
        radius = haloR,
        center = center,
    )

    drawCircle(
        color = Color(0xFF3EE0FF).copy(alpha = 0.18f + energy.treble * 0.22f),
        radius = baseR + maxRay * 0.55f + sin(time * 2f) * 6f,
        center = center,
        style = Stroke(width = 2f),
    )

    // 64 rays (32 bands mirrored symmetrically around 360°) with gentle rotation.
    val rays = bands.size * 2
    val rot = time * 0.18f
    for (r in 0 until rays) {
        val bandIdx = if (r < bands.size) r else (rays - 1 - r)
        val value = bands[bandIdx]
        val angle = (2.0 * PI * r / rays) + rot - PI / 2.0
        val cosA = cos(angle).toFloat()
        val sinA = sin(angle).toFloat()
        val len = 10f + value * maxRay
        val start = Offset(center.x + cosA * (baseR + 6f), center.y + sinA * (baseR + 6f))
        val end = Offset(center.x + cosA * (baseR + 6f + len), center.y + sinA * (baseR + 6f + len))
        val col = prismColorAt(bandIdx.toFloat() / (bands.size - 1).coerceAtLeast(1))
        drawLine(
            color = col.copy(alpha = 0.35f + value * 0.65f),
            start = start,
            end = end,
            strokeWidth = 6f,
            cap = StrokeCap.Round,
        )
    }
}
