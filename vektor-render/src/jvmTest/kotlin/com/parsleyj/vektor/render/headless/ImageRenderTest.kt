package com.parsleyj.vektor.render.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.MeetOrSlice
import com.parsleyj.vektor.core.ParAlignment
import com.parsleyj.vektor.core.PreserveAspectRatio
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.rasterize
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pixel evidence for `<image>` (issue 16): a data-URI PNG decodes,
 * scales into its destination rect, honours preserveAspectRatio, and
 * a missing image leniently reserves bounds, paints nothing, and
 * reports through `onIssue`.
 */
class ImageRenderTest {
    /** An 8×8 PNG: rows 0-3 pure red, rows 4-7 pure blue. */
    private val pngDataUri =
        "data:image/png;base64," +
            "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="

    private fun render(
        doc: SvgDocument,
        onIssue: (SvgIssue) -> Unit = {},
    ) = runBlocking {
        rasterize(doc, IntSize(64, 64), background = Color.White, onIssue = onIssue)
    }.toPixelMap()

    @Test
    fun `a data-uri image decodes and scales into its dst rect`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    image(href = pngDataUri, x = 0f, y = 0f, width = 64f, height = 64f)
                }
            }
        val px = render(doc)
        assertTrue(px[32, 16].red > 0.9f && px[32, 16].blue < 0.1f, "top half red; got ${px[32, 16]}")
        assertTrue(px[32, 48].blue > 0.9f && px[32, 48].red < 0.1f, "bottom half blue; got ${px[32, 48]}")
    }

    @Test
    fun `meet fit letterboxes a non-matching dst`() {
        // Square 8×8 source into a 64×32 dst with xMidYMid meet: the
        // image scales to 32×32 centred horizontally; the left strip
        // stays background.
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    image(href = pngDataUri, x = 0f, y = 0f, width = 64f, height = 32f)
                }
            }
        val px = render(doc)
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
                    image(
                        href = pngDataUri,
                        x = 0f,
                        y = 0f,
                        width = 64f,
                        height = 32f,
                        preserveAspectRatio = PreserveAspectRatio(ParAlignment.XMID_YMID, MeetOrSlice.SLICE),
                    )
                }
            }
        val px = render(doc)
        assertTrue(px[4, 8].red > 0.9f && px[4, 8].green < 0.1f, "slice covers the full width; got ${px[4, 8]}")
        assertTrue(px[32, 24].blue > 0.9f, "lower band of the visible slice = blue; got ${px[32, 24]}")
        assertTrue(px[32, 48].red > 0.9f && px[32, 48].green > 0.9f, "below dst stays background; got ${px[32, 48]}")
    }

    @Test
    fun `a missing image reserves bounds paints nothing and reports`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    image(href = "file:nope.png", x = 0f, y = 0f, width = 64f, height = 64f)
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val px = render(doc) { issues += it }
        assertTrue(
            px[32, 32].red > 0.95f && px[32, 32].green > 0.95f && px[32, 32].blue > 0.95f,
            "the dst area stays background; got ${px[32, 32]}",
        )
        assertTrue(
            issues.any { it.severity == Severity.Warning },
            "the missing image surfaces a warning; got $issues",
        )
    }

    @Test
    fun `decoded garbage bytes stay unresolved with a warning`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 64f, 64f)) {
                    image(href = "data:image/png;base64,AAAA", x = 0f, y = 0f, width = 64f, height = 64f)
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val px = render(doc) { issues += it }
        assertEquals(1f, px[32, 32].red, "nothing painted")
        assertTrue(issues.isNotEmpty(), "the failed decode surfaces an issue")
    }
}
