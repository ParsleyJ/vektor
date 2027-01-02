package com.parsleyj.vektor.samples.slots

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

private const val NANOS_PER_SECOND: Long = 1_000_000_000L
private const val BYTES_PER_MIB: Long = 1024L * 1024L

/** Heap in use right now in bytes, or null where the platform exposes no cheap reading. */
internal expect fun usedHeapBytes(): Long?

/** A plain counter that is not snapshot state: bumping it never recomposes anything. */
internal class Counter {
    internal var value: Int = 0
}

/** Counts every composition of the caller (the first one included) in [counter]. */
@Composable
internal fun CountRecompositions(counter: Counter) {
    SideEffect { counter.value++ }
}

/** Counts the caller's presence in snapshot state [counter], so readers see changes: +1 on enter, -1 on leave. */
@Composable
internal fun CountLive(counter: MutableIntState) {
    DisposableEffect(key1 = counter) {
        counter.intValue++
        onDispose { counter.intValue-- }
    }
}

/** Frames per second over the last full second, measured with frame timestamps. */
@Stable
internal class FrameStats {
    internal var fps: Int by mutableIntStateOf(value = 0)
}

/** Starts a frame loop that updates the returned [FrameStats] once per second. */
@Composable
internal fun rememberFrameStats(): FrameStats {
    val stats = remember { FrameStats() }
    LaunchedEffect(key1 = stats) {
        var windowStart = -1L
        var frames = 0
        while (true) {
            withFrameNanos { now ->
                if (windowStart < 0L) {
                    windowStart = now
                }
                frames++
                val elapsed = now - windowStart
                if (elapsed >= NANOS_PER_SECOND) {
                    stats.fps = (frames * NANOS_PER_SECOND / elapsed).toInt()
                    frames = 0
                    windowStart = now
                }
            }
        }
    }
    return stats
}

/** Displays fps, heap and [extraLines], re-reading them on recomposition from fps or snapshot-state changes.
 * A plain [Counter] is not snapshot state, so its displayed value can lag. */
@Composable
internal fun Hud(extraLines: () -> List<String> = { emptyList() }) {
    val stats = rememberFrameStats()
    val heap = usedHeapBytes()
    val heapText = heap?.let { bytes -> " | heap ${bytes / BYTES_PER_MIB} MB" }.orEmpty()
    Column {
        Text(text = "fps ${stats.fps}$heapText", style = MaterialTheme.typography.labelLarge)
        extraLines().forEach { line -> Text(text = line, style = MaterialTheme.typography.labelMedium) }
    }
}
