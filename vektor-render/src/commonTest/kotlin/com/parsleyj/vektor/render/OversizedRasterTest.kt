package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.render.internal.outbound.BitmapKey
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
                        """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 30 30">
                    <image href="$oversizedPngUri" x="5" y="5" width="20" height="20"/>
                </svg>""",
                    ).doc
            val issues = mutableListOf<SvgIssue>()
            val raster = VektorRasterizer.rasterize(doc, PixelSize(30, 30), onIssue = { issues += it })
            val pixels = raster.bitmap.toRasterPixelMap()
            assertEquals(Color.Black, pixels[5, 5])
            assertEquals(Color.Black, pixels[24, 24])
            assertEquals(Color.Transparent, pixels[4, 5])
            assertEquals(Color.Transparent, pixels[25, 24])
            assertEquals(1, issues.size)
            assertEquals(issues, raster.issues)
            assertFalse(issues.single().message.contains(oversizedPngUri))

            val preparedIssues = mutableListOf<SvgIssue>()
            val prepared = VektorRasterizer.prepareSvg(doc, DataUriAssetResolver(), { preparedIssues += it })
            val image =
                assertIs<SvgImage>(
                    prepared.resolved.root.children
                        .single(),
                )
            val resolved = assertIs<ImageRef.Resolved>(image.href)
            val bitmap = assertIs<BitmapKey>(resolved.key).bitmap
            assertEquals(5000, resolved.width)
            assertEquals(5000, resolved.height)
            assertTrue(bitmap.width.toLong() * bitmap.height <= 4096L * 4096)
            assertTrue(
                preparedIssues.single().message.contains("5000 × 5000 pixels is drawn from a copy of ${bitmap.width} × ${bitmap.height}"),
            )
            assertEquals(preparedIssues, issues)
        }
}

/** Base64 of a 5000×5000 black, one-bit PNG; the long run of `A`s is the compressed pixel data. */
private val oversizedPngUri: String =
    "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAE4gAABOIAQAAAAB147pmAAAL70lEQVR42u3BAQ0AAADCoPdPbQ8HF" +
        "A".repeat(4043) + "8GLFUQABCH66EwAAAABJRU5ErkJggg=="
