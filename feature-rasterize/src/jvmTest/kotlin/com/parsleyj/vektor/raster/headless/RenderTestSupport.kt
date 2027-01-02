package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.assertTrue

/**
 * JVM/Skiko-only pixel helpers shared across the render headless tests:
 * the single home for the "rasterize a doc → sample pixels" setup and the
 * pixel-channel closeness assertion. Lives in `jvmTest` (not `commonTest`):
 * it depends on Compose-graphics + Skiko + `runBlocking`, none of which
 * exist in `commonTest`, and it has no cross-module reach (only render's
 * headless tests use it).
 *
 * The headless render tests rasterize a doc over an opaque white background
 * and sample pixels by integer coordinate, so [rasterizeToPixels] is the one
 * entry point and [assertChannelClose] (with [DEFAULT_EPS]) the one
 * channel-closeness assert. Geometry-matrix and SSIM-score float asserts
 * measure different quantities and deliberately keep their own tighter
 * tolerances — they are NOT routed through this helper.
 */
internal object RenderTestSupport {
    /**
     * The canonical headless render canvas: a 64×64 viewBox rasterized 1:1
     * so assertions can sample pixels by integer coordinate.
     */
    val DEFAULT_CANVAS: IntSize = IntSize(width = 64, height = 64)

    /** Wide canvas for text/anchor evidence (200×60 viewBox at 1:1). */
    val WIDE_CANVAS: IntSize = IntSize(width = 200, height = 60)

    /**
     * The render suite's single pixel-channel tolerance. Skia premultiplies
     * alpha and rounds to 8-bit before the bitmap read, so composited
     * channels land within ~0.1–0.15 of the analytic value; 0.15 keeps every
     * existing render test green while staying tight enough to catch a wrong
     * blend (a wrong blend is off by ≥0.25 in these fixtures). Override per
     * call via [assertChannelClose]'s `eps` only when a test needs a tighter
     * band.
     */
    const val DEFAULT_EPS: Float = 0.15f

    /**
     * Rasterize [doc] at [size] over an opaque [background] and return its
     * pixel map. The one headless-render sampling entry point: replaces the
     * per-file `pixels(doc)` copies. [onIssue] forwards rasterize diagnostics
     * (used by the `<image>` tests that assert on warnings).
     */
    internal fun rasterizeToPixels(
        doc: SvgDocument,
        size: IntSize = DEFAULT_CANVAS,
        background: Color = Color.White,
        fontResolver: RasterFontResolver? = null,
        onIssue: (SvgIssue) -> Unit = {},
    ): PixelMap =
        runBlocking {
            VektorRasterizer.rasterize(
                document = doc,
                size = PixelSize(width = size.width, height = size.height),
                background = ArgbColor(argb = (background).toArgb()),
                fontResolver = fontResolver,
                onIssue = onIssue,
            )
        }.bitmap.toRasterPixelMap()

    /**
     * How many pixels of the drawings [first] and [second], the content of a 400x200 `<svg>`, differ
     * by more than [DEFAULT_EPS] in a channel. Fails when [first] draws nothing.
     */
    internal fun differingPixels(
        first: String,
        second: String,
    ): Int {
        val one = pixelsOf(content = first)
        val two = pixelsOf(content = second)
        assertTrue(
            actual = one.inkIn(x0 = 0, y0 = 0, x1 = one.width, y1 = one.height) > 0,
            message = "nothing drawn: $first",
        )
        return (0 until one.width * one.height).count { i ->
            val a = one[i % one.width, i / one.width]
            val b = two[i % one.width, i / one.width]
            maxOf(a = abs(x = a.red - b.red), b = abs(x = a.green - b.green), c = abs(x = a.blue - b.blue)) >
                DEFAULT_EPS
        }
    }

    /**
     * Assert color channel [actual] is within [eps] of [expected], failing
     * with [message] (or a default) otherwise. The one channel-closeness
     * assert for the headless render suite.
     */
    fun assertChannelClose(
        expected: Float,
        actual: Float,
        eps: Float = DEFAULT_EPS,
        message: String? = null,
    ) {
        assertTrue(
            actual = abs(x = expected - actual) <= eps,
            message = message ?: "expected $actual within $eps of $expected",
        )
    }

    /** The drawing of [content] in a 400x200 `<svg>`, over white. */
    internal fun pixelsOf(content: String): PixelMap {
        val svg = """<svg xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 400 200">$content</svg>"""
        return rasterizeToPixels(
            doc =
                runBlocking {
                    VektorParser.parse(xml = svg).doc
                },
            size = IntSize(width = 400, height = 200),
        )
    }
}

/** Count pixels darker than 0.5 luma inside a half-open pixel rectangle. */
internal fun PixelMap.inkIn(
    x0: Int,
    y0: Int,
    x1: Int,
    y1: Int,
): Int {
    var count = 0
    for (y in y0 until y1) {
        for (x in x0 until x1) {
            val c = this[x, y]
            if (0.299f * c.red + 0.587f * c.green + 0.114f * c.blue < 0.5f) {
                count++
            }
        }
    }
    return count
}
