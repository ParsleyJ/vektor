package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.MeetOrSlice
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.model.SvgImage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * `<image>` parses into an [SvgImage] holding an
 * [ImageRef.Unresolved] href (resolution is a separate [loadAssets]
 * pass), geometry, and `preserveAspectRatio`.
 */
class ImageParseTest {
    @Test
    fun `image parses href geometry and preserveAspectRatio`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><image href="data:image/png;base64,AA==" x="5" y="6" width="20" height="10"
               preserveAspectRatio="xMinYMax slice"/></svg>""",
                )
            val img =
                assertIs<SvgImage>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("data:image/png;base64,AA==", assertIs<ImageRef.Unresolved>(img.href).href)
            assertEquals(5f, img.x)
            assertEquals(6f, img.y)
            assertEquals(20f, img.width)
            assertEquals(10f, img.height)
            assertEquals(MeetOrSlice.SLICE, img.preserveAspectRatio.meetOrSlice)
        }

    /** @covers SVG11.5.7.02 */
    @Test
    fun `xlink href spelling and defaults`() =
        runTest {
            val result = VektorParser.parse("""<svg><image xlink:href="icon.png"/></svg>""")
            val img =
                assertIs<SvgImage>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals("icon.png", assertIs<ImageRef.Unresolved>(img.href).href)
            assertEquals(0f, img.x)
            assertEquals(0f, img.y)
            assertNull(img.width, "missing width is auto (intrinsic size)")
            assertNull(img.height)
            assertEquals(PreserveAspectRatio.DEFAULT, img.preserveAspectRatio)
        }

    @Test
    fun `image without an href is dropped`() =
        runTest {
            val result = VektorParser.parse("""<svg><image x="1" y="1" width="5" height="5"/></svg>""")
            assertEquals(0, result.doc.root.children.size)
        }
}
