package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.MeetOrSlice
import com.parsleyj.vektor.core.ParAlignment
import com.parsleyj.vektor.core.PreserveAspectRatio
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.document
import com.parsleyj.vektor.core.image
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(Build.image(href = pngDataUri, x = 0f, y = 0f, width = 64f, height = 64f))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        assertTrue(px[32, 16].red > 0.9f && px[32, 16].blue < 0.1f, "top half red; got ${px[32, 16]}")
        assertTrue(px[32, 48].blue > 0.9f && px[32, 48].red < 0.1f, "bottom half blue; got ${px[32, 48]}")
    }

    @Test
    fun `image at half opacity composites as a 50 percent blend over white`() {
        // Characterization pin (issue #41): the image carries its OWN
        // element opacity, so this exercises the image-opacity route that
        // is being unified onto `withGroupAlpha`. The top half is pure
        // red, the bottom half pure blue; over a white background at
        // opacity 0.5 each samples to a clean half-blend toward white —
        // the minority/background channels land at ≈0.5. Equal pixels
        // before and after the refactor prove the route through
        // `withGroupAlpha(node.opacity, node.dst)` is output-neutral.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(
                        Build.image(
                            href = pngDataUri,
                            x = 0f,
                            y = 0f,
                            width = 64f,
                            height = 64f,
                            style = Style(opacity = 0.5f),
                        ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val top = px[32, 16]
        RenderTestSupport.assertChannelClose(1.0f, top.red, message = "top half: red channel stays saturated; got $top")
        RenderTestSupport.assertChannelClose(0.5f, top.green, message = "top half: green blends halfway to white; got $top")
        RenderTestSupport.assertChannelClose(0.5f, top.blue, message = "top half: blue blends halfway to white; got $top")
        val bottom = px[32, 48]
        RenderTestSupport.assertChannelClose(1.0f, bottom.blue, message = "bottom half: blue channel stays saturated; got $bottom")
        RenderTestSupport.assertChannelClose(0.5f, bottom.green, message = "bottom half: green blends halfway to white; got $bottom")
        RenderTestSupport.assertChannelClose(0.5f, bottom.red, message = "bottom half: red blends halfway to white; got $bottom")
    }

    @Test
    fun `image at zero opacity paints nothing and the background shows through`() {
        // Characterization pin (issue #41): at opacity 0 the image
        // contributes no pixels, so the destination rect stays pure
        // white background. Pins the `withGroupAlpha(<=0)` short-circuit
        // equivalence to the old `drawImage(alpha = 0)` (both paint
        // nothing) so the refactor cannot silently leak the image in.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(
                        Build.image(
                            href = pngDataUri,
                            x = 0f,
                            y = 0f,
                            width = 64f,
                            height = 64f,
                            style = Style(opacity = 0f),
                        ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val center = px[32, 32]
        assertTrue(
            center.red > 0.95f && center.green > 0.95f && center.blue > 0.95f,
            "the dst area stays white background; got $center",
        )
    }

    @Test
    fun `meet fit letterboxes a non-matching dst`() {
        // Square 8×8 source into a 64×32 dst with xMidYMid meet: the
        // image scales to 32×32 centred horizontally; the left strip
        // stays background.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(Build.image(href = pngDataUri, x = 0f, y = 0f, width = 64f, height = 32f))
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        assertTrue(px[4, 8].red > 0.9f && px[4, 8].green > 0.9f, "letterbox strip = background; got ${px[4, 8]}")
        assertTrue(px[32, 8].red > 0.9f && px[32, 8].green < 0.1f, "centred content top = red; got ${px[32, 8]}")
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
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(
                        Build.image(
                            href = pngDataUri,
                            x = 0f,
                            y = 0f,
                            width = 64f,
                            height = 32f,
                            preserveAspectRatio = PreserveAspectRatio(ParAlignment.XMID_YMID, MeetOrSlice.SLICE),
                        ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        assertTrue(px[4, 8].red > 0.9f && px[4, 8].green < 0.1f, "slice covers the full width; got ${px[4, 8]}")
        assertTrue(px[32, 24].blue > 0.9f, "lower band of the visible slice = blue; got ${px[32, 24]}")
        assertTrue(px[32, 48].red > 0.9f && px[32, 48].green > 0.9f, "below dst stays background; got ${px[32, 48]}")
    }

    @Test
    fun `a missing image reserves bounds paints nothing and reports`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(Build.image(href = "file:nope.png", x = 0f, y = 0f, width = 64f, height = 64f))
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val px = RenderTestSupport.rasterizeToPixels(doc, onIssue = { issues += it })
        assertTrue(
            px[32, 32].red > 0.95f && px[32, 32].green > 0.95f && px[32, 32].blue > 0.95f,
            "the dst area stays background; got ${px[32, 32]}",
        )
        assertTrue(
            issues.any { it.severity == Severity.Warning },
            "the missing image surfaces a warning; got $issues",
        )
    }

    /**
     * A foreign decoder's key the built-in renderer does not recognise.
     * Implements [ImageRef.CustomKey] — the open escape hatch a non-built-in
     * [com.parsleyj.vektor.core.ImageDecoder] mints. The renderer carries no
     * `is`-branch that draws it, so the lenient contract ("reserve the bounds,
     * paint nothing") must apply, exactly as for [ImageRef.Unresolved].
     */
    private object ForeignKey : ImageRef.CustomKey

    @Test
    fun `a foreign CustomKey image reserves bounds and paints nothing`() {
        // Characterization pin (issue #43): an already-resolved image whose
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
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(
                        Build.image(
                            href = ImageRef.Resolved(ForeignKey, width = 8, height = 8),
                            x = 0f,
                            y = 0f,
                            width = 64f,
                            height = 64f,
                        ),
                    )
                }
            }
        val px = RenderTestSupport.rasterizeToPixels(doc)
        val center = px[32, 32]
        assertTrue(
            center.red > 0.95f && center.green > 0.95f && center.blue > 0.95f,
            "an unrecognised foreign key paints nothing; dst stays background; got $center",
        )
    }

    @Test
    fun `decoded garbage bytes stay unresolved with a warning`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    add(Build.image(href = "data:image/png;base64,AAAA", x = 0f, y = 0f, width = 64f, height = 64f))
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val px = RenderTestSupport.rasterizeToPixels(doc, onIssue = { issues += it })
        assertEquals(1f, px[32, 32].red, "nothing painted")
        assertTrue(issues.isNotEmpty(), "the failed decode surfaces an issue")
    }
}
