package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.PathScope
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.circle
import com.parsleyj.vektor.core.close
import com.parsleyj.vektor.core.document
import com.parsleyj.vektor.core.lineTo
import com.parsleyj.vektor.core.moveTo
import com.parsleyj.vektor.core.path
import com.parsleyj.vektor.core.rect
import com.parsleyj.vektor.rasterize
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.Color as VektorColor

/**
 * Concurrency regression guard for issue #39 — the real safety property
 * of Option A (per-draw translator confinement), pinned end-to-end.
 *
 * The fix makes each [ComposeCanvasRenderer.draw] allocate its OWN
 * [PathTranslator] (and cache), so concurrent renders of the same
 * document touch disjoint caches. Safety comes from per-draw
 * confinement, NOT from internal locking ([PathTranslator] is
 * deliberately not thread-safe).
 *
 * This test drives that contract through the public [rasterize] path
 * (the same render seam the headless tests use): many JVM threads, all
 * released together by a [CountDownLatch], each rasterize the SAME
 * document repeatedly. Every result must EXACTLY match a single-threaded
 * reference raster, and no thread may throw.
 *
 * Why this is a faithful red→green pin:
 *  - On `main` the translator was a process-wide Koin `single`, so every
 *    concurrent `rasterize` ran `translate` against ONE unsynchronized
 *    `LinkedHashMap`. Concurrent structural mutation either threw
 *    (`ConcurrentModificationException` / `NullPointerException`), spun
 *    forever in `HashMap` resize (caught by the bounded timeout), or
 *    returned a foreign/stale `Path` — corrupting at least one raster so
 *    it no longer matched the reference. RED.
 *  - After the fix nothing is shared across draws, so every raster is
 *    byte-identical to the reference. GREEN.
 *
 * The document is built to MAXIMISE cache pressure within each draw:
 * many distinct paths plus repeated structurally-equal paths (forcing
 * within-draw cache hits) and a clip (which also routes through the
 * per-draw translator via `buildClipRegion`).
 */
class PathTranslatorConcurrencyTest {
    @Test
    fun `concurrent per-draw renders of one document stay correct and never corrupt`() {
        val doc = cachePressureDoc()
        val size = IntSize(96, 96)

        // Single-threaded reference: the correct, uncontended output.
        val reference =
            runBlocking { rasterize(doc, size, background = Color.White) }.pixelInts(size)
        assertTrue(reference.any { it != reference[0] }, "reference raster is unexpectedly uniform")

        val threadCount = 8
        val perThread = 40
        val pool = Executors.newFixedThreadPool(threadCount)
        val start = CountDownLatch(1)
        val errors = CopyOnWriteArrayList<Throwable>()
        val mismatches = CopyOnWriteArrayList<String>()

        val tasks =
            (0 until threadCount).map { t ->
                Callable {
                    start.await()
                    try {
                        repeat(perThread) { i ->
                            val pixels =
                                runBlocking {
                                    rasterize(doc, size, background = Color.White)
                                }.pixelInts(size)
                            if (!pixels.contentEquals(reference)) {
                                mismatches +=
                                    "thread $t iteration $i produced a raster differing from the " +
                                    "uncontended reference (path-translation state leaked across " +
                                    "concurrent draws)"
                            }
                        }
                    } catch (e: Throwable) {
                        errors += e
                    }
                }
            }

        val futures = tasks.map { pool.submit(it) }
        start.countDown()
        pool.shutdown()
        val finished = pool.awaitTermination(120, TimeUnit.SECONDS)
        if (!finished) pool.shutdownNow()
        // Surface any executor-level failure the catch block missed.
        futures.forEach { it.get() }

        assertTrue(
            finished,
            "concurrent rasterize deadlocked/spun (classic shared-HashMap resize livelock) — " +
                "each draw must confine its own PathTranslator (issue #39)",
        )
        assertTrue(
            errors.isEmpty(),
            "concurrent rasterize raised under contention: ${errors.firstOrNull()}",
        )
        assertEquals(
            emptyList(),
            mismatches.toList(),
            "concurrent draws corrupted output — per-draw cache confinement broken",
        )
    }
}

/** Snapshot every pixel of [this] bitmap as a row-major color-bits array. */
private fun ImageBitmap.pixelInts(size: IntSize): LongArray {
    val map = toPixelMap()
    val out = LongArray(size.width * size.height)
    var idx = 0
    for (y in 0 until size.height) {
        for (x in 0 until size.width) {
            out[idx++] = map[x, y].value.toLong()
        }
    }
    return out
}

/**
 * A document that stresses the per-draw cache: several distinct shapes,
 * REPEATED structurally-equal stars (forcing within-draw cache hits),
 * and a clip path (which also resolves through the per-draw translator
 * via `buildClipRegion`). Non-uniform output makes a corrupted concurrent
 * raster detectable by exact comparison.
 */
private fun cachePressureDoc(): SvgDocument {
    val blue = Paint.Solid(VektorColor.Resolved(0f, 0f, 1f, 1f))
    val red = Paint.Solid(VektorColor.Resolved(1f, 0f, 0f, 1f))
    val green = Paint.Solid(VektorColor.Resolved(0f, 0.6f, 0f, 1f))
    return Build.document {
        svg(viewBox = Rect(0f, 0f, 96f, 96f)) {
            clipPath(id = "halfClip") {
                add(Build.rect(x = 0f, y = 0f, width = 96f, height = 60f))
            }
            // Repeated, structurally-equal stars at different positions:
            // each draw caches the first and hits the cache for the rest.
            for (cx in listOf(20f, 48f, 76f)) {
                add(
                    Build.path(
                        style = Style(fill = blue),
                        transform = Affine.translate(cx, 24f),
                    ) { star() },
                )
            }
            // A couple of distinct shapes so the tree is non-trivial.
            add(Build.circle(cx = 30f, cy = 70f, r = 14f, style = Style(fill = red)))
            add(
                Build.rect(
                    x = 55f,
                    y = 56f,
                    width = 28f,
                    height = 28f,
                    style = Style(fill = green, clipPath = "halfClip"),
                ),
            )
        }
    }
}

/** Append a small star centred on the origin (absolute coordinates). */
context(_: PathScope)
private fun star() {
    moveTo(0f, -12f)
    lineTo(7.05f, 9.7f)
    lineTo(-11.4f, -3.7f)
    lineTo(11.4f, -3.7f)
    lineTo(-7.05f, 9.7f)
    close()
}
