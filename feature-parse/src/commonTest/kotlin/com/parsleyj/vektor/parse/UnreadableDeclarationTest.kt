package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** A declaration whose value cannot be read is ignored: the value set before it stays. */
class UnreadableDeclarationTest {
    @Test
    fun `an unreadable value keeps the value of an earlier declaration`() =
        runTest {
            val properties =
                mapOf(
                    "fill" to listOf("#D9D9D9", "color(display-p3 0.851 0.851 0.851)"),
                    "stroke" to listOf("url(#g) red", "oklch(0.8 0 0)"),
                    "stroke-width" to listOf("20", "calc(2px + 3px)"),
                    "fill-opacity" to listOf("0.5", "half"),
                    "fill-rule" to listOf("evenodd", "odd"),
                    "font-weight" to listOf("bold", "heavy"),
                    "color" to listOf("red", "lab(1 2 3)"),
                    "clip-path" to listOf("url(#c)", "url(c)"),
                    "clip-path:" to listOf("circle(4px)", "circle(oops)"),
                    "mask" to listOf("url(#m)", "linear-gradient(red, blue)"),
                    "filter" to listOf("url(#f)", "url(f)"),
                    "filter:" to listOf("blur(2px)", "nope(1)"),
                    "marker" to listOf("url(#m)", "square"),
                    "marker-start" to listOf("url(#m)", "square"),
                    "transform" to listOf("translate(1 2)", "translate(10em)"),
                    "x" to listOf("3", "calc(1px)"),
                    "rx" to listOf("3", "oops"),
                )
            for (entry in properties) {
                val property = entry.key.removeSuffix(suffix = ":")
                val good = "$property:${entry.value[0]}"
                val bad = "$property:${entry.value[1]}"
                val expected = shape(body = """<rect style="$good"/>""")
                val bodies =
                    listOf(
                        """<rect style="$good;$bad"/>""",
                        """<rect style="$bad;$good"/>""",
                        """<style>rect{$good;$bad}</style><rect/>""",
                        """<style>rect{$good}rect{$bad}</style><rect/>""",
                        """<style>rect{$good}rect{$bad !important}</style><rect/>""",
                        """<style>rect{$good}</style><rect style="$bad"/>""",
                    )
                for (body in bodies) {
                    assertEquals(expected = expected, actual = shape(body = body), message = body)
                }
            }
        }

    @Test
    fun `an unreadable declaration keeps the value of the attribute`() =
        runTest {
            val grey =
                shape(
                    body = """<rect fill="#D9D9D9" stroke-width="20" mask="url(#m)" marker="url(#m)" transform="scale(2)" x="3"/>""",
                )
            val bad = "fill:oklch(0.8 0 0);stroke-width:calc(1px);mask:oops;marker:oops;transform:scale(2px);x:1vw"
            val attributes = """fill="#D9D9D9" stroke-width="20" mask="url(#m)" marker="url(#m)" transform="scale(2)" x="3""""
            assertEquals(expected = grey, actual = shape(body = """<rect $attributes style="$bad"/>"""))
            assertEquals(expected = grey, actual = shape(body = """<style>rect{$bad}</style><rect $attributes/>"""))
        }

    @Test
    fun `an unreadable declaration on a tspan keeps the value of the attribute`() =
        runTest {
            val svg = """<svg><text><tspan fill="red" style="fill:oklch(0.8 0 0)">a</tspan></text></svg>"""
            val text =
                assertIs<SvgText>(
                    value =
                        VektorParser
                            .parse(xml = svg)
                            .doc.root.children
                            .single(),
                )
            assertEquals(
                expected = Paint.Solid(color = RED),
                actual = assertIs<SvgTextRun.Tspan>(value = text.runs.single()).style.fill,
            )
        }

    @Test
    fun `inherit still unsets and an unreadable attribute stays unset`() =
        runTest {
            assertNull(actual = rect(body = """<rect fill="red" style="fill:inherit"/>""").style.fill)
            assertNull(actual = rect(body = """<rect fill="oops"/>""").style.fill)
            assertNull(actual = rect(body = """<rect style="fill:oops"/>""").style.fill)
        }

    @Test
    fun `a keyword of css clears every property without a warning`() =
        runTest {
            val cleared = outcome(body = "<rect/>")
            for (declaration in STYLE_DECLARATIONS.lines() + CSS_ONLY_DECLARATIONS.lines()) {
                assertNotEquals(
                    illegal = cleared,
                    actual = outcome(body = """<rect style="$declaration"/>"""),
                    message = declaration,
                )
            }
            for (keyword in listOf("initial", "unset", "revert", "revert-layer", "INITIAL", "Unset", "Revert-Layer")) {
                for (declaration in STYLE_DECLARATIONS.lines()) {
                    val property = declaration.substringBefore(delimiter = ':')
                    val attribute = "$property=\"${declaration.substringAfter(delimiter = ':')}\""
                    val bodies =
                        listOf(
                            """<rect style="$declaration;$property:$keyword"/>""",
                            """<rect $attribute style="$property:$keyword"/>""",
                            """<style>rect{$property:$keyword}</style><rect $attribute/>""",
                            """<style>rect{$declaration}rect{$property: $keyword !important}</style><rect/>""",
                            """<rect $property="$keyword"/>""",
                        )
                    for (body in bodies) {
                        assertEquals(expected = cleared, actual = outcome(body = body), message = body)
                    }
                }
                for (declaration in CSS_ONLY_DECLARATIONS.lines()) {
                    val property = declaration.substringBefore(delimiter = ':')
                    val body = """<style>rect{$declaration}</style><rect style="$property:$keyword"/>"""
                    assertEquals(expected = cleared, actual = outcome(body = body), message = body)
                }
            }
        }

    @Test
    fun `a keyword of css clears the properties of elements without a style`() =
        runTest {
            val drawings =
                listOf(
                    """<linearGradient id="g"><stop @/></linearGradient>""" to "stop-color:red;stop-opacity:0.5",
                    """<filter id="f"><feFlood @/></filter>""" to "flood-color:red;flood-opacity:0.5",
                    """<filter id="f"><feDiffuseLighting @><feDistantLight/></feDiffuseLighting></filter>""" to
                        "lighting-color:red",
                )
            for (drawing in drawings) {
                val expected = outcome(body = drawing.first.replace(oldValue = "@", newValue = ""))
                for (declaration in drawing.second.split(';')) {
                    val property = declaration.substringBefore(delimiter = ':')
                    for (attributes in listOf("""style="$declaration;$property:Initial"""", """$property="unset"""")) {
                        assertEquals(
                            expected = expected,
                            actual = outcome(body = drawing.first.replace(oldValue = "@", newValue = attributes)),
                            message = attributes,
                        )
                    }
                }
            }
        }

    @Test
    fun `the automatic alignment baseline clears and a lone clip box is skipped`() =
        runTest {
            assertEquals(
                expected = outcome(body = "<rect/>"),
                actual = outcome(body = """<rect alignment-baseline="middle" style="alignment-baseline:auto"/>"""),
            )
            assertEquals(
                expected = outcome(body = "<rect/>"),
                actual = outcome(body = """<rect alignment-baseline="auto"/>"""),
            )
            val clipped =
                VektorParser.parse(
                    xml = """<svg><rect clip-path="url(#c)" style="clip-path:border-box"/></svg>""",
                )
            assertEquals(
                expected =
                    listOf(
                        element = "could not parse clip-path: border-box; ignoring the declaration",
                    ),
                actual =
                    clipped.issues.map {
                        it.message
                    },
            )
            assertEquals(
                expected = shape(body = """<rect clip-path="url(#c)"/>"""),
                actual = shape(body = """<rect clip-path="url(#c)" style="clip-path:border-box"/>"""),
            )
        }

    @Test
    fun `the warning says that the declaration is ignored`() =
        runTest {
            val inline = VektorParser.parse(xml = """<svg><rect style="fill:oklch(0.8 0 0)"/></svg>""").issues
            assertEquals(
                expected = "could not parse fill: oklch(0.8 0 0); ignoring the declaration",
                actual = inline.first().message,
            )
            val rule = VektorParser.parse(xml = "<svg><style>rect{fill:oklch(0.8 0 0)}</style><rect/></svg>").issues
            assertEquals(
                expected = "could not parse fill: oklch(0.8 0 0); ignoring the declaration",
                actual = rule.first().message,
            )
            val attribute = VektorParser.parse(xml = """<svg><rect fill="oklch(0.8 0 0)"/></svg>""").issues
            assertEquals(
                expected = """could not parse fill="oklch(0.8 0 0)"; treating as unset""",
                actual = attribute.first().message,
            )
        }

    private suspend fun rect(body: String): SvgRect =
        assertIs<SvgRect>(
            value =
                VektorParser
                    .parse(xml = "<svg>$body</svg>")
                    .doc.root.children
                    .single(),
        )

    /** The tree of this drawing and its issues. */
    private suspend fun outcome(body: String): String =
        VektorParser.parse(xml = "<svg>$body</svg>").let {
            "${it.doc.structure()} ${it.issues.map { issue ->
                issue.message
            }}"
        }

    /** What the declarations of this drawing set on its rectangle. */
    private suspend fun shape(body: String): List<Any?> =
        rect(body = body).let { listOf(it.style, it.transform, it.x, it.rx) }
}

private val RED = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)

/** A readable value for each property of a style. */
private val STYLE_DECLARATIONS =
    """
    fill:red
    stroke:url(#g) red
    stroke-width:2
    stroke-linecap:round
    stroke-linejoin:round
    stroke-miterlimit:2
    stroke-dasharray:1 2
    stroke-dashoffset:2
    fill-opacity:0.5
    stroke-opacity:0.5
    opacity:0.5
    fill-rule:evenodd
    color:red
    clip-path:url(#c)
    clip:rect(1 2 3 4)
    filter:url(#f)
    mask:url(#m)
    mask-type:alpha
    clip-rule:evenodd
    font-family:Arial
    font-size:20
    font-weight:bold
    font-style:italic
    font-stretch:condensed
    font-variant:small-caps
    font-kerning:none
    text-anchor:middle
    text-decoration:underline
    letter-spacing:2
    word-spacing:2
    baseline-shift:sub
    overflow:hidden
    direction:rtl
    writing-mode:tb
    dominant-baseline:middle
    alignment-baseline:middle
    unicode-bidi:embed
    display:none
    visibility:hidden
    paint-order:stroke
    marker:url(#m)
    marker-start:url(#m)
    marker-mid:url(#m)
    marker-end:url(#m)
    color-interpolation:linearRGB
    image-rendering:pixelated
    shape-rendering:crispEdges
    transform-origin:1 2
    vector-effect:non-scaling-stroke
    viewport-fill:red
    viewport-fill-opacity:0.5
    enable-background:new
    """.trimIndent()

/** The same for what no attribute sets, or what a declaration sets over the attribute. */
private val CSS_ONLY_DECLARATIONS =
    """
    mix-blend-mode:multiply
    isolation:isolate
    transform:scale(2)
    x:3
    y:3
    width:3
    height:3
    rx:3
    ry:3
    """.trimIndent()
