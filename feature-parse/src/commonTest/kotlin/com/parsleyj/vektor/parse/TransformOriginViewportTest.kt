package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Stands for the `transform` and `transform-origin` under test. */
private const val PLACED = "{PLACED}"

private const val SHAPE = """<rect id="shape" width="16" height="16" $PLACED/>"""
private const val PLAIN_SHAPE = """<rect id="shape" width="16" height="16"/>"""

private val ROOT = Size(width = 256f, height = 128f)
private val NESTED = Size(width = 64f, height = 32f)
private val SYMBOL = Size(width = 32f, height = 48f)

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
                    val expected = place.at(attributes = """transform="${halfAround(viewport = place.viewport)}"""")
                    place.at(attributes = """transform="scale(.5)" transform-origin="50% 25%"""").drawing() !=
                        expected.drawing()
                }
            assertEquals(expected = emptyList(), actual = wrong.map { it.name })
        }

    @Test
    fun `a document with an origin in percent draws the same when it is written and read again`() =
        runTest {
            for (place in PLACES) {
                val original = place.at(attributes = """transform="scale(.5)" transform-origin="50% 25%"""")
                val written = writeSvg(doc = original).svg
                val reparsed = VektorParser.parse(xml = written).doc
                assertEquals(
                    expected = original.drawing(),
                    actual = reparsed.drawing(),
                    message = "${place.name}\n$written",
                )
                assertEquals(expected = written, actual = writeSvg(doc = reparsed).svg, message = place.name)
            }
        }

    @Test
    fun `an origin in user units starts at 0 also with another start of the viewBox or without one`() =
        runTest {
            for (root in listOf("""viewBox="-40 60 256 128"""", "")) {
                val place = Place(name = root, svg = "<svg $root>$SHAPE</svg>", viewport = ROOT)
                val expected = place.at(attributes = """transform="matrix(.5 0 0 .5 4 8)"""")
                val original = place.at(attributes = """transform="scale(.5)" transform-origin="8px 16"""")
                assertEquals(expected = expected.drawing(), actual = original.drawing(), message = root)
                assertEquals(
                    expected = writeSvg(doc = expected).svg,
                    actual = writeSvg(doc = original).svg,
                    message = root,
                )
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
                    """<defs>${SHAPE.replace(
                        oldValue = "<rect",
                        newValue = "<rect font-size=\"20\"",
                    )}</defs><use href="#shape" font-size="40"/>""" to
                        20f,
                    """<defs>$SHAPE<use id="copy" href="#shape"/></defs><use href="#copy" font-size="40"/>""" to 40f,
                    """<defs>$PLAIN_SHAPE<use id="copy" href="#shape" $PLACED/></defs><use href="#copy" font-size="40"/>""" to
                        40f,
                    """<pattern id="tile" width="99" height="99" patternUnits="userSpaceOnUse"><g font-size="40">$SHAPE</g></pattern>
                        <rect width="99" height="99" fill="url(#tile)"/>""" to 40f,
                )
            val wrong =
                documents.filter { document ->
                    val place = Place(name = "font size", svg = inRoot(content = document.key), viewport = ROOT)
                    val expected =
                        place
                            .at(
                                attributes = """transform="${halfAround(
                                    viewport =
                                        Size(
                                            width =
                                                2f * document.value,
                                            height = 2f * document.value,
                                        ),
                                )}"""",
                            ).drawing()
                    listOf("1em .5em", "2ex 1ex").any {
                        place.at(attributes = """transform="scale(.5)" transform-origin="$it"""").drawing() != expected
                    }
                }
            assertEquals(expected = emptyList(), actual = wrong.keys.toList())
        }
}

/** `scale(.5)` around the point at 50% and 25% of [viewport]. */
private fun halfAround(viewport: Size): String = "matrix(.5 0 0 .5 ${viewport.width / 4f} ${viewport.height / 8f})"

private suspend fun Place.at(attributes: String): SvgDocument =
    VektorParser.parse(xml = svg.replace(oldValue = PLACED, newValue = attributes)).doc

private fun inRoot(content: String): String = """<svg viewBox="0 0 256 128">$content</svg>"""

private fun nested(content: String): String =
    """<svg x="3" width="128" height="128" viewBox="0 0 64 32">$content</svg>"""

private const val MASK = """<mask id="mask" maskUnits="userSpaceOnUse" x="0" y="0" width="99" height="99">$SHAPE</mask>"""
private const val MASKED = """<rect width="99" height="99" mask="url(#mask)"/>"""

private val PLACES: List<Place> =
    listOf(
        Place(name = "root", svg = inRoot(content = SHAPE), viewport = ROOT),
        Place(
            name = "root with another start",
            svg = """<svg viewBox="-40 60 256 128">$SHAPE</svg>""",
            viewport = ROOT,
        ),
        Place(name = "root without a viewBox", svg = """<svg width="256" height="128">$SHAPE</svg>""", viewport = ROOT),
        Place(name = "nested", svg = inRoot(content = nested(content = SHAPE)), viewport = NESTED),
        Place(
            name = "group in nested",
            svg = inRoot(content = nested(content = """<g $PLACED>$PLAIN_SHAPE</g>""")),
            viewport = NESTED,
        ),
        Place(
            name = "text in nested",
            svg = inRoot(content = nested(content = """<text $PLACED>a</text>""")),
            viewport = NESTED,
        ),
        Place(
            name = "nested with another start",
            svg = inRoot(content = """<svg width="9" height="9" viewBox="7 5 64 32">$SHAPE</svg>"""),
            viewport = NESTED,
        ),
        Place(
            name = "nested without a viewBox",
            svg = inRoot(content = """<svg width="64" height="32">$SHAPE</svg>"""),
            viewport = NESTED,
        ),
        Place(name = "nested without a size", svg = inRoot(content = """<svg>$SHAPE</svg>"""), viewport = ROOT),
        Place(
            name = "the nested svg itself",
            svg = inRoot(content = """<svg width="64" height="32" $PLACED>$PLAIN_SHAPE</svg>"""),
            viewport = ROOT,
        ),
        Place(
            name = "use in nested",
            svg =
                inRoot(
                    content = """<defs>$PLAIN_SHAPE</defs>${nested(content = """<use href="#shape" $PLACED/>""")}""",
                ),
            viewport = NESTED,
        ),
        Place(
            name = "shape of a use in nested",
            svg = inRoot(content = """<defs>$SHAPE</defs>${nested(content = """<use href="#shape"/>""")}"""),
            viewport = NESTED,
        ),
        Place(
            name = "shape from nested",
            svg = inRoot(content = """${nested(content = "<defs>$SHAPE</defs>")}<use href="#shape"/>"""),
            viewport = ROOT,
        ),
        Place(
            name = "copied group with nested",
            svg = inRoot(content = """<defs><g id="g">${nested(content = SHAPE)}</g></defs><use href="#g"/>"""),
            viewport = NESTED,
        ),
        Place(
            name = "symbol with a viewBox",
            svg = symbol(attributes = """viewBox="0 0 32 48"""", size = """width="99" height="99""""),
            viewport = SYMBOL,
        ),
        Place(
            name = "symbol with a size",
            svg = symbol(attributes = "", size = """width="32" height="48""""),
            viewport = SYMBOL,
        ),
        Place(
            name = "symbol with a width",
            svg = symbol(attributes = "", size = """width="32""""),
            viewport = Size(width = SYMBOL.width, height = ROOT.height),
        ),
        Place(name = "symbol", svg = symbol(attributes = "", size = ""), viewport = ROOT),
        Place(
            name = "use in symbol",
            svg = inRoot(content = """<defs>$PLAIN_SHAPE</defs>$USE_IN_SYMBOL<use href="#s"/>"""),
            viewport = SYMBOL,
        ),
        Place(
            name = "symbol in nested",
            svg =
                inRoot(
                    content = """<symbol id="s" overflow="visible">$SHAPE</symbol>${nested(
                        content = """<use href="#s"/>""",
                    )}""",
                ),
            viewport = NESTED,
        ),
        Place(name = "mask in nested", svg = inRoot(content = nested(content = MASK) + MASKED), viewport = NESTED),
        Place(
            name = "mask in symbol",
            svg = inRoot(content = """<symbol id="s" viewBox="0 0 32 48">$MASK$MASKED</symbol><use href="#s"/>"""),
            viewport = ROOT,
        ),
        Place(
            name = "clip path in nested",
            svg =
                inRoot(
                    content = """${nested(
                        content = """<clipPath id="clip">$SHAPE</clipPath>""",
                    )}<rect width="99" height="99" clip-path="url(#clip)"/>""",
                ),
            viewport = NESTED,
        ),
        Place(
            name = "use in a clip path",
            svg =
                inRoot(
                    content = """<defs>$PLAIN_SHAPE</defs><clipPath id="clip"><use href="#shape" $PLACED/></clipPath>
                    <rect width="99" height="99" clip-path="url(#clip)"/>""",
                ),
            viewport = ROOT,
        ),
        Place(
            name = "path of a text in nested",
            svg =
                inRoot(
                    content = """${nested(
                        content = """<path id="line" d="M0 0H50" $PLACED/>""",
                    )}<text><textPath href="#line">a</textPath></text>""",
                ),
            viewport = NESTED,
        ),
    )

private const val USE_IN_SYMBOL = """<symbol id="s" viewBox="0 0 32 48"><use href="#shape" $PLACED/></symbol>"""

private fun symbol(
    attributes: String,
    size: String,
): String = inRoot(content = """<symbol id="s" $attributes>$SHAPE</symbol><use href="#s" $size/>""")

private val DEFINITIONS_THAT_ARE_NOT_WRITTEN: List<Place> =
    listOf(
        Place(
            name = "pattern in nested",
            svg =
                tiled(
                    definition =
                        nested(
                            content = """<pattern id="tile" width="99" height="99" patternUnits="userSpaceOnUse">$SHAPE</pattern>""",
                        ),
                ),
            viewport = NESTED,
        ),
        Place(
            name = "nested in a pattern",
            svg =
                tiled(
                    definition = """<pattern id="tile" width="99" height="99" patternUnits="userSpaceOnUse">${nested(
                        content = SHAPE,
                    )}</pattern>""",
                ),
            viewport = NESTED,
        ),
        Place(
            name = "use in a pattern",
            svg =
                tiled(
                    definition = """<defs>$PLAIN_SHAPE</defs>
                    <pattern id="tile" width="99" height="99" patternUnits="userSpaceOnUse"><use href="#shape" $PLACED/></pattern>""",
                ),
            viewport = ROOT,
        ),
        Place(
            name = "marker in nested",
            svg =
                inRoot(
                    content =
                        nested(
                            content = """<marker id="dot" viewBox="0 0 9 9" markerWidth="9" markerHeight="9">$SHAPE</marker>""",
                        ) +
                            """<path d="M9 9H50" marker-start="url(#dot)"/>""",
                ),
            viewport = NESTED,
        ),
        Place(
            name = "filter image from nested",
            svg =
                inRoot(
                    content =
                        nested(content = "<defs>$SHAPE</defs>") +
                            """<filter id="image"><feImage href="#shape"/></filter><rect width="99" height="99" filter="url(#image)"/>""",
                ),
            viewport = NESTED,
        ),
    )

private fun tiled(definition: String): String =
    inRoot(content = """$definition<rect width="99" height="99" fill="url(#tile)"/>""")
