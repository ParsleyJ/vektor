package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.raster.Insets
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterImage
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.testsupport.TestColors
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Tests for the density + padding parameters of [VektorRasterizer.rasterize].
 *
 * T1, T2, T4, T5 and T6 pin the feature itself (pixel values, bitmap dimensions,
 * issue delivery); T3 is the regression pin that confirms `density=1` plus
 * zero padding leave the pipeline unchanged.
 */
class DensityPaddingRasterizeTest {
    // ------------------------------------------------------------------
    // T1 — padding leaves a background ring
    //
    // Rasterize the green-circle doc (viewBox 0 0 100 100, circle cx=50
    // cy=50 r=30) at IntSize(100, 100) with padding=Insets(20f, 20f, 20f, 20f).
    //
    // Expected geometry:
    //   padding=20dp @ density=1 → 20px inset on every edge.
    //   fit rect = 60×60 at offset (20, 20).
    //   circle r=30 in a 100×100 viewBox scaled into 60×60 →
    //     scale ≈ 0.6 → r_canvas ≈ 18px, centred at canvas (50, 50).
    //   Edge pixels and near-edge pixels are pure background (white).
    //
    // Flagged coordinate:
    //   [22, 50] — at padding=0 this pixel is inside the circle
    //   (canvas x=22 ≡ viewBox x=22; circle centred at x=50 with r=30 →
    //   x=22 is inside: |22-50|=28 < 30). At padding=20 the shrunk circle
    //   has r≈18 and is centred at canvas (50,50), so canvas x=22 is
    //   |22-50|=28 > 18 → outside → background.
    // ------------------------------------------------------------------

    @Test
    fun `padding leaves a background ring and insets the content`() {
        val doc = greenCircleDoc()
        val bitmap =
            rasterizeWithDensityPadding(
                doc = doc,
                size = IntSize(width = 100, height = 100),
                density = Density(density = 1f),
                padding = Insets(left = 20f, top = 20f, right = 20f, bottom = 20f),
            )
        val pixels = bitmap.toRasterPixelMap()

        // Bitmap dimensions must be unchanged by padding (padding shrinks the
        // fit rect, not the output bitmap).
        assertTrue(
            actual = pixels.width == 100 && pixels.height == 100,
            message = "bitmap should remain 100×100 when padding is applied, got ${pixels.width}×${pixels.height}",
        )

        // Outer ring pixels must be background (white): sample left/right/top/bottom
        // edges and just-inside-the-margin positions.
        val edgeSamples =
            listOf(
                2 to 50,
                97 to 50,
                50 to 2,
                50 to 97,
                18 to 50, // just inside the 20px left margin
            )
        for (sample in edgeSamples) {
            val x = sample.first
            val y = sample.second
            val px = pixels[x, y]
            assertTrue(
                actual = px.red > 0.85f && px.green > 0.85f && px.blue > 0.85f,
                message = "outer ring pixel ($x, $y) should be white background, got $px",
            )
        }

        // A pixel that is inside the circle at padding=0 must become background
        // at padding=20.
        // Note: (22, 50) is green at padding=0 (|22-50|=28 < r=30)
        // and must be white at padding=20 (circle shrinks to r≈18; |22-50|=28 > 18).
        val flaggedPx = pixels[22, 50]
        assertTrue(
            actual = flaggedPx.red > 0.85f && flaggedPx.green > 0.85f && flaggedPx.blue > 0.85f,
            message = "pixel (22, 50) should be white background at padding=20 (was green at padding=0), got $flaggedPx",
        )

        // The circle centre must remain green — the content is inset, not erased.
        val centrePx = pixels[50, 50]
        assertTrue(
            actual = centrePx.green > 0.5f && centrePx.red < 0.2f && centrePx.blue < 0.2f,
            message = "circle centre (50, 50) should remain green at padding=20, got $centrePx",
        )
    }

    // ------------------------------------------------------------------
    // T2 — density doubles output dimensions and scales content
    //
    // Rasterize the half-rect doc (viewBox 0 0 64 64, red rect x=0 y=0
    // width=32 height=64 — left half) at IntSize(64, 64) with
    // density=Density(2f).
    //
    // Expected geometry:
    //   pixelWidth = pixelHeight = round(64 * 2) = 128.
    //   headlessContentFit: viewBoxFit(64×64, Size(128,128)) → uniform scale 2.
    //   viewBox x=0..32 → canvas x=0..64 (left half of 128 bitmap).
    //
    //   Pixel (40, 64): canvas x=40 ≡ viewBox x=20 (inside the red rect).
    //   Pixel (90, 64): canvas x=90 ≡ viewBox x=45 (outside the red rect).
    //
    // These are the same physical coordinates as the existing
    // "rasterize scales viewBox content to the requested output size" test in
    // DocumentFitTest — reusing that expectation confirms the density path
    // produces the same result as an explicit 128×128 request.
    // ------------------------------------------------------------------

    @Test
    fun `density 2 doubles output dimensions and scales content`() {
        val doc = halfRectDoc()
        val bitmap =
            rasterizeWithDensityPadding(
                doc = doc,
                size = IntSize(width = 64, height = 64),
                density = Density(density = 2f),
                padding = Insets.ZERO,
            )
        val pixels = bitmap.toRasterPixelMap()

        // Bitmap must be 128×128 (logical 64×64 scaled by density=2).
        assertTrue(
            actual = pixels.width == 128 && pixels.height == 128,
            message = "bitmap should be 128×128 at density=2, got ${pixels.width}×${pixels.height}",
        )

        // Pixel inside the scaled red rect.
        val insidePx = pixels[40, 64]
        assertTrue(
            actual = insidePx.red > 0.5f && insidePx.green < 0.2f && insidePx.blue < 0.2f,
            message = "expected red fill at (40, 64) inside the density-scaled rect, got $insidePx",
        )

        // Pixel outside the rect (right half).
        val outsidePx = pixels[90, 64]
        assertTrue(
            actual = outsidePx.red > 0.95f && outsidePx.green > 0.95f && outsidePx.blue > 0.95f,
            message = "expected white background at (90, 64) outside the density-scaled rect, got $outsidePx",
        )
    }

    // ------------------------------------------------------------------
    // T3 — regression: density=1, padding=0 is pixel-identical to defaults
    //
    //
    // An explicit pin so that changes to the density/padding path cannot
    // accidentally regress the defaults.
    // ------------------------------------------------------------------

    @Test
    fun `density 1 and zero padding is pixel-identical to default-args rasterize`() {
        val doc = greenCircleDoc()
        val size = IntSize(width = 100, height = 100)

        val withDefaults = rasterizeWithBackground(doc = doc, size = size, background = Color.White)
        val withExplicit =
            rasterizeWithDensityPadding(
                doc = doc,
                size = size,
                density = Density(density = 1f),
                padding = Insets.ZERO,
            )

        val defaultPixels = withDefaults.toRasterPixelMap()
        val explicitPixels = withExplicit.toRasterPixelMap()

        // Size must match.
        assertTrue(
            actual =
                defaultPixels.width == explicitPixels.width &&
                    defaultPixels.height == explicitPixels.height,
            message =
                "bitmap dimensions differ: defaults=${defaultPixels.width}×${defaultPixels.height} " +
                    "explicit=${explicitPixels.width}×${explicitPixels.height}",
        )

        // Every pixel must be within channel tolerance (1e-4 is the
        // DocumentFitTest epsilon — this is an identity path so exact match
        // is expected, but Skia rounding may occasionally produce a ±1 LSB
        // difference, so we use the suite's standard DEFAULT_EPS).
        for (y in 0 until defaultPixels.height) {
            for (x in 0 until defaultPixels.width) {
                val d = defaultPixels[x, y]
                val e = explicitPixels[x, y]
                RenderTestSupport.assertChannelClose(
                    expected = d.red,
                    actual = e.red,
                    message = "red channel mismatch at ($x, $y): default=${d.red} explicit=${e.red}",
                )
                RenderTestSupport.assertChannelClose(
                    expected = d.green,
                    actual = e.green,
                    message = "green channel mismatch at ($x, $y): default=${d.green} explicit=${e.green}",
                )
                RenderTestSupport.assertChannelClose(
                    expected = d.blue,
                    actual = e.blue,
                    message = "blue channel mismatch at ($x, $y): default=${d.blue} explicit=${e.blue}",
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // T4 — encoder seam honours density
    //
    // `rasterizeToPng` must forward density through its call to `rasterize`
    // and `encode`. With density=2f on a 50×50 request, the encoded PNG
    // must decode to 100×100.
    // ------------------------------------------------------------------

    @Test
    fun `rasterizeToPng with density 2 produces a PNG with doubled dimensions`() {
        val doc = greenCircleDoc()
        val pngBytes =
            runBlocking {
                VektorRasterizer.rasterizeToPng(
                    document = doc,
                    size = PixelSize(width = 50, height = 50),
                    density = com.parsleyj.vektor.raster.Density(density = 2f),
                    background = ArgbColor.WHITE,
                )
            }

        assertTrue(actual = pngBytes.isNotEmpty(), message = "rasterizeToPng should produce non-empty bytes")
        val decoded = decodePngBytes(bytes = pngBytes)
        val pixels = decoded.toPixelMap()

        assertTrue(
            actual = pixels.width == 100 && pixels.height == 100,
            message =
                "decoded PNG should be 100×100 (logical 50×50 at density=2), " +
                    "got ${pixels.width}×${pixels.height}",
        )
    }

    // ------------------------------------------------------------------
    // T5 — degenerate over-padding: warn + blank bitmap (AC degenerate guard)
    //
    // When padding exceeds the canvas on all sides, the content fit rect
    // becomes non-positive. The contract (per the plan §2.3) is:
    //   - emit one SvgIssue(Severity.Warning, …) to onIssue
    //   - return a bitmap of the requested size (100×100) filled entirely
    //     with the background color (all pixels white)
    //   - draw no content
    //
    // The plan documents "warn + blank" in §2.3 as the intended behaviour
    // (vs. "clamp to 1px", "throw", etc.). If the contract changes, update
    // this test.
    // ------------------------------------------------------------------

    @Test
    fun `over-padding emits a warning issue and returns a blank background-only bitmap`() {
        val doc = greenCircleDoc()
        val issues = mutableListOf<SvgIssue>()
        val bitmap =
            rasterizeWithDensityPadding(
                doc = doc,
                size = IntSize(width = 100, height = 100),
                density = Density(density = 1f),
                padding = Insets(left = 200f, top = 200f, right = 200f, bottom = 200f),
                onIssue = issues::add,
            )
        val pixels = bitmap.toRasterPixelMap()

        // Bitmap dimensions must be unchanged (padding does not resize output).
        assertTrue(
            actual = pixels.width == 100 && pixels.height == 100,
            message = "bitmap should remain 100×100 even with over-padding, got ${pixels.width}×${pixels.height}",
        )

        // At least one Warning issue must have been delivered.
        val warnings = issues.filter { it.severity == com.parsleyj.vektor.document.Severity.Warning }
        assertTrue(
            actual = warnings.isNotEmpty(),
            message = "expected at least one Severity.Warning issue when padding exceeds canvas, got issues=$issues",
        )

        // Every pixel must be background (white) — no content drawn.
        for (y in 0 until pixels.height) {
            for (x in 0 until pixels.width) {
                val px = pixels[x, y]
                assertTrue(
                    actual = px.red > 0.85f && px.green > 0.85f && px.blue > 0.85f,
                    message = "pixel ($x, $y) should be white background in blank bitmap, got $px",
                )
            }
        }
    }

    // ------------------------------------------------------------------
    // T6 — density scales a document without a viewBox
    //
    // T2's document without its viewBox, at IntSize(64, 64) with
    // density=Density(2f).
    //
    // Expected geometry:
    //   pixelWidth = pixelHeight = round(64 * 2) = 128.
    //   headlessContentFit: no viewBox to fit → scale by density alone, 2.
    //   user x=0..32 → canvas x=0..64 (left half of 128 bitmap).
    //
    //   Pixel (40, 64): canvas x=40 ≡ user x=20 (inside the red rect; without
    //   the density scale the rect ends at canvas x=32).
    //   Pixel (90, 64): canvas x=90 ≡ user x=45 (outside the red rect).
    // ------------------------------------------------------------------

    @Test
    fun `density 2 scales a document without a viewBox`() {
        val bitmap =
            rasterizeWithDensityPadding(
                doc = halfRectDoc(viewBox = null),
                size = IntSize(width = 64, height = 64),
                density = Density(density = 2f),
                padding = Insets.ZERO,
            )
        val pixels = bitmap.toRasterPixelMap()

        val insidePx = pixels[40, 64]
        assertTrue(
            actual = insidePx.red > 0.5f && insidePx.green < 0.2f && insidePx.blue < 0.2f,
            message = "expected red fill at (40, 64) inside the density-scaled rect, got $insidePx",
        )

        val outsidePx = pixels[90, 64]
        assertTrue(
            actual = outsidePx.red > 0.95f && outsidePx.green > 0.95f && outsidePx.blue > 0.95f,
            message = "expected white background at (90, 64) outside the density-scaled rect, got $outsidePx",
        )
    }
}

// ---------------------------------------------------------------------------
// Fixtures — file-level private funs (house rules: no local functions, no
// closures over mutable vars).
// ---------------------------------------------------------------------------

/**
 * Green circle doc: viewBox 0 0 100 100, circle cx=50 cy=50 r=30 (green fill).
 * Used for T1 (padding ring), T3 (regression), T4 (encoder seam), T5 (degenerate).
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
 * Half-rect doc: viewBox 0 0 64 64, red rect covering the left half (x=0..32).
 * Used for T2 (density scaling), mirrors the fixture in DocumentFitTest. T6 passes a
 * `null` [viewBox] for the same shapes without one.
 */
private fun halfRectDoc(viewBox: Rect? = Rect(x = 0f, y = 0f, width = 64f, height = 64f)): SvgDocument =
    Build.document {
        svg(viewBox = viewBox) {
            rect(
                x = 0f,
                y = 0f,
                width = 32f,
                height = 64f,
                style = Style(fill = Paint.Solid(color = TestColors.RED)),
            )
        }
    }

/**
 * Rasterize [doc] at [size] with an opaque white background and the given
 * [density] and [padding], forwarding [onIssue] for diagnostics.
 *
 * Calls [VektorRasterizer.rasterize] directly (not [RenderTestSupport.rasterizeToPixels])
 * because the support helper does not expose the density/padding slots yet.
 */
private fun rasterizeWithDensityPadding(
    doc: SvgDocument,
    size: IntSize,
    density: Density,
    padding: Insets,
    onIssue: (SvgIssue) -> Unit = {},
): RasterImage =
    runBlocking {
        VektorRasterizer.rasterize(
            document = doc,
            size = PixelSize(width = size.width, height = size.height),
            density = com.parsleyj.vektor.raster.Density(density = density.density),
            background = ArgbColor.WHITE,
            padding = padding,
            onIssue = onIssue,
        )
    }.bitmap

/**
 * Rasterize [doc] at [size] using the default density and padding params,
 * with the given [background]. Used in T3 to produce the baseline bitmap.
 */
private fun rasterizeWithBackground(
    doc: SvgDocument,
    size: IntSize,
    background: Color,
): RasterImage =
    runBlocking {
        VektorRasterizer.rasterize(
            document = doc,
            size = PixelSize(width = size.width, height = size.height),
            background = ArgbColor(argb = (background).toArgb()),
        )
    }.bitmap

/**
 * Decode a PNG byte stream into a [ImageBitmap] via Java [ImageIO].
 * Mirrors the private [decodePng] helper in [RasterizeToPngTest] —
 * local copy because that function is not accessible from this file.
 */
private fun decodePngBytes(bytes: ByteArray): ImageBitmap {
    val image =
        ImageIO.read(ByteArrayInputStream(bytes))
            ?: error(message = "ImageIO could not decode PNG bytes (${bytes.size} B)")
    return image.toComposeImageBitmap()
}
