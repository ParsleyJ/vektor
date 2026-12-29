package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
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
                val property = entry.key.removeSuffix(":")
                val good = "$property:${entry.value[0]}"
                val bad = "$property:${entry.value[1]}"
                val expected = shape("""<rect style="$good"/>""")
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
                    assertEquals(expected, shape(body), body)
                }
            }
        }

    @Test
    fun `an unreadable declaration keeps the value of the attribute`() =
        runTest {
            val grey = shape("""<rect fill="#D9D9D9" stroke-width="20" mask="url(#m)" marker="url(#m)" transform="scale(2)" x="3"/>""")
            val bad = "fill:oklch(0.8 0 0);stroke-width:calc(1px);mask:oops;marker:oops;transform:scale(2px);x:1vw"
            val attributes = """fill="#D9D9D9" stroke-width="20" mask="url(#m)" marker="url(#m)" transform="scale(2)" x="3""""
            assertEquals(grey, shape("""<rect $attributes style="$bad"/>"""))
            assertEquals(grey, shape("""<style>rect{$bad}</style><rect $attributes/>"""))
        }

    @Test
    fun `an unreadable declaration on a tspan keeps the value of the attribute`() =
        runTest {
            val svg = """<svg><text><tspan fill="red" style="fill:oklch(0.8 0 0)">a</tspan></text></svg>"""
            val text =
                assertIs<SvgText>(
                    VektorParser
                        .parse(svg)
                        .doc.root.children
                        .single(),
                )
            assertEquals(Paint.Solid(RED), assertIs<SvgTextRun.Tspan>(text.runs.single()).style.fill)
        }

    @Test
    fun `inherit still unsets and an unreadable attribute stays unset`() =
        runTest {
            assertNull(rect("""<rect fill="red" style="fill:inherit"/>""").style.fill)
            assertNull(rect("""<rect fill="oops"/>""").style.fill)
            assertNull(rect("""<rect style="fill:oops"/>""").style.fill)
        }

    @Test
    fun `a keyword of css clears every property without a warning`() =
        runTest {
            val cleared = outcome("<rect/>")
            for (declaration in STYLE_DECLARATIONS.lines() + CSS_ONLY_DECLARATIONS.lines()) {
                assertNotEquals(cleared, outcome("""<rect style="$declaration"/>"""), declaration)
            }
            for (keyword in listOf("initial", "unset", "revert", "revert-layer", "INITIAL", "Unset", "Revert-Layer")) {
                for (declaration in STYLE_DECLARATIONS.lines()) {
                    val property = declaration.substringBefore(':')
                    val attribute = "$property=\"${declaration.substringAfter(':')}\""
                    val bodies =
                        listOf(
                            """<rect style="$declaration;$property:$keyword"/>""",
                            """<rect $attribute style="$property:$keyword"/>""",
                            """<style>rect{$property:$keyword}</style><rect $attribute/>""",
                            """<style>rect{$declaration}rect{$property: $keyword !important}</style><rect/>""",
                            """<rect $property="$keyword"/>""",
                        )
                    for (body in bodies) {
                        assertEquals(cleared, outcome(body), body)
                    }
                }
                for (declaration in CSS_ONLY_DECLARATIONS.lines()) {
                    val property = declaration.substringBefore(':')
                    val body = """<style>rect{$declaration}</style><rect style="$property:$keyword"/>"""
                    assertEquals(cleared, outcome(body), body)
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
                    """<filter id="f"><feDiffuseLighting @><feDistantLight/></feDiffuseLighting></filter>""" to "lighting-color:red",
                )
            for (drawing in drawings) {
                val expected = outcome(drawing.first.replace("@", ""))
                for (declaration in drawing.second.split(';')) {
                    val property = declaration.substringBefore(':')
                    for (attributes in listOf("""style="$declaration;$property:Initial"""", """$property="unset"""")) {
                        assertEquals(expected, outcome(drawing.first.replace("@", attributes)), attributes)
                    }
                }
            }
        }

    @Test
    fun `the automatic alignment baseline clears and a lone clip box is skipped`() =
        runTest {
            assertEquals(outcome("<rect/>"), outcome("""<rect alignment-baseline="middle" style="alignment-baseline:auto"/>"""))
            assertEquals(outcome("<rect/>"), outcome("""<rect alignment-baseline="auto"/>"""))
            val clipped = VektorParser.parse("""<svg><rect clip-path="url(#c)" style="clip-path:border-box"/></svg>""")
            assertEquals(listOf("could not parse clip-path: border-box; ignoring the declaration"), clipped.issues.map { it.message })
            assertEquals(shape("""<rect clip-path="url(#c)"/>"""), shape("""<rect clip-path="url(#c)" style="clip-path:border-box"/>"""))
        }

    @Test
    fun `the warning says that the declaration is ignored`() =
        runTest {
            val inline = VektorParser.parse("""<svg><rect style="fill:oklch(0.8 0 0)"/></svg>""").issues
            assertEquals("could not parse fill: oklch(0.8 0 0); ignoring the declaration", inline.first().message)
            val rule = VektorParser.parse("<svg><style>rect{fill:oklch(0.8 0 0)}</style><rect/></svg>").issues
            assertEquals("could not parse fill: oklch(0.8 0 0); ignoring the declaration", rule.first().message)
            val attribute = VektorParser.parse("""<svg><rect fill="oklch(0.8 0 0)"/></svg>""").issues
            assertEquals("""could not parse fill="oklch(0.8 0 0)"; treating as unset""", attribute.first().message)
        }

    private suspend fun rect(body: String): SvgRect =
        assertIs<SvgRect>(
            VektorParser
                .parse("<svg>$body</svg>")
                .doc.root.children
                .single(),
        )

    /** The tree of this drawing and its issues. */
    private suspend fun outcome(body: String): String =
        VektorParser.parse("<svg>$body</svg>").let { "${it.doc.structure()} ${it.issues.map { issue -> issue.message }}" }

    /** What the declarations of this drawing set on its rectangle. */
    private suspend fun shape(body: String): List<Any?> = rect(body).let { listOf(it.style, it.transform, it.x, it.rx) }
}

private val RED = Color.Resolved(1f, 0f, 0f, 1f)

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
