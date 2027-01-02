package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.PathScope
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.infra.draw.assembly.PathTranslator
import kotlinx.coroutines.runBlocking
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.document.paint.Color as VektorColor
import com.parsleyj.vektor.build.document

/**
 * Concurrency regression guard for the real safety property
 * of per-draw translator confinement, pinned end-to-end.
 *
 * The fix makes each [ComposeCanvasRenderer.draw] allocate its OWN
 * [PathTranslator] (and cache), so concurrent renders of the same
 * document touch disjoint caches. Safety comes from per-draw
 * confinement, NOT from internal locking ([PathTranslator] is
 * deliberately not thread-safe).
 *
 * This test drives that contract through the public [VektorRasterizer.rasterize] path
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
        val size = IntSize(width = 96, height = 96)

        // Single-threaded reference: the correct, uncontended output.
        val reference =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = size.width, height = size.height),
                    background = ArgbColor.WHITE,
                )
            }.bitmap.pixelInts(size = size)
        assertTrue(actual = reference.any { it != reference[0] }, message = "reference raster is unexpectedly uniform")

        val threadCount = 8
        val perThread = 40
        val pool: ExecutorService = Executors.newFixedThreadPool(threadCount)
        val start = CountDownLatch(1)
        val mismatches = CopyOnWriteArrayList<String>()

        val tasks =
            (0 until threadCount).map { t ->
                Callable {
                    start.await()
                    repeat(times = perThread) { i ->
                        val pixels =
                            runBlocking {
                                VektorRasterizer.rasterize(
                                    document = doc,
                                    size = PixelSize(width = size.width, height = size.height),
                                    background = ArgbColor.WHITE,
                                )
                            }.bitmap.pixelInts(size = size)
                        if (!pixels.contentEquals(other = reference)) {
                            mismatches +=
                                "thread $t iteration $i produced a raster differing from the " +
                                "uncontended reference (path-translation state leaked across " +
                                "concurrent draws)"
                        }
                    }
                }
            }

        val futures = tasks.map { pool.submit(it) }
        start.countDown()
        pool.shutdown()
        val finished = pool.awaitTermination(120, TimeUnit.SECONDS)
        if (!finished) {
            pool.shutdownNow()
        }
        assertTrue(
            actual = finished,
            message =
                "concurrent rasterize deadlocked/spun (classic shared-HashMap resize livelock) — " +
                    "each draw must confine its own PathTranslator",
        )
        val errors =
            futures.mapNotNull { future ->
                try {
                    future.get()
                    null
                } catch (error: ExecutionException) {
                    error.cause ?: error
                }
            }
        assertTrue(
            actual = errors.isEmpty(),
            message = "concurrent rasterize raised under contention: ${errors.firstOrNull()}",
        )
        assertEquals(
            expected = emptyList(),
            actual = mismatches.toList(),
            message = "concurrent draws corrupted output — per-draw cache confinement broken",
        )
    }
}

/** Snapshot every pixel of [this] bitmap as a row-major color-bits array. */
private fun com.parsleyj.vektor.raster.RasterImage.pixelInts(size: IntSize): LongArray {
    val map = toRasterPixelMap()
    val out = LongArray(size = size.width * size.height)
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
    val blue = Paint.Solid(color = VektorColor.Resolved(r = 0f, g = 0f, b = 1f, a = 1f))
    val red = Paint.Solid(color = VektorColor.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
    val green = Paint.Solid(color = VektorColor.Resolved(r = 0f, g = 0.6f, b = 0f, a = 1f))
    return Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = 96f, height = 96f)) {
            clipPath(id = "halfClip") {
                rect(x = 0f, y = 0f, width = 96f, height = 60f)
            }
            // Repeated, structurally-equal stars at different positions:
            // each draw caches the first and hits the cache for the rest.
            for (cx in listOf(20f, 48f, 76f)) {
                path(
                    style = Style(fill = blue),
                    transform = Affine.translate(tx = cx, ty = 24f),
                ) { star() }
            }
            // A couple of distinct shapes so the tree is non-trivial.
            circle(cx = 30f, cy = 70f, r = 14f, style = Style(fill = red))
            rect(
                x = 55f,
                y = 56f,
                width = 28f,
                height = 28f,
                style = Style(fill = green, clipPath = ClipPathValue.Ref(id = "halfClip")),
            )
        }
    }
}

/** Append a small star centred on the origin (absolute coordinates). */
context(_: PathScope)
private fun star() {
    moveTo(x = 0f, y = -12f)
    lineTo(x = 7.05f, y = 9.7f)
    lineTo(x = -11.4f, y = -3.7f)
    lineTo(x = 11.4f, y = -3.7f)
    lineTo(x = -7.05f, y = 9.7f)
    close()
}
