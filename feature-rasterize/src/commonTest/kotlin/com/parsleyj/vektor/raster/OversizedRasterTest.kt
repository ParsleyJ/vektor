package com.parsleyj.vektor.raster

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.infra.draw.assembly.BitmapKey
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class OversizedRasterTest {
    @Test
    fun `oversized embedded PNG keeps its intrinsic size and painted area and warns once`() =
        runTest {
            awaitSkiaRuntime()
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 30 30">
                    <image href="$oversizedPngUri" x="5" y="5" width="20" height="20"/>
                </svg>""",
                    ).doc
            val issues = mutableListOf<SvgIssue>()
            val raster =
                VektorRasterizer.rasterize(document = doc, size = PixelSize(width = 30, height = 30), onIssue = {
                    issues +=
                        it
                })
            val pixels = raster.bitmap.toRasterPixelMap()
            assertEquals(expected = Color.Black, actual = pixels[5, 5])
            assertEquals(expected = Color.Black, actual = pixels[24, 24])
            assertEquals(expected = Color.Transparent, actual = pixels[4, 5])
            assertEquals(expected = Color.Transparent, actual = pixels[25, 24])
            assertEquals(expected = 1, actual = issues.size)
            assertEquals(expected = issues, actual = raster.issues)
            assertFalse(actual = issues.single().message.contains(other = oversizedPngUri))

            val preparedIssues = mutableListOf<SvgIssue>()
            val prepared =
                VektorRasterizer.prepareSvg(document = doc, resolver = DataUriAssetResolver(), onIssue = {
                    preparedIssues +=
                        it
                })
            val image =
                assertIs<SvgImage>(
                    value =
                        prepared.resolved.root.children
                            .single(),
                )
            val resolved = assertIs<ImageRef.Resolved>(value = image.href)
            val bitmap = assertIs<BitmapKey>(value = resolved.key).bitmap
            assertEquals(expected = 5000, actual = resolved.width)
            assertEquals(expected = 5000, actual = resolved.height)
            assertTrue(actual = bitmap.width.toLong() * bitmap.height <= 4096L * 4096)
            assertTrue(
                actual =
                    preparedIssues.single().message.contains(
                        other = "5000 × 5000 pixels is drawn from a copy of ${bitmap.width} × ${bitmap.height}",
                    ),
            )
            assertEquals(expected = preparedIssues, actual = issues)
        }
}

/** Base64 of a 5000×5000 black, one-bit PNG; the long run of `A`s is the compressed pixel data. */
private val oversizedPngUri: String =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAE4gAABOIAQAAAAB147pmAAAL70lEQVR42u3BAQ0AAADCoPdPbQ8HF" +
        "A".repeat(n = 4043) + "8GLFUQABCH66EwAAAABJRU5ErkJggg=="
