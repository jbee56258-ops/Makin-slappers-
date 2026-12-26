package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.SongTrack
import kotlin.math.PI
import kotlin.math.sin

data class GenreColors(val primary: Color, val secondary: Color)

fun genreColorsFor(genre: String): GenreColors {
    val g = genre.lowercase()
    return when {
        "synth" in g || "retro" in g || "vapor" in g ->
            GenreColors(Color(0xFFF59E0B), Color(0xFF22D3EE))
        "lo-fi" in g || "lofi" in g || "chill" in g ->
            GenreColors(Color(0xFFFB923C), Color(0xFF34D399))
        "hip" in g || "rap" in g || "trap" in g ->
            GenreColors(Color(0xFFF43F5E), Color(0xFFF59E0B))
        "house" in g || "edm" in g || "techno" in g ->
            GenreColors(Color(0xFF22D3EE), Color(0xFF6366F1))
        "ambient" in g || "dream" in g ->
            GenreColors(Color(0xFF38BDF8), Color(0xFF2DD4BF))
        "jazz" in g || "soul" in g || "r&b" in g ->
            GenreColors(Color(0xFFFBBF24), Color(0xFFFB7185))
        "cinematic" in g || "epic" in g || "score" in g ->
            GenreColors(Color(0xFF818CF8), Color(0xFFF59E0B))
        "acoustic" in g || "folk" in g ->
            GenreColors(Color(0xFF34D399), Color(0xFFFBBF24))
        else ->
            GenreColors(Color(0xFFF59E0B), Color(0xFF22D3EE))
    }
}

@Composable
fun MonoBadge(
    text: String,
    accent: Color = MaterialTheme.colorScheme.secondary,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun TrackVinylArt(
    genre: String,
    isPlaying: Boolean,
    size: Dp = 188.dp,
    modifier: Modifier = Modifier
) {
    val colors = genreColorsFor(genre)
    val transition = rememberInfiniteTransition(label = "vinyl_spin")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "vinyl_angle"
    )
    val activeRotation = if (isPlaying) angle else 0f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val radius = this.size.minDimension / 2f

            // Subtle ambient outer glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        colors.primary.copy(alpha = if (isPlaying) 0.32f else 0.18f),
                        colors.secondary.copy(alpha = if (isPlaying) 0.18f else 0.08f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )

            val discRadius = radius * 0.88f
            rotate(degrees = activeRotation, pivot = center) {
                // Main matte vinyl disc
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF1A202D), Color(0xFF0A0D12), Color(0xFF1D2637)),
                        start = Offset(center.x - discRadius, center.y - discRadius),
                        end = Offset(center.x + discRadius, center.y + discRadius)
                    ),
                    radius = discRadius,
                    center = center
                )

                // Concentric grooves
                for (i in 1..6) {
                    val grooveR = discRadius * (0.44f + i * 0.075f)
                    drawCircle(
                        color = Color.White.copy(alpha = if (i % 2 == 0) 0.08f else 0.04f),
                        radius = grooveR,
                        center = center,
                        style = Stroke(width = 1.2f)
                    )
                }

                // Luminous rim arc
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(colors.primary, colors.secondary, Color.Transparent, colors.primary),
                        center = center
                    ),
                    startAngle = 0f,
                    sweepAngle = 220f,
                    useCenter = false,
                    topLeft = Offset(center.x - discRadius * 0.94f, center.y - discRadius * 0.94f),
                    size = Size(discRadius * 1.88f, discRadius * 1.88f),
                    style = Stroke(width = 3.5f, cap = StrokeCap.Round)
                )

                // Center colored label
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(colors.primary, colors.secondary),
                        start = Offset(center.x - discRadius * 0.35f, center.y - discRadius * 0.35f),
                        end = Offset(center.x + discRadius * 0.35f, center.y + discRadius * 0.35f)
                    ),
                    radius = discRadius * 0.36f,
                    center = center
                )

                // Label index dot (shows rotation clearly)
                drawCircle(
                    color = Color.White.copy(alpha = 0.85f),
                    radius = discRadius * 0.04f,
                    center = Offset(center.x, center.y - discRadius * 0.24f)
                )

                // Spindle hole
                drawCircle(
                    color = Color(0xFF0B0E14),
                    radius = discRadius * 0.10f,
                    center = center
                )
            }
        }
    }
}

@Composable
fun LiveSpectrumVisualizer(
    bars: FloatArray,
    genre: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = genreColorsFor(genre)
    val pulseTransition = rememberInfiniteTransition(label = "spec_pulse")
    val phase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI.toFloat()),
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spec_phase"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
    ) {
        val count = bars.size.coerceAtLeast(16)
        val gap = 4.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        val maxH = size.height
        val brush = Brush.horizontalGradient(listOf(colors.primary, colors.secondary))

        for (i in 0 until count) {
            val baseVal = bars[i].coerceIn(0.08f, 1.0f)
            val animated = if (isPlaying) {
                val shimmer = 0.82f + 0.18f * sin(phase + i * 0.48f)
                (baseVal * shimmer).coerceIn(0.10f, 1.0f)
            } else {
                0.10f + 0.05f * sin(i * 0.6f)
            }
            val barH = maxH * animated
            val x = i * (barWidth + gap)
            val y = (maxH - barH) / 2f
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, y),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                alpha = if (isPlaying) 0.92f else 0.38f
            )
        }
    }
}

@Composable
fun GeneratingWaveformCard(
    phaseLabel: String,
    charsReceived: Int,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val transition = rememberInfiniteTransition(label = "gen_wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI.toFloat()),
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, primary.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(primary)
                )
                Text(
                    text = phaseLabel,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                val midY = size.height / 2f
                val step = 6f
                val path1 = Path()
                val path2 = Path()
                var x = 0f
                var first = true
                while (x <= size.width) {
                    val norm = x / size.width
                    val env = sin(norm * PI).toFloat()
                    val y1 = midY + sin(norm * 14f + phase) * midY * 0.72f * env
                    val y2 = midY + sin(norm * 18f - phase * 1.25f) * midY * 0.48f * env
                    if (first) {
                        path1.moveTo(x, y1)
                        path2.moveTo(x, y2)
                        first = false
                    } else {
                        path1.lineTo(x, y1)
                        path2.lineTo(x, y2)
                    }
                    x += step
                }
                drawPath(
                    path = path2,
                    color = secondary.copy(alpha = 0.7f),
                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                )
                drawPath(
                    path = path1,
                    color = primary,
                    style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "AI STUDIO SYNTHESIS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                if (charsReceived > 0) {
                    Text(
                        text = "${charsReceived} chars composed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun MiniPlayerBar(
    track: SongTrack,
    isPlaying: Boolean,
    progressFraction: Float,
    onTogglePlayPause: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = genreColorsFor(track.genre)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPlayer)
            .testTag("mini_player_bar"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(colors.primary, colors.secondary))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = Color(0xFF0B0E14),
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${track.genre} • ${track.bpm} BPM • ${track.musicalKey}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.testTag("mini_player_toggle")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pause track" else "Play track",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            // Razor-thin progress bar at bottom edge
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                        .height(2.5.dp)
                        .background(Brush.horizontalGradient(listOf(colors.primary, colors.secondary)))
                )
            }
        }
    }
}

fun formatTimecode(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val min = safe / 60
    val sec = safe % 60
    return "$min:${sec.toString().padStart(2, '0')}"
}
