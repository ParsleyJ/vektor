package com.parsleyj.vektor.samples

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.model.SvgDocument

private const val ANIMATED_CANVAS_HEIGHT_DP: Int = 240
internal const val ANIMATED_CONTROL_GAP_DP: Int = 12
internal const val ANIMATED_CANVAS_SIZE: Float = 200f
internal const val ANIMATED_CANVAS_CENTRE: Float = 100f
private const val PLAY_LABEL = "Play"
private const val PAUSE_LABEL = "Pause"
private const val NANOS_PER_SECOND: Float = 1e9f
private const val MAX_FRAME_DELTA_SECONDS: Float = 0.1f

/**
 * Animation clock shared by the animated demos: while [playing], calls
 * [onFrame] once per display frame with the seconds elapsed since the previous
 * frame (clamped by [clampFrameDelta]). Cancelling on pause keeps the loop off
 * the frame clock entirely.
 */
@Composable
internal fun PlaybackFrames(
    playing: Boolean,
    onFrame: (Float) -> Unit,
) {
    val latestOnFrame by rememberUpdatedState(newValue = onFrame)
    LaunchedEffect(key1 = playing) {
        if (!playing) {
            return@LaunchedEffect
        }
        var previous = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            latestOnFrame(clampFrameDelta(seconds = (now - previous) / NANOS_PER_SECOND))
            previous = now
        }
    }
}

/** Canvas frame shared by the animated demos, drawing [doc] at a fixed height. */
@Composable
internal fun AnimatedCanvas(doc: SvgDocument) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(height = ANIMATED_CANVAS_HEIGHT_DP.dp)
                .border(width = 1.dp, color = MaterialTheme.colorScheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        Vektor(document = doc, modifier = Modifier.fillMaxSize())
    }
}

/** Play/pause toggle shared by the animated demos. */
@Composable
internal fun PlayPauseButton(
    playing: Boolean,
    onToggle: () -> Unit,
) {
    val label =
        if (playing) {
            PAUSE_LABEL
        } else {
            PLAY_LABEL
        }
    Button(onClick = onToggle) {
        Text(text = label)
    }
}

/**
 * Clamps a raw frame delta to `[0, MAX_FRAME_DELTA_SECONDS]`, so a stalled
 * frame (backgrounded tab, first frame after a pause) cannot jump the phase.
 */
internal fun clampFrameDelta(seconds: Float): Float =
    seconds.coerceIn(minimumValue = 0f, maximumValue = MAX_FRAME_DELTA_SECONDS)

/** Advances the simulated [phase] by [deltaSeconds] scaled by [speed]. */
internal fun advancePhase(
    phase: Float,
    deltaSeconds: Float,
    speed: Float,
): Float = phase + deltaSeconds * speed
