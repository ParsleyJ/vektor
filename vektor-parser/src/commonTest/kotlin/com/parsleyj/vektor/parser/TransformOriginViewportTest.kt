package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Stands for the `transform` and `transform-origin` under test. */
private const val PLACED = "{PLACED}"

private const val SHAPE = """<rect id="shape" width="16" height="16" $PLACED/>"""
private const val PLAIN_SHAPE = """<rect id="shape" width="16" height="16"/>"""

private val ROOT = Size(256f, 128f)
private val NESTED = Size(64f, 32f)
private val SYMBOL = Size(32f, 48f)

/** A document whose one origin in percent measures [viewport], a size measured in a browser. */
private data class Place(
    val name: String,
    val svg: String,
    val viewport: Size,
)

/**
 * The percentages of a `transform-origin` measure the viewport that the element stands in. It starts at the
 * point 0,0 of the coordinates there, also when the `viewBox` starts at another point.
 */
class TransformOriginViewportTest {
    @Test
    fun `an origin in percent measures the viewport around the element`() =
        runTest {
            val wrong =
                (PLACES + DEFINITIONS_THAT_ARE_NOT_WRITTEN).filter { place ->
                    val expected = place.at("""transform="${halfAround(place.viewport)}"""")
                    place.at("""transform="scale(.5)" transform-origin="50% 25%"""").drawing() != expected.drawing()
                }
            assertEquals(emptyList(), wrong.map { it.name })
        }

    @Test
    fun `a document with an origin in percent draws the same when it is written and read again`() =
        runTest {
            for (place in PLACES) {
                val original = place.at("""transform="scale(.5)" transform-origin="50% 25%"""")
                val written = writeSvg(original).svg
                val reparsed = VektorParser.parse(written).doc
                assertEquals(original.drawing(), reparsed.drawing(), "${place.name}\n$written")
                assertEquals(written, writeSvg(reparsed).svg, place.name)
            }
        }

    @Test
    fun `an origin in user units starts at 0 also with another start of the viewBox or without one`() =
        runTest {
            for (root in listOf("""viewBox="-40 60 256 128"""", "")) {
                val place = Place(root, "<svg $root>$SHAPE</svg>", ROOT)
                val expected = place.at("""transform="matrix(.5 0 0 .5 4 8)"""")
                val original = place.at("""transform="scale(.5)" transform-origin="8px 16"""")
                assertEquals(expected.drawing(), original.drawing(), root)
                assertEquals(writeSvg(expected).svg, writeSvg(original).svg, root)
            }
        }

    @Test
    fun `an origin in em and ex follows the font size of the element`() =
        runTest {
            val style = "<style>.big { font-size: 40px }</style>"
            val documents =
                mapOf(
                    """<defs>$SHAPE</defs><use href="#shape" font-size="40"/>""" to 40f,
                    """$style<defs>$SHAPE</defs><g class="big"><use href="#shape"/></g>""" to 40f,
                    """$style<defs>$SHAPE</defs><use class="big" href="#shape"/>""" to 40f,
                    """<defs><g font-size="20">$SHAPE</g></defs><use href="#shape" font-size="40"/>""" to 40f,
                    """<defs>$PLAIN_SHAPE</defs><g font-size="40"><use href="#shape" $PLACED/></g>""" to 40f,
                    """<defs><rect id="shape" width="16" height="16" font-size="20"/></defs>
                        <use href="#shape" font-size="40" $PLACED/>""" to 40f,
                    """<defs>${SHAPE.replace("<rect", "<rect font-size=\"20\"")}</defs><use href="#shape" font-size="40"/>""" to 20f,
                    """<defs>$SHAPE<use id="copy" href="#shape"/></defs><use href="#copy" font-size="40"/>""" to 40f,
                    """<defs>$PLAIN_SHAPE<use id="copy" href="#shape" $PLACED/></defs><use href="#copy" font-size="40"/>""" to 40f,
                    """<pattern id="tile" width="99" height="99" patternUnits="userSpaceOnUse"><g font-size="40">$SHAPE</g></pattern>
                        <rect width="99" height="99" fill="url(#tile)"/>""" to 40f,
                )
            val wrong =
                documents.filter { document ->
                    val place = Place("font size", inRoot(document.key), ROOT)
                    val expected = place.at("""transform="${halfAround(Size(2f * document.value, 2f * document.value))}"""").drawing()
                    listOf("1em .5em", "2ex 1ex").any {
                        place.at("""transform="scale(.5)" transform-origin="$it"""").drawing() != expected
                    }
                }
            assertEquals(emptyList(), wrong.keys.toList())
        }
}

/** `scale(.5)` around the point at 50% and 25% of [viewport]. */
private fun halfAround(viewport: Size): String = "matrix(.5 0 0 .5 ${viewport.width / 4f} ${viewport.height / 8f})"

private suspend fun Place.at(attributes: String): SvgDocument = VektorParser.parse(svg.replace(PLACED, attributes)).doc

private fun inRoot(content: String): String = """<svg viewBox="0 0 256 128">$content</svg>"""

private fun nested(content: String): String = """<svg x="3" width="128" height="128" viewBox="0 0 64 32">$content</svg>"""

private const val MASK = """<mask id="mask" maskUnits="userSpaceOnUse" x="0" y="0" width="99" height="99">$SHAPE</mask>"""
private const val MASKED = """<rect width="99" height="99" mask="url(#mask)"/>"""

private val PLACES: List<Place> =
    listOf(
        Place("root", inRoot(SHAPE), ROOT),
        Place("root with another start", """<svg viewBox="-40 60 256 128">$SHAPE</svg>""", ROOT),
        Place("root without a viewBox", """<svg width="256" height="128">$SHAPE</svg>""", ROOT),
        Place("nested", inRoot(nested(SHAPE)), NESTED),
        Place("group in nested", inRoot(nested("""<g $PLACED>$PLAIN_SHAPE</g>""")), NESTED),
        Place("text in nested", inRoot(nested("""<text $PLACED>a</text>""")), NESTED),
        Place("nested with another start", inRoot("""<svg width="9" height="9" viewBox="7 5 64 32">$SHAPE</svg>"""), NESTED),
        Place("nested without a viewBox", inRoot("""<svg width="64" height="32">$SHAPE</svg>"""), NESTED),
        Place("nested without a size", inRoot("""<svg>$SHAPE</svg>"""), ROOT),
        Place("the nested svg itself", inRoot("""<svg width="64" height="32" $PLACED>$PLAIN_SHAPE</svg>"""), ROOT),
        Place("use in nested", inRoot("""<defs>$PLAIN_SHAPE</defs>${nested("""<use href="#shape" $PLACED/>""")}"""), NESTED),
        Place("shape of a use in nested", inRoot("""<defs>$SHAPE</defs>${nested("""<use href="#shape"/>""")}"""), NESTED),
        Place("shape from nested", inRoot("""${nested("<defs>$SHAPE</defs>")}<use href="#shape"/>"""), ROOT),
        Place("copied group with nested", inRoot("""<defs><g id="g">${nested(SHAPE)}</g></defs><use href="#g"/>"""), NESTED),
        Place("symbol with a viewBox", symbol("""viewBox="0 0 32 48"""", """width="99" height="99""""), SYMBOL),
        Place("symbol with a size", symbol("", """width="32" height="48""""), SYMBOL),
        Place("symbol with a width", symbol("", """width="32""""), Size(SYMBOL.width, ROOT.height)),
        Place("symbol", symbol("", ""), ROOT),
        Place("use in symbol", inRoot("""<defs>$PLAIN_SHAPE</defs>$USE_IN_SYMBOL<use href="#s"/>"""), SYMBOL),
        Place(
            "symbol in nested",
            inRoot("""<symbol id="s" overflow="visible">$SHAPE</symbol>${nested("""<use href="#s"/>""")}"""),
            NESTED,
        ),
        Place("mask in nested", inRoot(nested(MASK) + MASKED), NESTED),
        Place("mask in symbol", inRoot("""<symbol id="s" viewBox="0 0 32 48">$MASK$MASKED</symbol><use href="#s"/>"""), ROOT),
        Place(
            "clip path in nested",
            inRoot("""${nested("""<clipPath id="clip">$SHAPE</clipPath>""")}<rect width="99" height="99" clip-path="url(#clip)"/>"""),
            NESTED,
        ),
        Place(
            "use in a clip path",
            inRoot(
                """<defs>$PLAIN_SHAPE</defs><clipPath id="clip"><use href="#shape" $PLACED/></clipPath>
                    <rect width="99" height="99" clip-path="url(#clip)"/>""",
            ),
            ROOT,
        ),
        Place(
            "path of a text in nested",
            inRoot("""${nested("""<path id="line" d="M0 0H50" $PLACED/>""")}<text><textPath href="#line">a</textPath></text>"""),
            NESTED,
        ),
    )

private const val USE_IN_SYMBOL = """<symbol id="s" viewBox="0 0 32 48"><use href="#shape" $PLACED/></symbol>"""

private fun symbol(
    attributes: String,
    size: String,
): String = inRoot("""<symbol id="s" $attributes>$SHAPE</symbol><use href="#s" $size/>""")

private val DEFINITIONS_THAT_ARE_NOT_WRITTEN: List<Place> =
    listOf(
        Place(
            "pattern in nested",
            tiled(nested("""<pattern id="tile" width="99" height="99" patternUnits="userSpaceOnUse">$SHAPE</pattern>""")),
            NESTED,
        ),
        Place(
            "nested in a pattern",
            tiled("""<pattern id="tile" width="99" height="99" patternUnits="userSpaceOnUse">${nested(SHAPE)}</pattern>"""),
            NESTED,
        ),
        Place(
            "use in a pattern",
            tiled(
                """<defs>$PLAIN_SHAPE</defs>
                    <pattern id="tile" width="99" height="99" patternUnits="userSpaceOnUse"><use href="#shape" $PLACED/></pattern>""",
            ),
            ROOT,
        ),
        Place(
            "marker in nested",
            inRoot(
                nested("""<marker id="dot" viewBox="0 0 9 9" markerWidth="9" markerHeight="9">$SHAPE</marker>""") +
                    """<path d="M9 9H50" marker-start="url(#dot)"/>""",
            ),
            NESTED,
        ),
        Place(
            "filter image from nested",
            inRoot(
                nested("<defs>$SHAPE</defs>") +
                    """<filter id="image"><feImage href="#shape"/></filter><rect width="99" height="99" filter="url(#image)"/>""",
            ),
            NESTED,
        ),
    )

private fun tiled(definition: String): String = inRoot("""$definition<rect width="99" height="99" fill="url(#tile)"/>""")
