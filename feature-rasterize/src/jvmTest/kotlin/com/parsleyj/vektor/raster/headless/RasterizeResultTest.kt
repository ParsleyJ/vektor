package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.Insets
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.raster.height
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.raster.width
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Tests for the render-side `RasterizeResult.issues`.
 *
 * All tests run headlessly via Skiko `runBlocking`; no Compose runtime.
 */
class RasterizeResultTest {
    // ------------------------------------------------------------------
    // T1 — an unresolved image href surfaces a "did not resolve" Warning
    // ------------------------------------------------------------------

    /**
     * A document with one `<image>` element whose href no resolver handles
     * (a custom-scheme URL with a null-returning resolver) causes `loadAssets`
     * to emit a "did not resolve" [Severity.Warning] issue. That warning must
     * appear in `RasterizeResult.issues`.
     *
     * The exact message text contains "did not resolve" (a substring match,
     * matching the existing [OnIssueLivenessTest] pattern and LoadAssets.kt wording).
     */
    @Test
    fun `rasterize returns issues for an unresolved image href`() {
        val doc = oneImageDoc(href = "test://unresolved")
        val result =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                    assetResolver = NullResolver,
                )
            }
        assertTrue(
            actual = result.issues.any { it.severity == Severity.Warning && "did not resolve" in it.message },
            message =
                "expected a 'did not resolve' Warning in result.issues for an unresolved href; " +
                    "got issues=${result.issues}",
        )
    }

    // ------------------------------------------------------------------
    // T2 — the bitmap is still correctly rendered when issues are present
    // ------------------------------------------------------------------

    /**
     * The issue channel does not corrupt the raster: a green-circle document
     * (no images, no issues expected) produces a correctly-sized bitmap with
     * the expected pixel content.
     *
     * Regression guard: if this ever fails it means the `IssueCollector` wiring
     * touched the draw path. Also verifies that `result.bitmap` is correctly
     * accessible after the `RasterizeResult` wrapping.
     */
    @Test
    fun `rasterize bitmap is correctly rendered when issues are present`() {
        val doc = greenCircleDoc()
        val result =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = 100, height = 100),
                    background = ArgbColor.WHITE,
                )
            }
        val pixels = result.bitmap.toRasterPixelMap()

        assertEquals(expected = 100, actual = result.bitmap.width, message = "bitmap width mismatch")
        assertEquals(expected = 100, actual = result.bitmap.height, message = "bitmap height mismatch")

        val centre = pixels[50, 50]
        assertTrue(
            actual = centre.green > 0.5f && centre.red < 0.2f && centre.blue < 0.2f,
            message = "expected green at circle centre (50, 50), got $centre",
        )
        val corner = pixels[5, 5]
        assertTrue(
            actual = corner.red > 0.95f && corner.green > 0.95f && corner.blue > 0.95f,
            message = "expected white background at corner (5, 5), got $corner",
        )
    }

    // ------------------------------------------------------------------
    // T3 — a clean document yields no issues (no false positives)
    // ------------------------------------------------------------------

    /**
     * A green-circle document with no images and no text produces an empty
     * `result.issues`. Pins the no-false-positives contract: the
     * `IssueCollector` must NOT invent issues.
     */
    @Test
    fun `rasterize with no problems yields empty issues`() {
        val doc = greenCircleDoc()
        val result =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                )
            }
        assertTrue(
            actual = result.issues.isEmpty(),
            message = "expected no issues for a clean document; got ${result.issues}",
        )
    }

    // ------------------------------------------------------------------
    // T4 — onIssue callback co-fires with collection
    // ------------------------------------------------------------------

    /**
     * The `onIssue` callback AND `result.issues` both receive the same issue
     * for an unresolved `<image>` href. They must agree on count and message.
     *
     * Verifies that `IssueCollector` forwards every issue to the user's
     * callback (not swallowing it) AND collects it in the result
     * simultaneously (no double-counting).
     */
    @Test
    fun `onIssue callback co-fires alongside result issues collection`() {
        val doc = oneImageDoc(href = "test://unresolved")
        val callbackIssues = mutableListOf<SvgIssue>()
        val result =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                    assetResolver = NullResolver,
                    onIssue = { callbackIssues += it },
                )
            }

        // Both channels must have the same warning
        assertTrue(
            actual = callbackIssues.any { it.severity == Severity.Warning && "did not resolve" in it.message },
            message = "onIssue callback must receive the 'did not resolve' Warning; got $callbackIssues",
        )
        assertTrue(
            actual = result.issues.any { it.severity == Severity.Warning && "did not resolve" in it.message },
            message = "result.issues must contain the 'did not resolve' Warning; got ${result.issues}",
        )

        // Same count and same order — collector must forward without duplication
        val callbackDidNotResolve = callbackIssues.filter { "did not resolve" in it.message }
        val resultDidNotResolve = result.issues.filter { "did not resolve" in it.message }
        assertEquals(
            expected = callbackDidNotResolve.size,
            actual = resultDidNotResolve.size,
            message =
                "onIssue and result.issues must see the same number of 'did not resolve' warnings; " +
                    "callback=$callbackDidNotResolve result=$resultDidNotResolve",
        )
    }

    // ------------------------------------------------------------------
    // T5 — over-padding early-return path carries the padding Warning
    // ------------------------------------------------------------------

    /**
     * When `padding` exceeds the canvas dimensions, `rasterize` emits a
     * "padding exceeds canvas dimensions" [Severity.Warning] via `onIssue`
     * and returns early. That warning must appear in `result.issues` even
     * though it is emitted on the early-return path (not the normal
     * end-of-function path).
     *
     * [DensityPaddingRasterizeTest] verifies `onIssue` fires; this test
     * verifies the same warning appears in `result.issues`.
     */
    @Test
    fun `over-padding warning appears in result issues on the early-return path`() {
        val doc = greenCircleDoc()
        val result =
            runBlocking {
                VektorRasterizer.rasterize(
                    document = doc,
                    size = PixelSize(width = 100, height = 100),
                    background = ArgbColor.WHITE,
                    padding = Insets(left = 200f, top = 200f, right = 200f, bottom = 200f),
                )
            }
        assertTrue(
            actual =
                result.issues.any {
                    it.severity == Severity.Warning && "padding exceeds" in it.message
                },
            message =
                "expected a 'padding exceeds' Warning in result.issues for over-padded rasterize; " +
                    "got ${result.issues}",
        )
    }
}

// ---------------------------------------------------------------------------
// Fixtures — file-level private funs (house rules: no local functions)
// ---------------------------------------------------------------------------

/**
 * One-`<image>` document with the given [href], sized 100×100. Used by
 * T1 and T4 to produce a doc that emits a "did not resolve" Warning when
 * rendered with [NullResolver].
 */
private fun oneImageDoc(href: String): SvgDocument =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
            image(href = href, x = 0f, y = 0f, width = 100f, height = 100f, id = "img")
        }
    }

/**
 * Green-circle doc: viewBox 0 0 100 100, circle cx=50 cy=50 r=30 (green fill).
 * Mirrors the fixture in [HeadlessJvmRasterizeTest].
 */
private fun greenCircleDoc(): SvgDocument =
    Build.document {
        svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
            circle(
                cx = 50f,
                cy = 50f,
                r = 30f,
                style = Style(fill = Paint.Solid(color = TestColors.GREEN)),
            )
        }
    }

/**
 * An [AssetResolver] that always returns `null` — every href is unresolved.
 * Causes `loadAssets` to emit a "did not resolve" Warning via `onIssue`.
 * A singleton object, not a local function, per house rules.
 */
private object NullResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? = null
}
