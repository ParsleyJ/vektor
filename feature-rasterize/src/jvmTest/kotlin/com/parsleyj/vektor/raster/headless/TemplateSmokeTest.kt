package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.FontData
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.RasterFontResolver
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.raster.rasterFontResolverOf
import com.parsleyj.vektor.raster.headless.RenderTestSupport.assertChannelClose
import com.parsleyj.vektor.raster.ssim.ssim
import com.parsleyj.vektor.document.set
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
import com.parsleyj.vektor.document.paint.Color as PaintColor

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
        assertEquals(expected = mapOf("template" to "card", "panel" to "1"), actual = doc.root.data)
        assertEquals(
            expected = mapOf("slot" to "background", "theme" to "dark"),
            actual = assertNotNull(actual = doc.getElementById(svgId = "color-bg")).data,
        )
        assertEquals(
            expected = mapOf("slot" to "image", "panel" to "1"),
            actual = assertNotNull(actual = doc.getElementById(svgId = "hero-image")).data,
        )
        assertEquals(
            expected = mapOf(pair = "slot" to "title"),
            actual = assertNotNull(actual = doc.getElementById(svgId = "text-title")).data,
        )
        assertEquals(expected = "1", actual = doc.get(svgId = "hero-image", attr = Attributes.data(name = "panel")))
        assertEquals(expected = "title", actual = doc.get(svgId = "text-title", attr = Attributes.data(name = "slot")))
        assertNull(actual = doc.get(svgId = "text-title", attr = Attributes.data(name = "panel")))
    }

    @Test
    public fun `swapping text color and image changes pixels structurally`() {
        val before = rasterizeCard(doc = parseCard())
        val after = rasterizeCard(doc = swapTemplate(doc = parseCard()))
        assertFalse(actual = samePixels(a = before, b = after), message = "pre-swap and post-swap renders must differ")

        // The colour swap: the bottom-right corner is pure background rect.
        val corner = after[CARD.width - 4, CARD.height - 4]
        assertChannelClose(expected = 0.2f, actual = corner.red, message = "swapped bg red channel; got $corner")
        assertChannelClose(expected = 0.65f, actual = corner.green, message = "swapped bg green channel; got $corner")
        assertChannelClose(expected = 0.35f, actual = corner.blue, message = "swapped bg blue channel; got $corner")

        // The image swap: (200, 60) is inside the image's top half — red in
        // the original PNG, yellow in the swapped one.
        assertTrue(
            actual = before[200, 60].green < 0.2f,
            message = "pre-swap image top half is red; got ${before[200, 60]}",
        )
        val image = after[200, 60]
        assertChannelClose(expected = 1f, actual = image.red, message = "swapped image red channel; got $image")
        assertChannelClose(expected = 1f, actual = image.green, message = "swapped image green channel; got $image")
        assertChannelClose(expected = 0f, actual = image.blue, message = "swapped image blue channel; got $image")

        // The text swap: against a control with only colour and image swapped
        // the title band must differ (the title is white on a mid-tone green,
        // so a luma ink count cannot see it).
        val control = rasterizeCard(doc = swapTemplate(doc = parseCard(), swapText = false))
        assertTrue(
            actual = bandDiffers(a = control, b = after, x0 = 20, y0 = 230, x1 = 340, y1 = 275),
            message = "swapped title must change the title band",
        )
    }

    @Test
    public fun `swapped card rasterizeToPng matches the stored golden`() {
        val pngBytes =
            runBlocking {
                VektorRasterizer.rasterizeToPng(
                    document = swapTemplate(doc = parseCard()),
                    size = PixelSize(width = CARD.width, height = CARD.height),
                    background = ArgbColor.WHITE,
                    fontResolver = cardResolver(),
                )
            }
        val actual = decodeTemplatePng(bytes = pngBytes)
        val golden = decodeTemplatePng(bytes = Files.readAllBytes(GOLDEN_PATH))
        assertEquals(expected = golden.width, actual = actual.width)
        assertEquals(expected = golden.height, actual = actual.height)
        val score = ssim(a = actual, b = golden)
        assertTrue(actual = score >= GOLDEN_SSIM_FLOOR, message = "golden SSIM $score below $GOLDEN_SSIM_FLOOR")
    }
}

/** The template canvas: a ~400×300 card rasterized 1:1. */
private val CARD: IntSize = IntSize(width = 400, height = 300)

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
private fun parseCard(): SvgDocument = runBlocking { VektorParser.parse(xml = TEMPLATE_SVG).doc }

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
            doc.set(
                svgId = "text-title",
                attr = SvgText.Runs,
                value = persistentListOf(SvgTextRun.Text(content = "Swapped Title")),
            )
        } else {
            doc
        }
    val bgStyle = newTitle.get(svgId = "color-bg", attr = Attributes.Style)
    val newColor =
        newTitle.set(
            svgId = "color-bg",
            attr = Attributes.Style,
            value =
                bgStyle.copy(
                    fill = Paint.Solid(color = PaintColor.Resolved(r = 0.2f, g = 0.65f, b = 0.35f, a = 1f)),
                ),
        )
    return newColor.set(
        svgId = "hero-image",
        attr = SvgImage.Href,
        value = ImageRef.Unresolved(href = YELLOW_PNG_DATA_URI),
    )
}

/** A [RasterFontResolver] over the bundled OFL Noto Sans face, as FontResolverRenderTest builds it. */
private fun cardResolver(): RasterFontResolver {
    val bytes: ByteArray = Files.readAllBytes(Path.of("test-resources/resvg-suite/fonts/NotoSans-Regular.ttf"))
    return rasterFontResolverOf(
        families =
            mapOf(
                pair =
                    "Noto Sans" to FontData(identity = "NotoSans-Regular.ttf", data = bytes),
            ),
    )
}

/** Rasterize the card over white with the deterministic font resolver. */
private fun rasterizeCard(doc: SvgDocument): PixelMap =
    RenderTestSupport.rasterizeToPixels(doc = doc, size = CARD, background = Color.White, fontResolver = cardResolver())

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
            ?: error(message = "ImageIO could not decode PNG bytes (${bytes.size} B)")
    return image.toComposeImageBitmap()
}
