package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.ArgbColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.FontData
import com.parsleyj.vektor.RasterFontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.rasterFontResolverOf
import com.parsleyj.vektor.get
import com.parsleyj.vektor.render.headless.RenderTestSupport.assertChannelClose
import com.parsleyj.vektor.render.ssim.ssim
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.paint.Color as PaintColor

/**
 * End-to-end template smoke test: a card template arrives as
 * a plain SVG whose editable parts are tagged by id convention and whose
 * metadata rides in `data-*` (ADR-0025). The test parses the template, reads
 * the data map back, swaps the title text, the background colour and the
 * image through the `set()` lens API, and rasterizes the result with a
 * [FontResolver] over the bundled OFL Noto fonts (ADR-0026) so the text is
 * deterministic. The post-swap render is compared to one stored golden PNG
 * via the suite's SSIM mechanism, and the swapped content is also asserted
 * structurally at pixel level.
 */
internal class TemplateSmokeTest {
    @Test
    public fun `data attributes survive parsing on every tagged node`() {
        val doc = parseCard()
        assertEquals(mapOf("template" to "card", "panel" to "1"), doc.root.data)
        assertEquals(mapOf("slot" to "background", "theme" to "dark"), assertNotNull(doc.getElementById("color-bg")).data)
        assertEquals(mapOf("slot" to "image", "panel" to "1"), assertNotNull(doc.getElementById("hero-image")).data)
        assertEquals(mapOf("slot" to "title"), assertNotNull(doc.getElementById("text-title")).data)
        assertEquals("1", doc.get("hero-image", Attributes.data("panel")))
        assertEquals("title", doc.get("text-title", Attributes.data("slot")))
        assertNull(doc.get("text-title", Attributes.data("panel")))
    }

    @Test
    public fun `swapping text color and image changes pixels structurally`() {
        val before = rasterizeCard(parseCard())
        val after = rasterizeCard(swapTemplate(parseCard()))
        assertFalse(samePixels(before, after), "pre-swap and post-swap renders must differ")

        // The colour swap: the bottom-right corner is pure background rect.
        val corner = after[CARD.width - 4, CARD.height - 4]
        assertChannelClose(0.2f, corner.red, message = "swapped bg red channel; got $corner")
        assertChannelClose(0.65f, corner.green, message = "swapped bg green channel; got $corner")
        assertChannelClose(0.35f, corner.blue, message = "swapped bg blue channel; got $corner")

        // The image swap: (200, 60) is inside the image's top half — red in
        // the original PNG, yellow in the swapped one.
        assertTrue(before[200, 60].green < 0.2f, "pre-swap image top half is red; got ${before[200, 60]}")
        val image = after[200, 60]
        assertChannelClose(1f, image.red, message = "swapped image red channel; got $image")
        assertChannelClose(1f, image.green, message = "swapped image green channel; got $image")
        assertChannelClose(0f, image.blue, message = "swapped image blue channel; got $image")

        // The text swap: against a control with only colour and image swapped
        // the title band must differ (the title is white on a mid-tone green,
        // so a luma ink count cannot see it).
        val control = rasterizeCard(swapTemplate(parseCard(), swapText = false))
        assertTrue(bandDiffers(control, after, 20, 230, 340, 275), "swapped title must change the title band")
    }

    @Test
    public fun `swapped card rasterizeToPng matches the stored golden`() {
        val pngBytes =
            runBlocking {
                VektorRasterizer.rasterizeToPng(swapTemplate(parseCard()), PixelSize(CARD.width, CARD.height), background = ArgbColor.WHITE, fontResolver = cardResolver())
            }
        val actual = decodeTemplatePng(pngBytes)
        val golden = decodeTemplatePng(Files.readAllBytes(GOLDEN_PATH))
        assertEquals(golden.width, actual.width)
        assertEquals(golden.height, actual.height)
        val score = ssim(actual, golden)
        assertTrue(score >= GOLDEN_SSIM_FLOOR, "golden SSIM $score below $GOLDEN_SSIM_FLOOR")
    }
}

/** The template canvas: a ~400×300 card rasterized 1:1. */
private val CARD: IntSize = IntSize(400, 300)

/** Where the one golden PNG for this test lives (generated once, then pinned). */
private val GOLDEN_PATH: Path = Path.of("test-resources/golden/template-smoke-card.png")

/** SSIM floor for the golden: the repo's PNG round-trip tolerance (RasterizeToPngTest). */
private const val GOLDEN_SSIM_FLOOR: Float = 99f

/** An 8×8 PNG, top half pure red, bottom half pure blue (as in ImageRenderTest). */
private const val RED_BLUE_PNG_DATA_URI: String =
    "data:image/png;base64," +
        "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="

/** An 8×8 solid-yellow PNG, 100 base64 chars, generated in-test-sized. */
private const val YELLOW_PNG_DATA_URI: String =
    "data:image/png;base64," +
        "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAEklEQVR4nGP4/58BK8IuOmglABF2f4HJjlGFAAAAAElFTkSuQmCC"

/** The card template as a design editor would ship it. */
private val TEMPLATE_SVG: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 400 300" data-template="card" data-panel="1">
  <rect id="color-bg" x="0" y="0" width="400" height="300" fill="#1b2a4a" data-slot="background" data-theme="dark"/>
  <image id="hero-image" x="20" y="20" width="360" height="200" href="$RED_BLUE_PNG_DATA_URI" data-slot="image" data-panel="1"/>
  <text id="text-title" x="20" y="260" font-family="Noto Sans" font-size="28" fill="#ffffff" data-slot="title">Original Title</text>
</svg>"""

/** Parse the inline template card. */
private fun parseCard(): SvgDocument = runBlocking { VektorParser.parse(TEMPLATE_SVG).doc }

/**
 * Apply the three template edits through the `set()` lens API: the title
 * text, the background colour of `color-bg`, and the image of `hero-image`.
 */
private fun swapTemplate(
    doc: SvgDocument,
    swapText: Boolean = true,
): SvgDocument {
    val newTitle =
        if (swapText) {
            doc.set("text-title", SvgText.Runs, persistentListOf(SvgTextRun.Text("Swapped Title")))
        } else {
            doc
        }
    val bgStyle = newTitle.get("color-bg", Attributes.Style)
    val newColor = newTitle.set("color-bg", Attributes.Style, bgStyle.copy(fill = Paint.Solid(PaintColor.Resolved(0.2f, 0.65f, 0.35f, 1f))))
    return newColor.set("hero-image", SvgImage.Href, ImageRef.Unresolved(YELLOW_PNG_DATA_URI))
}

/** A [RasterFontResolver] over the bundled OFL Noto Sans face, as FontResolverRenderTest builds it. */
private fun cardResolver(): RasterFontResolver {
    val bytes: ByteArray = Files.readAllBytes(Path.of("test-resources/resvg-suite/fonts/NotoSans-Regular.ttf"))
    return rasterFontResolverOf(mapOf("Noto Sans" to FontData("NotoSans-Regular.ttf", bytes)))
}

/** Rasterize the card over white with the deterministic font resolver. */
private fun rasterizeCard(doc: SvgDocument): PixelMap =
    RenderTestSupport.rasterizeToPixels(doc, CARD, background = Color.White, fontResolver = cardResolver())

/** True iff both pixel maps agree on every pixel. */
private fun samePixels(
    a: PixelMap,
    b: PixelMap,
): Boolean = (0 until a.height).all { y -> (0 until a.width).all { x -> a[x, y] == b[x, y] } }

/** True iff any pixel in the half-open rectangle differs between [a] and [b]. */
private fun bandDiffers(
    a: PixelMap,
    b: PixelMap,
    x0: Int,
    y0: Int,
    x1: Int,
    y1: Int,
): Boolean = (y0 until y1).any { y -> (x0 until x1).any { x -> a[x, y] != b[x, y] } }

/** Decode PNG bytes to an [ImageBitmap] (same route as RasterizeToPngTest). */
private fun decodeTemplatePng(bytes: ByteArray): ImageBitmap {
    val image =
        ImageIO.read(ByteArrayInputStream(bytes))
            ?: error("ImageIO could not decode PNG bytes (${bytes.size} B)")
    return image.toComposeImageBitmap()
}
