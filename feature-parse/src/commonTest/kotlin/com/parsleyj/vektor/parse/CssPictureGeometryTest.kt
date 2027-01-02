package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

private const val PICTURE = "data:image/png;base64,AAAA"

/** An `<image>` with the id `a` in a 200 by 100 viewport; [head] stands before it, [attributes] on it. */
private fun imageDoc(
    attributes: String,
    head: String = "",
): String = """<svg viewBox="0 0 200 100">$head<image id="a" href="$PICTURE" $attributes/></svg>"""

/** A `<use>` with the id `a` of a symbol with a viewBox, in a 200 by 100 viewport; as [imageDoc]. */
private fun useDoc(
    attributes: String,
    head: String = "",
): String =
    """<svg viewBox="0 0 200 100">$head<symbol id="s" viewBox="0 0 10 10"><rect width="9" height="9"/></symbol><use id="a" href="#s" $attributes/></svg>"""

/** The `x`, `y`, `width` and `height` of the `<image>` with the id `a` that [svg] parses to. */
private suspend fun imageGeometry(svg: String): List<Float?> {
    val image = assertIs<SvgImage>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "a"))
    return listOf(image.x, image.y, image.width, image.height)
}

/** The `x`, `y`, `width` and `height` of the `<use>` with the id `a` that [svg] parses to. */
private suspend fun useGeometry(svg: String): List<Float?> {
    val use = assertIs<SvgUse>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "a"))
    return listOf(use.x, use.y, use.width, use.height)
}

/** What [svg] draws, without node ids and with its numbers in hundredths. */
private suspend fun drawOf(svg: String): String = VektorParser.parse(xml = svg).doc.roundedDrawing()

/** The warnings [svg] parses with. */
private suspend fun issuesOf(svg: String): List<String> = VektorParser.parse(xml = svg).issues.map { it.message }

/**
 * CSS geometry matches [attributes] on images; on uses, only position is applied.
 */
private suspend fun assertCssMatchesAttributes(
    declarations: String,
    attributes: String,
) {
    assertEquals(
        expected = imageGeometry(svg = imageDoc(attributes = attributes)),
        actual = imageGeometry(svg = imageDoc(attributes = "", head = "<style>image { $declarations }</style>")),
        message = "image, style sheet",
    )
    assertEquals(
        expected = imageGeometry(svg = imageDoc(attributes = attributes)),
        actual = imageGeometry(svg = imageDoc(attributes = "style=\"$declarations\"")),
        message = "image, style attribute",
    )
    val use = useGeometry(svg = useDoc(attributes = attributes))
    val usePosition = listOf(use[0], use[1], null, null)
    assertEquals(
        expected = usePosition,
        actual = useGeometry(svg = useDoc(attributes = "", head = "<style>use { $declarations }</style>")),
        message = "use, style sheet",
    )
    assertEquals(
        expected = usePosition,
        actual = useGeometry(svg = useDoc(attributes = "style=\"$declarations\"")),
        message = "use, style attribute",
    )
}

/** CSS sets position and size on images, and position on uses. */
class CssPictureGeometryTest {
    @Test
    fun `numeric css sizes do not change use attributes or defaults`() =
        runTest {
            val attributes = """width="10" height="20""""
            val sheet = "<style>use { width:30px !important; height:40px !important }</style>"
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = attributes)),
                actual = useGeometry(svg = useDoc(attributes = attributes, head = sheet)),
            )
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = attributes)),
                actual = useGeometry(svg = useDoc(attributes = """$attributes style="width:30px; height:40px"""")),
            )
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = "")),
                actual = useGeometry(svg = useDoc(attributes = """style="width:30px; height:40px"""")),
            )
        }

    @Test
    fun `auto width leaves use width attribute in effect`() =
        runTest {
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = """width="10"""")),
                actual = useGeometry(svg = useDoc(attributes = """width="10" style="width:auto"""")),
            )
        }

    @Test
    fun `auto height leaves use height attribute in effect`() =
        runTest {
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = """height="10"""")),
                actual = useGeometry(svg = useDoc(attributes = """height="10" style="height:auto"""")),
            )
        }

    @Test
    fun `auto sizes leave nested svg attributes in effect`() =
        runTest {
            val plain =
                """<svg viewBox="0 0 100 100"><svg width="40" height="30" viewBox="0 0 10 10">""" +
                    """<rect width="10" height="10"/></svg></svg>"""
            val inline =
                plain.replace(
                    oldValue = """height="30"""",
                    newValue = """height="30" style="width:auto; height:auto"""",
                )
            val sheet =
                plain.replace(
                    oldValue = """<svg width="40"""",
                    newValue = """<style>svg { width:auto; height:auto }</style><svg width="40"""",
                )
            assertEquals(expected = drawOf(svg = plain), actual = drawOf(svg = inline))
            assertEquals(expected = drawOf(svg = plain), actual = drawOf(svg = sheet))
        }

    @Test
    fun `auto image sizes override attributes in a stylesheet`() =
        runTest {
            val sheet = "<style>image { width:auto; height:auto }</style>"
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = "")),
                actual = imageGeometry(svg = imageDoc(attributes = """width="10" height="20"""", head = sheet)),
            )
        }

    @Test
    fun `auto image width overrides attribute inline`() =
        runTest {
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = "")),
                actual = imageGeometry(svg = imageDoc(attributes = """width="10" style="width:auto"""")),
            )
        }

    @Test
    fun `auto image height overrides attribute inline`() =
        runTest {
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = "")),
                actual = imageGeometry(svg = imageDoc(attributes = """height="10" style="height:auto"""")),
            )
        }

    @Test
    fun `important auto image sizes override inline lengths`() =
        runTest {
            val sheet = "<style>image { width:auto !important; height:auto !important }</style>"
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = "")),
                actual =
                    imageGeometry(
                        svg = imageDoc(attributes = """style="width:10px; height:20px"""", head = sheet),
                    ),
            )
        }

    @Test
    fun `important auto and inline lengths leave use size unset`() =
        runTest {
            val sheet = "<style>use { width:auto !important; height:auto !important }</style>"
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = "")),
                actual = useGeometry(svg = useDoc(attributes = """style="width:10px; height:20px"""", head = sheet)),
            )
        }

    @Test
    fun `auto rectangle sizes become zero`() =
        runTest {
            val svg = """<svg><rect id="a" width="10" height="20" style="width:auto; height:auto"/></svg>"""
            val rect = assertIs<SvgRect>(value = VektorParser.parse(xml = svg).doc.getElementById(svgId = "a"))
            assertEquals(expected = 0f, actual = rect.width)
            assertEquals(expected = 0f, actual = rect.height)
        }

    @Test
    fun `px geometry from CSS matches the attributes`() =
        runTest {
            assertCssMatchesAttributes(
                declarations = "x:10px; y:20px; width:30px; height:40px",
                attributes = """x="10" y="20" width="30" height="40"""",
            )
        }

    @Test
    fun `percent geometry from CSS matches the attributes`() =
        runTest {
            // Percentages that are exact in binary floating point, so the resolved values can be pinned.
            assertCssMatchesAttributes(
                declarations = "x:50%; y:25%; width:75%; height:50%",
                attributes = """x="50%" y="25%" width="75%" height="50%"""",
            )
            assertEquals(
                expected = listOf(100f, 25f, 150f, 50f),
                actual =
                    imageGeometry(
                        svg =
                            imageDoc(
                                attributes = "",
                                head = "<style>image { x:50%; y:25%; width:75%; height:50% }</style>",
                            ),
                    ),
            )
            assertEquals(
                expected = listOf(100f, 25f, null, null),
                actual =
                    useGeometry(
                        svg =
                            useDoc(
                                attributes = "",
                                head = "<style>use { x:50%; y:25%; width:75%; height:50% }</style>",
                            ),
                    ),
            )
        }

    @Test
    fun `em geometry from CSS matches the attributes`() =
        runTest {
            // With no font-size anywhere, 1em is the default font size of 16 user units.
            assertCssMatchesAttributes(
                declarations = "x:1em; y:1em; width:1em; height:1em",
                attributes = """x="16" y="16" width="16" height="16"""",
            )
            assertEquals(
                expected = listOf(16f, 16f, 16f, 16f),
                actual =
                    imageGeometry(
                        svg =
                            imageDoc(
                                attributes = "",
                                head = "<style>image { x:1em; y:1em; width:1em; height:1em }</style>",
                            ),
                    ),
            )
            assertEquals(
                expected = listOf(16f, 16f, null, null),
                actual =
                    useGeometry(
                        svg =
                            useDoc(
                                attributes = "",
                                head = "<style>use { x:1em; y:1em; width:1em; height:1em }</style>",
                            ),
                    ),
            )
        }

    @Test
    fun `CSS geometry wins over the attributes`() =
        runTest {
            val weak = """x="1" y="2" width="3" height="4""""
            val strong = """x="10" y="20" width="30" height="40""""
            val declarations = "x:10px; y:20px; width:30px; height:40px"
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = strong)),
                actual =
                    imageGeometry(
                        svg = imageDoc(attributes = weak, head = "<style>image { $declarations }</style>"),
                    ),
                message = "image, style sheet",
            )
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = strong)),
                actual = imageGeometry(svg = imageDoc(attributes = "$weak style=\"$declarations\"")),
                message = "image, style attribute",
            )
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = """x="10" y="20" width="3" height="4"""")),
                actual = useGeometry(svg = useDoc(attributes = weak, head = "<style>use { $declarations }</style>")),
                message = "use, style sheet",
            )
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = """x="10" y="20" width="3" height="4"""")),
                actual = useGeometry(svg = useDoc(attributes = "$weak style=\"$declarations\"")),
                message = "use, style attribute",
            )
        }

    @Test
    fun `an important declaration in the sheet wins over the style attribute`() =
        runTest {
            val inline = "x:1px; y:2px; width:3px; height:4px"
            val important = "x:10px !important; y:20px !important; width:30px !important; height:40px !important"
            val strong = """x="10" y="20" width="30" height="40""""
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = strong)),
                actual =
                    imageGeometry(
                        svg = imageDoc(attributes = "style=\"$inline\"", head = "<style>image { $important }</style>"),
                    ),
                message = "image",
            )
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = """x="10" y="20"""")),
                actual =
                    useGeometry(
                        svg = useDoc(attributes = "style=\"$inline\"", head = "<style>use { $important }</style>"),
                    ),
                message = "use",
            )
        }

    @Test
    fun `a negative size in CSS does not count but a negative x does`() =
        runTest {
            val attributes = """x="1" y="2" width="30" height="40""""
            val expected = """x="-5" y="2" width="30" height="40""""
            val declarations = "x:-5px; width:-1px; height:-2px"
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = expected)),
                actual =
                    imageGeometry(
                        svg = imageDoc(attributes = attributes, head = "<style>image { $declarations }</style>"),
                    ),
                message = "image, style sheet",
            )
            assertEquals(
                expected = imageGeometry(svg = imageDoc(attributes = expected)),
                actual = imageGeometry(svg = imageDoc(attributes = "$attributes style=\"$declarations\"")),
                message = "image, style attribute",
            )
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = expected)),
                actual =
                    useGeometry(
                        svg = useDoc(attributes = attributes, head = "<style>use { $declarations }</style>"),
                    ),
                message = "use, style sheet",
            )
            assertEquals(
                expected = useGeometry(svg = useDoc(attributes = expected)),
                actual = useGeometry(svg = useDoc(attributes = "$attributes style=\"$declarations\"")),
                message = "use, style attribute",
            )
        }

    @Test
    fun `geometry properties of another element change nothing`() =
        runTest {
            val attributes = """x="1" y="2" width="30" height="40""""
            val plainImage = imageDoc(attributes = attributes)
            val styledImage = imageDoc(attributes = attributes, head = "<style>image { r:5; cx:3 }</style>")
            assertEquals(
                expected = drawOf(svg = plainImage),
                actual = drawOf(svg = styledImage),
                message = "image drawing",
            )
            assertEquals(
                expected = issuesOf(svg = plainImage),
                actual = issuesOf(svg = styledImage),
                message = "image issues",
            )
            val plainUse = useDoc(attributes = attributes)
            val styledUse = useDoc(attributes = attributes, head = "<style>use { r:5; cx:3 }</style>")
            assertEquals(expected = drawOf(svg = plainUse), actual = drawOf(svg = styledUse), message = "use drawing")
            assertEquals(
                expected = issuesOf(svg = plainUse),
                actual = issuesOf(svg = styledUse),
                message = "use issues",
            )
        }
}
