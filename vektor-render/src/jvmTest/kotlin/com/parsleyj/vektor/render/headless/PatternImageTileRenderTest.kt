package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.append
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Pixel evidence for STR-7 (#187): a `<pattern>` whose tile is a raster
 * `<image>` must produce non-background pixels when used to fill a rect.
 *
 * Failure mode at current code (all four short-circuits active):
 * 1. `loadAssets` skips `SvgPattern.tile` → the tile image stays
 *    [com.parsleyj.vektor.core.ImageRef.Unresolved].
 * 2. `projectTileChild` returns `null` for `SvgImage` → tile is empty.
 * 3. The pattern paints nothing → the filled rect stays background (white).
 *
 * The test asserts that pixels inside the filled rect are NOT all white,
 * which RED-fails today and will GREEN-pass after STR-7 lands.
 *
 * Reuses the same 8×8 PNG data-URI as [ImageRenderTest] (top half red,
 * bottom half blue) — no new fixture needed.
 */
class PatternImageTileRenderTest {
    /**
     * An 8×8 PNG: top half red (rows 0–3), bottom half blue (rows 4–7).
     * Same payload as [ImageRenderTest.pngDataUri].
     */
    private val pngDataUri =
        "data:image/png;base64," +
            "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="

    @Test
    fun `pattern with an image tile rasterizes the image into the fill`() {
        // Arrange: a pattern whose tile is the 8x8 PNG image (data-URI),
        // used to fill a 64×64 rect in a 64×64 canvas.
        //
        // The pattern tile is a single <image> with userSpaceOnUse coordinates:
        //   tile = [image(href=pngDataUri, x=0, y=0, width=8, height=8)]
        //   patternWidth=8, patternHeight=8, patternUnits=userSpaceOnUse
        //
        // This tiles the 8×8 image across the 64×64 rect (8×8 grid of tiles).
        // The top half of each tile is red; the bottom half is blue.
        // We sample pixels that should be RED (top area of the first tile)
        // and pixels that should be BLUE (bottom area of the first tile).
        //
        // Under the current broken code, the tile image is never loaded and
        // projectTileChild drops it → the whole rect stays white background.
        val tileImage =
            Build.image(
                href = ImageRef.Unresolved(pngDataUri),
                x = 0f,
                y = 0f,
                width = 8f,
                height = 8f,
            )
        val pat =
            Build.pattern(
                id = "imgpat",
                tile = persistentListOf(tileImage),
                width = Length(8f, LengthUnit.USER),
                height = Length(8f, LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val refRect =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 64f,
                height = 64f,
                style = Style(fill = Paint.Ref("imgpat")),
            )
        // Build a base document, then append the pattern and the ref-rect to
        // the root svg using the public append API (avoids calling
        // SvgDocument.wrap which is internal to vektor-core).
        val baseDoc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) { }
            }
        val doc =
            baseDoc
                .append(baseDoc.root.nodeId, pat)
                .append(baseDoc.root.nodeId, refRect)

        val px = RenderTestSupport.rasterizeToPixels(doc)

        // The 8×8 tile's top half (rows 0-3 of the tile) should be red.
        // (2, 2) is inside the red half of the first tile instance.
        val topSample = px[2, 2]
        assertTrue(
            topSample.red > 0.85f && topSample.blue < 0.2f,
            "top of first tile should be red; got $topSample. " +
                "FAILS at current code: tile image is never loaded/projected so rect stays white.",
        )

        // The 8×8 tile's bottom half (rows 4-7 of the tile = canvas y=4..7).
        // (2, 6) is inside the blue half of the first tile instance.
        val bottomSample = px[2, 6]
        assertTrue(
            bottomSample.blue > 0.85f && bottomSample.red < 0.2f,
            "bottom of first tile should be blue; got $bottomSample. " +
                "FAILS at current code: tile image is never loaded/projected so rect stays white.",
        )
    }
}
