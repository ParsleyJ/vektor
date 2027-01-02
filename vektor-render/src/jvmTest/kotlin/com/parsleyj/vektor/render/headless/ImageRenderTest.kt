package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Pixel evidence for `<image>`: a data-URI PNG decodes,
 * scales into its destination rect, honours preserveAspectRatio, and
 * a missing image leniently reserves bounds, paints nothing, and
 * reports through `onIssue`.
 */
class ImageRenderTest {
    /** An 8×8 PNG: rows 0-3 pure red, rows 4-7 pure blue. */
    private val pngDataUri =
        "data:image/png;base64," +
            "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="

    @Test
    fun `a data-uri image decodes and scales into its dst rect`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(href = pngDataUri, x = 0f, y = 0f, width = 64f, height = 64f)
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertTrue(
            actual = px[32, 16].red > 0.9f && px[32, 16].blue < 0.1f,
            message = "top half red; got ${px[32, 16]}",
        )
        assertTrue(
            actual = px[32, 48].blue > 0.9f && px[32, 48].red < 0.1f,
            message = "bottom half blue; got ${px[32, 48]}",
        )
    }

    @Test
    fun `image at half opacity composites as a 50 percent blend over white`() {
        // Characterization pin: the image carries its OWN
        // element opacity, so this exercises the image-opacity route that
        // is being unified onto `withGroupAlpha`. The top half is pure
        // red, the bottom half pure blue; over a white background at
        // opacity 0.5 each samples to a clean half-blend toward white —
        // the minority/background channels land at ≈0.5. Equal pixels
        // before and after the refactor prove the route through
        // `withGroupAlpha(node.opacity, node.dst)` is output-neutral.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(
                        href = pngDataUri,
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(opacity = 0.5f),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        val top = px[32, 16]
        RenderTestSupport.assertChannelClose(
            expected = 1.0f,
            actual = top.red,
            message = "top half: red channel stays saturated; got $top",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = top.green,
            message = "top half: green blends halfway to white; got $top",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = top.blue,
            message = "top half: blue blends halfway to white; got $top",
        )
        val bottom = px[32, 48]
        RenderTestSupport.assertChannelClose(
            expected = 1.0f,
            actual = bottom.blue,
            message = "bottom half: blue channel stays saturated; got $bottom",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = bottom.green,
            message = "bottom half: green blends halfway to white; got $bottom",
        )
        RenderTestSupport.assertChannelClose(
            expected = 0.5f,
            actual = bottom.red,
            message = "bottom half: red blends halfway to white; got $bottom",
        )
    }

    @Test
    fun `image at zero opacity paints nothing and the background shows through`() {
        // Characterization pin: at opacity 0 the image
        // contributes no pixels, so the destination rect stays pure
        // white background. Pins the `withGroupAlpha(<=0)` short-circuit
        // equivalence to the old `drawImage(alpha = 0)` (both paint
        // nothing) so the refactor cannot silently leak the image in.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(
                        href = pngDataUri,
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                        style = Style(opacity = 0f),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        val center = px[32, 32]
        assertTrue(
            actual = center.red > 0.95f && center.green > 0.95f && center.blue > 0.95f,
            message = "the dst area stays white background; got $center",
        )
    }

    @Test
    fun `meet fit letterboxes a non-matching dst`() {
        // Square 8×8 source into a 64×32 dst with xMidYMid meet: the
        // image scales to 32×32 centred horizontally; the left strip
        // stays background.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(href = pngDataUri, x = 0f, y = 0f, width = 64f, height = 32f)
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertTrue(
            actual = px[4, 8].red > 0.9f && px[4, 8].green > 0.9f,
            message = "letterbox strip = background; got ${px[4, 8]}",
        )
        assertTrue(
            actual = px[32, 8].red > 0.9f && px[32, 8].green < 0.1f,
            message = "centred content top = red; got ${px[32, 8]}",
        )
    }

    @Test
    fun `slice fit fills the dst and clips the overflow`() {
        // 8×8 into 64×32 with slice: scale fills the 64-wide axis
        // (8×), the 64-tall scaled image is clipped to the 32-tall
        // dst — the visible band is centred vertically, so the top
        // row of the DST shows the source's upper-middle (still red),
        // and nothing paints below dst.
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(
                        href = pngDataUri,
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 32f,
                        preserveAspectRatio =
                            PreserveAspectRatio(
                                align = ParAlignment.XMID_YMID,
                                meetOrSlice = MeetOrSlice.SLICE,
                            ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        assertTrue(
            actual = px[4, 8].red > 0.9f && px[4, 8].green < 0.1f,
            message = "slice covers the full width; got ${px[4, 8]}",
        )
        assertTrue(
            actual = px[32, 24].blue > 0.9f,
            message = "lower band of the visible slice = blue; got ${px[32, 24]}",
        )
        assertTrue(
            actual = px[32, 48].red > 0.9f && px[32, 48].green > 0.9f,
            message = "below dst stays background; got ${px[32, 48]}",
        )
    }

    @Test
    fun `a missing image reserves bounds paints nothing and reports`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(href = "file:nope.png", x = 0f, y = 0f, width = 64f, height = 64f)
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val px = RenderTestSupport.rasterizeToPixels(doc = doc, onIssue = { issues += it })
        assertTrue(
            actual = px[32, 32].red > 0.95f && px[32, 32].green > 0.95f && px[32, 32].blue > 0.95f,
            message = "the dst area stays background; got ${px[32, 32]}",
        )
        assertTrue(
            actual = issues.any { it.severity == Severity.Warning },
            message = "the missing image surfaces a warning; got $issues",
        )
    }

    /**
     * A foreign decoder's key the built-in renderer does not recognise.
     * Implements [ImageRef.CustomKey] — the open escape hatch a non-built-in
     * [com.parsleyj.vektor.document.ImageDecoder] mints. The renderer carries no
     * `is`-branch that draws it, so the lenient contract ("reserve the bounds,
     * paint nothing") must apply, exactly as for [ImageRef.Unresolved].
     */
    private object ForeignKey : ImageRef.CustomKey

    @Test
    fun `a foreign CustomKey image reserves bounds and paints nothing`() {
        // Characterization pin: an already-resolved image whose
        // key is a foreign CustomKey the renderer does not recognise flows
        // straight through the render path (loadAssets leaves Resolved refs
        // untouched) into drawImage's inner `when (key)`. The built-in
        // renderer draws only its own native key; an unrecognised CustomKey
        // is skipped, so the dst rect stays pure white background — the same
        // behaviour the old `else -> return` produced, now pinned across the
        // seal-Key/CustomKey refactor (it would go RED if the branch were
        // mis-converted to draw, e.g. `is CustomKey -> bitmap` or a
        // draw-everything `else`).
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(
                        href = ImageRef.Resolved(key = ForeignKey, width = 8, height = 8),
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 64f,
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc = doc)
        val center = px[32, 32]
        assertTrue(
            actual = center.red > 0.95f && center.green > 0.95f && center.blue > 0.95f,
            message = "an unrecognised foreign key paints nothing; dst stays background; got $center",
        )
    }

    @Test
    fun `decoded garbage bytes stay unresolved with a warning`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 64f, height = 64f)) {
                    image(href = "data:image/png;base64,AAAA", x = 0f, y = 0f, width = 64f, height = 64f)
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val px = RenderTestSupport.rasterizeToPixels(doc = doc, onIssue = { issues += it })
        assertEquals(expected = 1f, actual = px[32, 32].red, message = "nothing painted")
        assertTrue(actual = issues.isNotEmpty(), message = "the failed decode surfaces an issue")
    }
}
