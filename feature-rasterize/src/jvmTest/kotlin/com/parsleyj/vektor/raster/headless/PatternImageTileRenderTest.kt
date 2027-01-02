package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence that a `<pattern>` whose tile is a raster
 * `<image>` must produce non-background pixels when used to fill a rect.
 *
 * The defect this pins (four short-circuits, now removed):
 * 1. `loadAssets` skipped `SvgPattern.tile` → the tile image stayed
 *    [com.parsleyj.vektor.document.ImageRef.Unresolved].
 * 2. The tile projection returned `null` for `SvgImage` → tile was empty.
 * 3. The pattern painted nothing → the filled rect stayed background (white).
 *
 * The test asserts that pixels inside the filled rect are NOT all white.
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
        val tileImage =
            Build.image(
                href = ImageRef.Unresolved(href = pngDataUri),
                x = 0f,
                y = 0f,
                width = 8f,
                height = 8f,
            )
        val pat =
            Build.pattern(
                id = "imgpat",
                tile = persistentListOf(tileImage),
                width = Length(value = 8f, unit = LengthUnit.USER),
                height = Length(value = 8f, unit = LengthUnit.USER),
                patternUnits = PatternUnits.USER_SPACE_ON_USE,
            )
        val refRect =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 64f,
                height = 64f,
                style = Style(fill = Paint.Ref(id = "imgpat")),
            )
        // Build a base document, then append the pattern and the ref-rect to
        // the root svg using the public append API (avoids calling
        // SvgDocument.fromRoot which is internal to vektor-core).
        val baseDoc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) { }
            }
        val doc =
            baseDoc
                .append(parentId = baseDoc.root.nodeId, child = pat)
                .append(parentId = baseDoc.root.nodeId, child = refRect)

        val px = RenderTestSupport.rasterizeToPixels(doc = doc)

        // The 8×8 tile's top half (rows 0-3 of the tile) should be red.
        // (2, 2) is inside the red half of the first tile instance.
        val topSample = px[2, 2]
        assertTrue(
            actual = topSample.red > 0.85f && topSample.blue < 0.2f,
            message =
                "top of first tile should be red; got $topSample. " +
                    "FAILS at current code: tile image is never loaded/projected so rect stays white.",
        )

        // The 8×8 tile's bottom half (rows 4-7 of the tile = canvas y=4..7).
        // (2, 6) is inside the blue half of the first tile instance.
        val bottomSample = px[2, 6]
        assertTrue(
            actual = bottomSample.blue > 0.85f && bottomSample.red < 0.2f,
            message =
                "bottom of first tile should be blue; got $bottomSample. " +
                    "FAILS at current code: tile image is never loaded/projected so rect stays white.",
        )
    }
}
