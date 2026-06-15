package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.rasterize
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.assertTrue

/**
 * JVM/Skiko-only pixel helpers shared across the render headless tests,
 * replacing the `pixels()` / `assertClose()` copies pasted into every
 * `*RenderTest`. Lives in `jvmTest` (not `commonTest`): it depends on
 * Compose-graphics + Skiko + `runBlocking`, none of which exist in
 * `commonTest`, and it has no cross-module reach (only render's headless
 * tests use it).
 *
 * Issue #53 migrates the remaining `pixels()` / `assertBlue` /
 * `assertWhite` / `assertClose` copies in here and deletes the locals;
 * #52 only stands the object up with the one real helper.
 */
internal object RenderTestSupport {
    /**
     * Rasterize [doc] at 64×64 over an opaque white background and return
     * its pixel map. The canonical headless-render sampling setup: a
     * 64×64 viewBox rendered 1:1 so assertions can sample pixels by
     * integer coordinate.
     */
    fun pixels(doc: SvgDocument): PixelMap =
        runBlocking {
            rasterize(doc, IntSize(64, 64), background = Color.White)
        }.toPixelMap()

    /**
     * Assert two color channels are within [tolerance] of each other,
     * failing with [message] (or a sensible default) otherwise.
     */
    fun assertClose(
        expected: Float,
        actual: Float,
        tolerance: Float = 0.02f,
        message: String? = null,
    ) {
        assertTrue(
            abs(expected - actual) <= tolerance,
            message ?: "expected $actual to be within $tolerance of $expected",
        )
    }
}
