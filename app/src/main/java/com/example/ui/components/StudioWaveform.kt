package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Live audio studio waveform visualizer drawn with Jetpack Compose Canvas.
 */
@Composable
fun LiveStudioWaveform(
    amplitudes: List<Float>,
    isRecording: Boolean,
    isPaused: Boolean,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val idleColor = MaterialTheme.colorScheme.outline

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
    ) {
        val count = amplitudes.size.coerceAtLeast(1)
        val totalWidth = size.width
        val centerY = size.height / 2f
        val slotWidth = totalWidth / count
        val barWidth = (slotWidth * 0.56f).coerceIn(3f, 9f)
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)

        val brush = when {
            isRecording -> Brush.horizontalGradient(
                colors = listOf(secondaryColor.copy(alpha = 0.7f), activeColor, activeColor)
            )
            isPaused -> Brush.horizontalGradient(
                colors = listOf(secondaryColor.copy(alpha = 0.5f), secondaryColor)
            )
            else -> Brush.horizontalGradient(
                colors = listOf(idleColor.copy(alpha = 0.5f), idleColor.copy(alpha = 0.8f))
            )
        }

        amplitudes.forEachIndexed { index, rawAmp ->
            val amp = rawAmp.coerceIn(0.06f, 1f)
            val barHeight = (size.height * amp).coerceAtLeast(6f)
            val left = index * slotWidth + (slotWidth - barWidth) / 2f
            val top = centerY - barHeight / 2f
            drawRoundRect(
                brush = brush,
                topLeft = Offset(left, top),
                size = Size(barWidth, barHeight),
                cornerRadius = radius
            )
        }
    }
}

/**
 * Interactive scrubber waveform for synced recording playback.
 * Displays recorded audio peaks and segment cue markers; tapping seeks directly.
 */
@Composable
fun InteractivePlaybackWaveform(
    samples: List<Float>,
    progressFraction: Float,
    markerFractions: List<Float>,
    onSeekFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 64.dp
) {
    val playedColor = MaterialTheme.colorScheme.primary
    val unplayedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
    val markerColor = MaterialTheme.colorScheme.secondary
    val playheadColor = MaterialTheme.colorScheme.onSurface

    val safeSamples = if (samples.isEmpty()) {
        List(48) { idx ->
            val wave = kotlin.math.sin(idx * 0.45f) * 0.25f + 0.38f
            wave.coerceIn(0.14f, 0.75f)
        }
    } else {
        samples
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (size.width > 0) {
                        onSeekFraction((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
    ) {
        val count = safeSamples.size.coerceAtLeast(1)
        val slotWidth = size.width / count
        val barWidth = (slotWidth * 0.58f).coerceIn(2.5f, 8f)
        val centerY = size.height / 2f
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
        val clampedProgress = progressFraction.coerceIn(0f, 1f)
        val playheadX = size.width * clampedProgress

        safeSamples.forEachIndexed { idx, amp ->
            val barFraction = (idx + 0.5f) / count.toFloat()
            val barColor: Color = if (barFraction <= clampedProgress) playedColor else unplayedColor
            val barHeight = (size.height * 0.78f * amp.coerceIn(0.1f, 1f)).coerceAtLeast(8f)
            val left = idx * slotWidth + (slotWidth - barWidth) / 2f
            drawRoundRect(
                color = barColor,
                topLeft = Offset(left, centerY - barHeight / 2f),
                size = Size(barWidth, barHeight),
                cornerRadius = radius
            )
        }

        // Subtle amber cue dots along the bottom edge showing segment boundaries
        markerFractions.forEach { frac ->
            if (frac in 0.01f..0.99f) {
                val x = size.width * frac
                drawCircle(
                    color = markerColor,
                    radius = 3.5f,
                    center = Offset(x, size.height - 4f)
                )
            }
        }

        // Crisp vertical playhead needle
        drawLine(
            color = playheadColor,
            start = Offset(playheadX, 4f),
            end = Offset(playheadX, size.height - 4f),
            strokeWidth = 3f
        )
    }
}
