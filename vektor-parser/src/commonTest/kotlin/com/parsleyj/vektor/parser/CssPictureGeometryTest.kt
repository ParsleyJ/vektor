package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgUse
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
    val image = assertIs<SvgImage>(VektorParser.parse(svg).doc.getElementById("a"))
    return listOf(image.x, image.y, image.width, image.height)
}

/** The `x`, `y`, `width` and `height` of the `<use>` with the id `a` that [svg] parses to. */
private suspend fun useGeometry(svg: String): List<Float?> {
    val use = assertIs<SvgUse>(VektorParser.parse(svg).doc.getElementById("a"))
    return listOf(use.x, use.y, use.width, use.height)
}

/** What [svg] draws, without node ids and with its numbers in hundredths. */
private suspend fun drawOf(svg: String): String = VektorParser.parse(svg).doc.roundedDrawing()

/** The warnings [svg] parses with. */
private suspend fun issuesOf(svg: String): List<String> = VektorParser.parse(svg).issues.map { it.message }

/**
 * CSS geometry matches [attributes] on images; on uses, only position is applied.
 */
private suspend fun assertCssMatchesAttributes(
    declarations: String,
    attributes: String,
) {
    assertEquals(
        imageGeometry(imageDoc(attributes)),
        imageGeometry(imageDoc("", "<style>image { $declarations }</style>")),
        "image, style sheet",
    )
    assertEquals(
        imageGeometry(imageDoc(attributes)),
        imageGeometry(imageDoc("style=\"$declarations\"")),
        "image, style attribute",
    )
    val use = useGeometry(useDoc(attributes))
    val usePosition = listOf(use[0], use[1], null, null)
    assertEquals(
        usePosition,
        useGeometry(useDoc("", "<style>use { $declarations }</style>")),
        "use, style sheet",
    )
    assertEquals(
        usePosition,
        useGeometry(useDoc("style=\"$declarations\"")),
        "use, style attribute",
    )
}

/** CSS sets position and size on images, and position on uses. */
class CssPictureGeometryTest {
    @Test
    fun `numeric css sizes do not change use attributes or defaults`() =
        runTest {
            val attributes = """width="10" height="20""""
            val sheet = "<style>use { width:30px !important; height:40px !important }</style>"
            assertEquals(useGeometry(useDoc(attributes)), useGeometry(useDoc(attributes, sheet)))
            assertEquals(useGeometry(useDoc(attributes)), useGeometry(useDoc("""$attributes style="width:30px; height:40px"""")))
            assertEquals(useGeometry(useDoc("")), useGeometry(useDoc("""style="width:30px; height:40px"""")))
        }

    @Test
    fun `auto width leaves use width attribute in effect`() =
        runTest {
            assertEquals(useGeometry(useDoc("""width="10"""")), useGeometry(useDoc("""width="10" style="width:auto"""")))
        }

    @Test
    fun `auto height leaves use height attribute in effect`() =
        runTest {
            assertEquals(useGeometry(useDoc("""height="10"""")), useGeometry(useDoc("""height="10" style="height:auto"""")))
        }

    @Test
    fun `auto sizes leave nested svg attributes in effect`() =
        runTest {
            val plain =
                """<svg viewBox="0 0 100 100"><svg width="40" height="30" viewBox="0 0 10 10">""" +
                    """<rect width="10" height="10"/></svg></svg>"""
            val inline = plain.replace("""height="30"""", """height="30" style="width:auto; height:auto"""")
            val sheet =
                plain.replace(
                    """<svg width="40"""",
                    """<style>svg { width:auto; height:auto }</style><svg width="40"""",
                )
            assertEquals(drawOf(plain), drawOf(inline))
            assertEquals(drawOf(plain), drawOf(sheet))
        }

    @Test
    fun `auto image sizes override attributes in a stylesheet`() =
        runTest {
            val sheet = "<style>image { width:auto; height:auto }</style>"
            assertEquals(imageGeometry(imageDoc("")), imageGeometry(imageDoc("""width="10" height="20"""", sheet)))
        }

    @Test
    fun `auto image width overrides attribute inline`() =
        runTest {
            assertEquals(imageGeometry(imageDoc("")), imageGeometry(imageDoc("""width="10" style="width:auto"""")))
        }

    @Test
    fun `auto image height overrides attribute inline`() =
        runTest {
            assertEquals(imageGeometry(imageDoc("")), imageGeometry(imageDoc("""height="10" style="height:auto"""")))
        }

    @Test
    fun `important auto image sizes override inline lengths`() =
        runTest {
            val sheet = "<style>image { width:auto !important; height:auto !important }</style>"
            assertEquals(imageGeometry(imageDoc("")), imageGeometry(imageDoc("""style="width:10px; height:20px"""", sheet)))
        }

    @Test
    fun `important auto and inline lengths leave use size unset`() =
        runTest {
            val sheet = "<style>use { width:auto !important; height:auto !important }</style>"
            assertEquals(useGeometry(useDoc("")), useGeometry(useDoc("""style="width:10px; height:20px"""", sheet)))
        }

    @Test
    fun `auto rectangle sizes become zero`() =
        runTest {
            val svg = """<svg><rect id="a" width="10" height="20" style="width:auto; height:auto"/></svg>"""
            val rect = assertIs<SvgRect>(VektorParser.parse(svg).doc.getElementById("a"))
            assertEquals(0f, rect.width)
            assertEquals(0f, rect.height)
        }

    @Test
    fun `px geometry from CSS matches the attributes`() =
        runTest {
            assertCssMatchesAttributes("x:10px; y:20px; width:30px; height:40px", """x="10" y="20" width="30" height="40"""")
        }

    @Test
    fun `percent geometry from CSS matches the attributes`() =
        runTest {
            // Percentages that are exact in binary floating point, so the resolved values can be pinned.
            assertCssMatchesAttributes("x:50%; y:25%; width:75%; height:50%", """x="50%" y="25%" width="75%" height="50%"""")
            assertEquals(
                listOf(100f, 25f, 150f, 50f),
                imageGeometry(imageDoc("", "<style>image { x:50%; y:25%; width:75%; height:50% }</style>")),
            )
            assertEquals(
                listOf(100f, 25f, null, null),
                useGeometry(useDoc("", "<style>use { x:50%; y:25%; width:75%; height:50% }</style>")),
            )
        }

    @Test
    fun `em geometry from CSS matches the attributes`() =
        runTest {
            // With no font-size anywhere, 1em is the default font size of 16 user units.
            assertCssMatchesAttributes("x:1em; y:1em; width:1em; height:1em", """x="16" y="16" width="16" height="16"""")
            assertEquals(
                listOf(16f, 16f, 16f, 16f),
                imageGeometry(imageDoc("", "<style>image { x:1em; y:1em; width:1em; height:1em }</style>")),
            )
            assertEquals(
                listOf(16f, 16f, null, null),
                useGeometry(useDoc("", "<style>use { x:1em; y:1em; width:1em; height:1em }</style>")),
            )
        }

    @Test
    fun `CSS geometry wins over the attributes`() =
        runTest {
            val weak = """x="1" y="2" width="3" height="4""""
            val strong = """x="10" y="20" width="30" height="40""""
            val declarations = "x:10px; y:20px; width:30px; height:40px"
            assertEquals(
                imageGeometry(imageDoc(strong)),
                imageGeometry(imageDoc(weak, "<style>image { $declarations }</style>")),
                "image, style sheet",
            )
            assertEquals(
                imageGeometry(imageDoc(strong)),
                imageGeometry(imageDoc("$weak style=\"$declarations\"")),
                "image, style attribute",
            )
            assertEquals(
                useGeometry(useDoc("""x="10" y="20" width="3" height="4"""")),
                useGeometry(useDoc(weak, "<style>use { $declarations }</style>")),
                "use, style sheet",
            )
            assertEquals(
                useGeometry(useDoc("""x="10" y="20" width="3" height="4"""")),
                useGeometry(useDoc("$weak style=\"$declarations\"")),
                "use, style attribute",
            )
        }

    @Test
    fun `an important declaration in the sheet wins over the style attribute`() =
        runTest {
            val inline = "x:1px; y:2px; width:3px; height:4px"
            val important = "x:10px !important; y:20px !important; width:30px !important; height:40px !important"
            val strong = """x="10" y="20" width="30" height="40""""
            assertEquals(
                imageGeometry(imageDoc(strong)),
                imageGeometry(imageDoc("style=\"$inline\"", "<style>image { $important }</style>")),
                "image",
            )
            assertEquals(
                useGeometry(useDoc("""x="10" y="20"""")),
                useGeometry(useDoc("style=\"$inline\"", "<style>use { $important }</style>")),
                "use",
            )
        }

    @Test
    fun `a negative size in CSS does not count but a negative x does`() =
        runTest {
            val attributes = """x="1" y="2" width="30" height="40""""
            val expected = """x="-5" y="2" width="30" height="40""""
            val declarations = "x:-5px; width:-1px; height:-2px"
            assertEquals(
                imageGeometry(imageDoc(expected)),
                imageGeometry(imageDoc(attributes, "<style>image { $declarations }</style>")),
                "image, style sheet",
            )
            assertEquals(
                imageGeometry(imageDoc(expected)),
                imageGeometry(imageDoc("$attributes style=\"$declarations\"")),
                "image, style attribute",
            )
            assertEquals(
                useGeometry(useDoc(expected)),
                useGeometry(useDoc(attributes, "<style>use { $declarations }</style>")),
                "use, style sheet",
            )
            assertEquals(
                useGeometry(useDoc(expected)),
                useGeometry(useDoc("$attributes style=\"$declarations\"")),
                "use, style attribute",
            )
        }

    @Test
    fun `geometry properties of another element change nothing`() =
        runTest {
            val attributes = """x="1" y="2" width="30" height="40""""
            val plainImage = imageDoc(attributes)
            val styledImage = imageDoc(attributes, "<style>image { r:5; cx:3 }</style>")
            assertEquals(drawOf(plainImage), drawOf(styledImage), "image drawing")
            assertEquals(issuesOf(plainImage), issuesOf(styledImage), "image issues")
            val plainUse = useDoc(attributes)
            val styledUse = useDoc(attributes, "<style>use { r:5; cx:3 }</style>")
            assertEquals(drawOf(plainUse), drawOf(styledUse), "use drawing")
            assertEquals(issuesOf(plainUse), issuesOf(styledUse), "use issues")
        }
}
