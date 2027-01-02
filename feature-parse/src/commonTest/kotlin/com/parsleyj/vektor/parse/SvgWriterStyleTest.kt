package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TransformOrigin
import com.parsleyj.vektor.document.style.presentationPropertyNames
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.write.writeSvg
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Values for every style property that the parser knows. The first of each changes the drawing, but for [NOT_DRAWN]. */
private val SAMPLES: Map<String, List<String>> =
    mapOf(
        "fill" to listOf("#123456", "none", "currentColor", "url(#gradient) #aabbcc", "context-stroke"),
        "stroke" to listOf("#123456", "none", "url(#gradient)"),
        "stroke-width" to listOf(element = "2.5"),
        "stroke-linecap" to listOf("round", "square"),
        "stroke-linejoin" to listOf("round", "bevel"),
        "stroke-miterlimit" to listOf(element = "7"),
        "stroke-dasharray" to listOf("3 1", "none"),
        "stroke-dashoffset" to listOf(element = "1.5"),
        "fill-opacity" to listOf(element = "0.3"),
        "stroke-opacity" to listOf(element = "0.3"),
        "opacity" to listOf(element = "0.3"),
        "fill-rule" to listOf(element = "evenodd"),
        "color" to listOf(element = "#654321"),
        "clip-path" to
            listOf(
                "url(#clip)",
                "circle(2px at 25% 3px)",
                "circle(closest-side at 0px 0px) view-box",
                "ellipse(farthest-side 10% at 1em 2px) fill-box",
                "inset(1px 5% 2px 3px)",
                "inset(1px 1px 1px 1px round 2px) stroke-box",
                "inset(0px 0px 0px 0px round 2px / 3px)",
                "polygon(0px 0px, 50% 0px, 3mm 4px)",
                "polygon(evenodd, 0px 0px, 9px 0px, 0px 9px)",
                "path('M0 0L9 0L0 9Z')",
                "path(evenodd, 'M0 0L9 0L0 9Z')",
            ),
        "clip" to listOf("rect(1px, 5px, 4px, 2px)", "rect(auto, 10%, auto, 2px)", "auto"),
        "clip-rule" to listOf(element = "evenodd"),
        "filter" to listOf("url(#blur)", "blur(2px)"),
        "mask" to listOf("url(#mask)", "none"),
        "mask-type" to listOf("alpha", "luminance"),
        "font-family" to listOf(element = "Inter, sans-serif"),
        "font-size" to listOf(element = "21"),
        "font-weight" to listOf(element = "700"),
        "font-style" to listOf("italic", "oblique"),
        "font-stretch" to
            listOf(
                "condensed",
                "normal",
                "ultra-condensed",
                "extra-condensed",
                "semi-condensed",
                "semi-expanded",
                "expanded",
                "extra-expanded",
                "ultra-expanded",
                "87.3%",
            ),
        "font-variant" to listOf("small-caps", "normal"),
        "font-kerning" to listOf("none", "normal", "auto"),
        "text-anchor" to listOf("middle", "end"),
        "text-decoration" to listOf("underline", "underline overline line-through", "none"),
        "letter-spacing" to listOf("2.5", "-1px", "0.1em", "normal"),
        "word-spacing" to listOf("2.5", "-1px", "0.1em", "normal"),
        "baseline-shift" to listOf("sub", "super", "baseline", "3.5", "-2px", "33.3%", "-7%"),
        "mix-blend-mode" to
            listOf(
                "multiply",
                "normal",
                "screen",
                "overlay",
                "darken",
                "lighten",
                "color-dodge",
                "color-burn",
                "hard-light",
                "soft-light",
                "difference",
                "exclusion",
                "hue",
                "saturation",
                "color",
                "luminosity",
            ),
        "isolation" to listOf("isolate", "auto"),
        "overflow" to listOf("visible", "hidden", "scroll", "auto"),
        "display" to listOf("none", "inline"),
        "visibility" to listOf("hidden", "visible"),
        "paint-order" to listOf("stroke", "markers fill", "normal"),
        "marker-start" to listOf(element = "url(#marker)"),
        "marker-mid" to listOf(element = "url(#marker)"),
        "marker-end" to listOf(element = "url(#marker)"),
        "color-interpolation" to listOf("linearRGB", "sRGB"),
        "color-interpolation-filters" to listOf("sRGB", "linearRGB"),
        "image-rendering" to listOf(element = "pixelated"),
        "shape-rendering" to listOf(element = "crispEdges"),
        "transform-origin" to listOf("10 20", "5mm -3px", "25% 33.3%", "right bottom", "1em 2ex"),
        "direction" to listOf("rtl", "ltr"),
        "writing-mode" to listOf("tb", "vertical-rl", "vertical-lr", "horizontal-tb"),
        "dominant-baseline" to
            listOf(
                "hanging",
                "auto",
                "use-script",
                "no-change",
                "reset-size",
                "ideographic",
                "alphabetic",
                "mathematical",
                "central",
                "middle",
                "text-before-edge",
                "text-after-edge",
            ),
        "alignment-baseline" to
            listOf(
                "middle",
                "baseline",
                "before-edge",
                "text-before-edge",
                "central",
                "after-edge",
                "text-after-edge",
                "ideographic",
                "alphabetic",
                "hanging",
                "mathematical",
            ),
        "unicode-bidi" to listOf("embed", "bidi-override", "normal"),
        "vector-effect" to listOf("non-scaling-stroke", "none"),
        "viewport-fill" to listOf("#123456", "none", "url(#gradient)"),
        "viewport-fill-opacity" to listOf(element = "0.3"),
        "enable-background" to listOf("new", "new 1 2 30 40"),
    )

/** The style properties that VeKTor keeps in the document but does not draw. */
private val NOT_DRAWN: Set<String> =
    setOf("font-stretch", "font-variant", "font-kerning", "shape-rendering", "enable-background")

/** The elements of [document] that a test can style, by id. */
private val PLACES: List<String> =
    listOf("root", "group", "shape", "image", "inner", "text", "span", "use", "named", "clipped", "mask", "symbol")

/** A document in which each style property changes the drawing at one of the [PLACES] at least. [styles] is by place. */
private fun document(styles: Map<String, String> = emptyMap()): String {
    val at = PLACES.associateWith { "id=\"$it\" style=\"${styles[it].orEmpty()}\"" }
    return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 80 60" color="#00ff00" viewport-fill="#eeeeee" ${at["root"]}>
        <defs>
          <linearGradient id="gradient"><stop offset="0" stop-color="red"/><stop offset="1" stop-color="blue"/></linearGradient>
          <marker id="marker"><circle r="1"/></marker>
          <filter id="blur"><feGaussianBlur stdDeviation="2"/></filter>
          <clipPath id="clip"><path ${at["clipped"]} d="M0 0 H9 V9 H0 Z M3 3 H6 V6 H3 Z"/></clipPath>
          <mask id="mask" ${at["mask"]}><rect width="9" height="9" fill="#888888"/></mask>
          <g ${at["named"]} transform="rotate(30)"><rect width="3" height="4"/><text>named <tspan>one</tspan></text></g>
          <symbol ${at["symbol"]} viewBox="0 0 9 9"><circle r="3"/></symbol>
        </defs>
        <g ${at["group"]} transform="matrix(0.5 0.25 -0.25 2 3 1)">
          <path ${at["shape"]} transform="scale(2)" d="M0 0 L9 3 L0 6 L4 -2 Z" stroke="currentColor" stroke-dasharray="2 1"/>
          <rect width="3" height="4" clip-path="url(#clip)" stroke-width="0.5"/>
          <image ${at["image"]} width="5" height="5" href="data:image/png;base64,iVBORw0KGgo="/>
          <svg ${at["inner"]} x="4" width="9" height="9"><rect width="20" height="4" mask="url(#mask)"/></svg>
          <text ${at["text"]} x="5" y="30">AV office <tspan ${at["span"]} dy="2">two words</tspan></text>
        </g>
        <use ${at["use"]} href="#named" x="2" transform="rotate(90)"/>
        <use href="#symbol" width="18" height="18"/>
        <circle r="4" fill="url(#gradient)" filter="url(#blur)"/>
    </svg>"""
}

/** What `writeSvg` does with each style property (ADR-0027 and its amendments). */
class SvgWriterStyleTest {
    @Test
    fun `inset corner radii write the shortest shorthand and round trip`() =
        runTest {
            val cases =
                mapOf(
                    "0px" to "",
                    "1px 1px 1px 1px" to " round 1px",
                    "1px 2px 1px 2px" to " round 1px 2px",
                    "1px 2px 3px 2px" to " round 1px 2px 3px",
                    "1px 2px 3px 4px" to " round 1px 2px 3px 4px",
                    "1px 2px / 1px 2px 1px 2px" to " round 1px 2px",
                    "1px 2px 3px 4px / 5px 6px 5px 6px" to " round 1px 2px 3px 4px / 5px 6px",
                )
            for (case in cases) {
                val source = """<svg><rect width="100" height="100" clip-path="inset(0 round ${case.key})"/></svg>"""
                val written = writeSvg(doc = VektorParser.parse(xml = source).doc).svg
                assertTrue(actual = """clip-path="inset(0 0 0 0${case.value})"""" in written, message = written)
                val again = writeSvg(doc = VektorParser.parse(xml = written).doc).svg
                assertEquals(expected = written, actual = again)
            }
        }

    @Test
    fun `every style property is written`() =
        runTest {
            assertEquals(expected = Style.presentationPropertyNames, actual = SAMPLES.keys)
            val plain = VektorParser.parse(xml = document()).doc.drawing()
            val notDrawn = mutableSetOf<String>()
            for (sample in SAMPLES) {
                val property = sample.key
                val values = sample.value
                val atEachPlace = PLACES.map { document(styles = mapOf(pair = it to "$property: ${values.first()}")) }
                val everywhere =
                    values.drop(n = 1).map { value ->
                        document(styles = PLACES.associateWith { "$property: $value" })
                    }
                everywhere.forEach { checkWritten(xml = it, property = property) }
                if (atEachPlace.map { checkWritten(xml = it, property = property) }.all { it == plain }) {
                    notDrawn += property
                }
            }
            assertEquals(expected = NOT_DRAWN, actual = notDrawn)
        }

    @Test
    fun `text properties are written as attributes in table order`() =
        runTest {
            val written =
                roundTrip(
                    xml = """<svg><text writing-mode="vertical-rl" letter-spacing="0.5em" word-spacing="3" direction="rtl"
                            dominant-baseline="text-before-edge" text-decoration="line-through underline" font-stretch="62.5%"
                            font-variant="small-caps" unicode-bidi="bidi-override" paint-order="stroke">a<tspan
                            baseline-shift="33.3%" alignment-baseline="before-edge">b</tspan></text></svg>""",
                ).written
            val text =
                """<text font-stretch="62.5%" font-variant="small-caps" text-decoration="underline line-through" letter-spacing="8" """ +
                    """word-spacing="3" paint-order="stroke fill markers" direction="rtl" writing-mode="tb-rl" """ +
                    """dominant-baseline="text-before-edge" unicode-bidi="bidi-override">a""" +
                    """<tspan baseline-shift="33.3%" alignment-baseline="before-edge">b</tspan></text>"""
            assertTrue(actual = text in written, message = written)
        }

    @Test
    fun `properties without a presentation attribute are written in a style attribute`() =
        runTest {
            val written =
                roundTrip(
                    xml = """<svg><g id="g" fill="red" vector-effect="non-scaling-stroke" data-a="1"
                            style="isolation: isolate; mix-blend-mode: color-dodge; font-kerning: none"/></svg>""",
                ).written
            val group =
                """<g id="g" fill="#ff0000" vector-effect="non-scaling-stroke" """ +
                    """style="font-kerning: none; mix-blend-mode: color-dodge; isolation: isolate" data-a="1"/>"""
            assertTrue(actual = group in written, message = written)
        }

    @Test
    fun `the alpha of a viewport fill goes to its opacity`() =
        runTest {
            val written =
                roundTrip(
                    xml = """<svg viewBox="0 0 9 9" viewport-fill="rgba(255, 0, 0, 0.5)" viewport-fill-opacity="0.5"/>""",
                ).written
            assertTrue(
                actual = """viewport-fill="#ff0000" viewport-fill-opacity="0.25"/>""" in written,
                message = written,
            )
            val opaque = roundTrip(xml = """<svg viewBox="0 0 9 9" viewport-fill="red"/>""").written
            assertTrue(actual = """viewport-fill="#ff0000"/>""" in opaque, message = opaque)
        }

    @Test
    fun `a paint order without all three layers is reported and left out`() =
        runTest {
            val doc = VektorParser.parse(xml = """<svg><rect id="r" width="1" height="1" stroke="red"/></svg>""").doc
            val strokeOnly = Style(paintOrder = persistentListOf(PaintOrderSlot.STROKE))
            val written = writeSvg(doc = doc.set(svgId = "r", attr = Attributes.Style, value = strokeOnly))
            assertFalse(actual = "paint-order" in written.svg, message = written.svg)
            assertTrue(actual = "'paint-order'" in written.issues.single().message, message = written.issues.toString())
        }

    @Test
    fun `a known transform origin becomes part of the matrix`() =
        runTest {
            val result =
                roundTrip(
                    xml = """<svg viewBox="10 0 100 80">
                        <rect width="1" height="1" transform="matrix(0 1 -1 0 0 0)" transform-origin="10 20"/>
                        <g transform="scale(2)" transform-origin="right 25%"/>
                        <text transform="scale(2)" transform-origin="1in">a</text>
                        <svg width="9" height="9" transform="scale(3)" transform-origin="center"/>
                        <use href="#none" transform="scale(3)" transform-origin="1pc 0"/>
                    </svg>""",
                )
            for (element in listOf(
                """<rect x="0" y="0" width="1" height="1" transform="matrix(0 1 -1 0 30 10)"/>""",
                """<g transform="matrix(2 0 0 2 -100 -20)"/>""",
                """<text transform="matrix(2 0 0 2 -96 -40)">""",
                """<g transform="matrix(3 0 0 3 -100 -80)"><svg width="9" height="9"/></g>""",
                """<use xlink:href="#none" x="0" y="0" transform="matrix(3 0 0 3 -32 0)"/>""",
            )) {
                assertTrue(actual = element in result.written, message = "$element\n${result.written}")
            }
            assertFalse(actual = "transform-origin" in result.written, message = result.written)
        }

    @Test
    fun `a transform origin that depends on more than the matrix stays a property`() =
        runTest {
            val inEm =
                Style(
                    transformOrigin =
                        TransformOrigin(
                            x = OriginComponent.Len(length = Length(value = 1f, unit = LengthUnit.EM)),
                            y = OriginComponent.Percent(fraction = 0.5f),
                        ),
                )
            for (element in listOf("rect", "svg")) {
                val doc =
                    VektorParser
                        .parse(
                            xml = """<svg viewBox="0 0 9 9"><$element id="a" width="9" height="9" transform="scale(2)"/></svg>""",
                        ).doc
                val written = writeSvg(doc = doc.set(svgId = "a", attr = Attributes.Style, value = inEm)).svg
                assertTrue(
                    actual =
                        """height="9" transform="matrix(2 0 0 2 0 0)" transform-origin="1em 50%"/>""" in written,
                    message = written,
                )
            }
            val onRoot =
                roundTrip(xml = """<svg viewBox="10 0 9 9" transform="scale(2)"><rect width="1" height="1"/></svg>""")
            assertTrue(
                actual = """transform="matrix(2 0 0 2 0 0)" transform-origin="50% 50%">""" in onRoot.written,
                message = onRoot.written,
            )
            for (content in listOf(
                """<rect width="1" height="1" transform="translate(3)" transform-origin="10 20"/>""",
                """<rect width="1" height="1" transform-origin="10 20"/>""",
                """<symbol transform-origin="10 20" viewBox="0 0 9 9"/>""",
                """<text><tspan transform-origin="10 20">a</tspan></text>""",
            )) {
                val result = roundTrip(xml = """<svg viewBox="0 0 100 80">$content</svg>""")
                assertTrue(actual = """transform-origin="10 20"""" in result.written, message = result.written)
                assertEquals(expected = result.original.structure(), actual = result.reparsed.structure())
            }
            val withoutBox =
                roundTrip(
                    xml = """<svg><rect width="1" height="1" transform="scale(2)" transform-origin="10% 20"/></svg>""",
                )
            assertTrue(actual = """transform-origin="10% 20"""" in withoutBox.written, message = withoutBox.written)
        }

    @Test
    fun `inherited text properties act the same on a group a use and the element it names`() =
        runTest {
            val plain = VektorParser.parse(xml = document()).doc.drawing()
            val style = "letter-spacing: 2; dominant-baseline: hanging; direction: rtl; paint-order: stroke"
            for (places in listOf(
                listOf(element = "group"),
                listOf(element = "use"),
                listOf(element = "named"),
                listOf("use", "named"),
                listOf("root", "use", "text"),
            )) {
                val result = roundTrip(xml = document(styles = places.associateWith { style }))
                assertNotEquals(illegal = plain, actual = result.original.drawing(), message = places.toString())
            }
        }

    /** Checks the round trip of [xml] and returns its drawing. */
    private suspend fun checkWritten(
        xml: String,
        property: String,
    ): String {
        val result = roundTrip(xml = xml)
        if (property != "transform-origin") {
            assertEquals(
                expected = result.original.structure(),
                actual = result.reparsed.structure(),
                message = result.written,
            )
        }
        return result.original.drawing()
    }
}
