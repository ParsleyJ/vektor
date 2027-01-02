package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.parse.VektorParser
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
                    xml = """<svg><image href="data:image/png;base64,AA==" x="5" y="6" width="20" height="10"
               preserveAspectRatio="xMinYMax slice"/></svg>""",
                )
            val img =
                assertIs<SvgImage>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected = "data:image/png;base64,AA==",
                actual = assertIs<ImageRef.Unresolved>(value = img.href).href,
            )
            assertEquals(expected = 5f, actual = img.x)
            assertEquals(expected = 6f, actual = img.y)
            assertEquals(expected = 20f, actual = img.width)
            assertEquals(expected = 10f, actual = img.height)
            assertEquals(expected = MeetOrSlice.SLICE, actual = img.preserveAspectRatio.meetOrSlice)
        }

    /** @covers SVG11.5.7.02 */
    @Test
    fun `xlink href spelling and defaults`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><image xlink:href="icon.png"/></svg>""")
            val img =
                assertIs<SvgImage>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = "icon.png", actual = assertIs<ImageRef.Unresolved>(value = img.href).href)
            assertEquals(expected = 0f, actual = img.x)
            assertEquals(expected = 0f, actual = img.y)
            assertNull(actual = img.width, message = "missing width is auto (intrinsic size)")
            assertNull(actual = img.height)
            assertEquals(expected = PreserveAspectRatio.DEFAULT, actual = img.preserveAspectRatio)
        }

    @Test
    fun `image without an href is dropped`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><image x="1" y="1" width="5" height="5"/></svg>""")
            assertEquals(expected = 0, actual = result.doc.root.children.size)
        }
}
