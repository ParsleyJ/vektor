package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.model.page
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IssueMessageTest {
    private val payload = "PRIVATE0".repeat(25_000)
    private val uri = "data:image/png,$payload"
    private val name = "n".repeat(60) + payload

    @Test
    fun `attribute and transform warnings omit the data payload`() =
        runTest {
            assertBounded(VektorParser.parse("""<svg><rect filter="url($uri)"/></svg>"""), "filter=")
            for (attribute in listOf("width", "transform", "clip-path", "fill")) {
                assertBounded(VektorParser.parse("""<svg><rect $attribute="url($uri)"/></svg>"""), "$attribute=")
                assertBounded(VektorParser.parse("""<svg><rect $attribute="$name"/></svg>"""), "$attribute=")
            }
            assertBounded(VektorParser.parse("""<svg><rect width="-1${" ".repeat(200_000)}"/></svg>"""), "negative width=")
        }

    @Test
    fun `inline and style sheet warnings omit long names and values`() =
        runTest {
            val messages =
                mapOf(
                    "fill:url($uri)" to "could not parse fill: ",
                    "fill:$name" to "could not parse fill: ",
                    "$name:red" to "unknown style property",
                    "filter:blur($uri)" to "could not parse filter: ",
                    "filter:$name(1)" to "unknown CSS filter function",
                )
            for (entry in messages) {
                assertBounded(VektorParser.parse("""<svg><rect style="${entry.key}"/></svg>"""), entry.value)
                assertBounded(VektorParser.parse("<svg><style>rect { ${entry.key} }</style><rect/></svg>"), entry.value)
            }
        }

    @Test
    fun `every attribute quotes only a preview of a long value`() =
        runTest {
            val expected = words(ATTRIBUTES) + words(STYLE_PROPERTIES)
            val attributes = expected + words(SILENT_ATTRIBUTES) + words(CSS_ONLY_PROPERTIES) + words(SILENT_PROPERTIES)
            val quoted = mutableSetOf<String>()
            for (value in listOf(uri.take(500), name.take(500))) {
                for (entry in ELEMENTS) {
                    for (element in words(entry.value)) {
                        val markup = attributes.joinToString(" ", "${entry.key}<$element ", "/>") { "$it=\"$value\"" }
                        val issues = VektorParser.parse(markup).issues
                        issues.forEach { assertBounded(it.message, element) }
                        quoted += attributes.filter { attribute -> issues.any { " $attribute=\"" in it.message } }
                    }
                }
            }
            assertEquals(expected, quoted)
        }

    @Test
    fun `every style property and filter function quotes only a preview of a long value`() =
        runTest {
            val expected = words(STYLE_PROPERTIES) + words(CSS_ONLY_PROPERTIES)
            val properties = expected + words(SILENT_PROPERTIES)
            val quoted = mutableSetOf<String>()
            for (value in listOf(uri.take(500), name.take(500))) {
                for (declaration in properties.map { "$it:$value" } + FILTER_FUNCTIONS.map { "filter:${it.replace("@", value)}" }) {
                    for (body in listOf("<rect style=\"$declaration\"/>", "<style>rect{$declaration}</style><rect/>")) {
                        val issues = VektorParser.parse("<svg>$body</svg>").issues
                        issues.forEach { assertBounded(it.message, declaration.take(80)) }
                        quoted += properties.filter { property -> issues.any { " $property: " in it.message } }
                    }
                }
            }
            assertEquals(expected, quoted)
        }

    @Test
    fun `gradient stop warnings omit long values`() =
        runTest {
            for (value in listOf("url($uri)", name, "url(data:image/svg+xml;charset=UTF-8,a;stop-opacity:$payload)")) {
                val stop = """<stop style="stop-color:$value"/>"""
                assertBounded(VektorParser.parse("<svg><linearGradient>$stop</linearGradient></svg>"), "could not parse stop-color: ")
            }
        }

    @Test
    fun `unknown element names are bounded in every kind of parent`() =
        runTest {
            for (parent in listOf("g", "linearGradient", "filter", "text")) {
                assertBounded(VektorParser.parse("<svg><$parent><$name/></$parent></svg>"), "skipping")
            }
            for (primitive in listOf("feMerge", "feComponentTransfer")) {
                assertBounded(VektorParser.parse("<svg><filter><$primitive><$name/></$primitive></filter></svg>"), "inside <$primitive>")
            }
            assertBounded(VektorParser.parse("<svg><g/></$name></svg>"), "no element is left")
            assertBounded(VektorParser.parse("<svg><g></$name></svg>"), "closes <g>")
            assertBounded(VektorParser.parse("<svg><$name>", unknown = UnknownPolicy.RecurseChildren), "without closing <n")
            assertBounded(VektorParser.parse("<svg><$name></svg>", unknown = UnknownPolicy.RecurseChildren), "is not closed before </svg>")
        }

    @Test
    fun `no part of a data URI that a splitter cuts appears`() =
        runTest {
            val styles =
                listOf(
                    "fill:url(data:image/svg+xml;charset=UTF-8,PRIVATE:tail)",
                    "fill:url(data:image/svg+xml;utf8,a;fill:PRIVATE)",
                    "fill:url('data:image/svg+xml;utf8,a;PRIVATE:1;stroke-width:PRIVATE')",
                    "fill:url(data:image/svg+xml;utf8,a;filter:blur(PRIVATE) PRIVATE(1))",
                    "filter:drop-shadow(data:image/png,PRIVATE)",
                    "filter:url(data:image/png,PRIVATE) PRIVATE(1)",
                    "fill:url('data:image/png&#10;,PRIVATE')",
                    "data:image/svg+xml;PRIVATE",
                    "fill:url(/* a */data:image/png,PRIVATE)",
                    "fill:url(da/* ; */ta:image/svg+xml;utf8,a;PRIVATE:1)",
                    "/* url(data:image/png,PRIVATE) */fill:oops",
                    "fill:url(data:PRIVATE)",
                    "fill:url(data:image/png%3Bbase64%2CPRIVATE)",
                )
            for (style in styles) {
                assertBounded(VektorParser.parse("""<svg><rect style="$style"/></svg>"""), "", style)
                assertBounded(VektorParser.parse("<svg><style>rect { $style }</style><rect/></svg>"), "", style)
            }
            assertBounded(VektorParser.parse("""<svg><rect filter="data:,PRIVATE(1)"/></svg>"""), "could not parse filter=")
        }

    @Test
    fun `braces inside a data URI do not make its rules quotable`() =
        runTest {
            val embedded = "url('data:image/svg+xml;utf8,<svg><style>.a{x:1}.b{PRIVATE:1}@media screen{.b{fill:PRIVATE}}</style></svg>')"
            val sheet = "<style><![CDATA[rect{fill:$embedded}]]></style>"
            assertBounded(VektorParser.parse("""<svg>$sheet<rect class="b"/></svg>"""), "could not parse fill: ")
        }

    @Test
    fun `a data URI leaves the warnings about other declarations as they are`() =
        runTest {
            val style = "colour:red;stroke:nope;fill:url(data:image/png;base64,PRIVATE);stroke-width:thick"
            val rule = "@font-face{src:url(data:font/woff;base64,PRIVATE)}circle{fill:url(data:image/png;base64,PRIVATE)}rect{colour:red}"
            assertEquals(
                listOf(
                    "unknown style property 'colour'; skipped",
                    "could not parse stroke: nope; ignoring the declaration",
                    "could not parse fill: url(data:image/png (34 characters); ignoring the declaration",
                    "could not parse stroke-width: thick; ignoring the declaration",
                ),
                VektorParser
                    .parse("""<svg><rect style="$style"/></svg>""")
                    .issues
                    .map { it.message }
                    .distinct(),
            )
            assertEquals(
                listOf("unknown style property 'colour'; skipped"),
                VektorParser.parse("<svg><style>$rule</style><rect/></svg>").issues.map { it.message },
            )
        }

    @Test
    fun `unsupported features return a normal name whole and bound a very long one`() =
        runTest {
            val result = VektorParser.parse("<svg><widget/><$name/></svg>")
            assertBounded(result, "skipping unsupported element")
            assertEquals(setOf("element:widget", "element:${"n".repeat(60)}…"), result.unsupportedFeatures())
        }

    @Test
    fun `an element name with the prefix data is no data URI`() =
        runTest {
            val result = VektorParser.parse("<svg><data:widget/><g><data:Series/></g><linearGradient><data:stop/></linearGradient></svg>")
            assertEquals(setOf("element:data:widget", "element:data:Series", "element:data:stop"), result.unsupportedFeatures())
        }

    @Test
    fun `projection warnings bound the id of every kind of reference`() =
        runTest {
            val rect = """<rect width="4" height="4" """
            val drawings =
                mapOf(
                    """<use href="#$name"/>""" to "unresolved use href",
                    """<g id="$name"><use href="#$name"/></g>""" to "use cycle",
                    """<use href="#$name"/><linearGradient id="$name"/>""" to "non-renderable",
                    """$rect fill="url(#$name)"/>""" to "unresolved paint reference",
                    """<clipPath id="$name"/>$rect fill="url(#$name)"/>""" to "supported paint server",
                    """<pattern id="$name" width="1" height="1">$rect fill="url(#$name)"/></pattern>$rect fill="url(#$name)"/>""" to
                        "cyclic paint",
                    """$rect filter="url(#$name)"/>""" to "filter reference",
                    """<filter id="f"><feOffset in="$name"/></filter>$rect filter="url(#f)"/>""" to "does not match any earlier result",
                    """<filter id="f"><feImage href="#$name"/></filter>$rect filter="url(#f)"/>""" to "renderable element",
                    """<filter id="f"><feImage href="$uri"/></filter>$rect filter="url(#f)"/>""" to "not a loaded image",
                    """<text><textPath href="#$name">a</textPath></text>""" to "textPath href",
                )
            for (entry in drawings) {
                val document = VektorParser.parse("""<svg viewBox="0 0 9 9">${entry.key}</svg>""").doc
                val issues = buildList<SvgIssue> { VektorPipeline.renderTree(document, onIssue = ::add) }
                assertBounded(ParseResult(document, issues), entry.value)
            }
        }

    @Test
    fun `an unknown page error bounds the names and ids it lists`() =
        runTest {
            val page = """<svg data-page="$name" id="$uri" width="9" height="9"/>"""
            val document = VektorParser.parse("""<svg viewBox="0 0 9 9">$page</svg>""").doc
            val failure = assertFailsWith<IllegalArgumentException> { document.page("$name?") }
            assertBounded(failure.message.let(::assertNotNull), "pages")
        }

    @Test
    fun `strict mode adds source information to a bounded error`() =
        runTest {
            val failure = assertFailsWith<IllegalArgumentException> { VektorParser.parse("<$name/>", strict = true) }
            val message = failure.message.let(::assertNotNull)
            assertBounded(message, name.take(10))
            assertTrue("expected root" in message && "line 1" in message)
        }

    private fun assertBounded(
        result: ParseResult,
        expected: String,
        input: String = expected,
    ) {
        assertTrue(result.issues.any { expected in it.message }, "no issue with '$expected' for $input")
        result.issues.forEach { assertBounded(it.message, input) }
    }

    private fun assertBounded(
        message: String,
        input: String,
    ) {
        assertTrue(message.length <= 300, "message has ${message.length} characters for $input")
        assertTrue("PRIVATE" !in message, "payload in '$message' for $input")
    }
}

/** The elements that read attributes, by the markup that leads to them. */
private val ELEMENTS =
    mapOf(
        "" to "svg",
        "<svg>" to
            "svg g a switch defs use image text symbol linearGradient radialGradient pattern clipPath mask marker filter " +
            "solidColor view path circle rect ellipse line polygon polyline style",
        "<svg><text>" to "tspan tref textPath a",
        "<svg><linearGradient>" to "stop",
        "<svg><filter>" to
            "feGaussianBlur feDropShadow feFlood feColorMatrix feComponentTransfer feOffset feMorphology feConvolveMatrix feBlend " +
            "feComposite feMerge feDisplacementMap feTile feDiffuseLighting feSpecularLighting feTurbulence feImage",
        "<svg><filter><feMerge>" to "feMergeNode",
        "<svg><filter><feComponentTransfer>" to "feFuncR",
        "<svg><filter><feDiffuseLighting>" to "feDistantLight fePointLight feSpotLight",
    )

/** The attributes whose bad value a message quotes, without the style properties. */
private const val ATTRIBUTES =
    "azimuth bias clipPathUnits cx cy diffuseConstant divisor dx dy elevation flood-color flood-opacity fr fx fy " +
        "gradientTransform gradientUnits height k1 k2 k3 k4 lighting-color limitingConeAngle markerHeight markerUnits " +
        "markerWidth maskContentUnits maskUnits numOctaves offset orient patternContentUnits patternTransform " +
        "patternUnits pointsAtX pointsAtY pointsAtZ preserveAspectRatio r radius refX refY rotate rx ry scale seed " +
        "solid-color solid-opacity specularConstant specularExponent spreadMethod startOffset stdDeviation stop-color stop-opacity " +
        "surfaceScale textLength transform values viewBox width x x1 x2 y y1 y2 z"

/** The attributes that take any value or that no message quotes. */
private const val SILENT_ATTRIBUTES =
    "amplitude baseFrequency class color-interpolation-filters d data-page edgeMode exponent filterUnits href id in " +
        "in2 intercept kernelMatrix lengthAdjust method mode operator order points preserveAlpha primitiveUnits " +
        "requiredExtensions requiredFeatures result side slope spacing stitchTiles systemLanguage tableValues " +
        "targetX targetY type xChannelSelector xlink:href yChannelSelector"

/** The style properties whose bad value a message quotes, as an attribute and in a declaration. */
private const val STYLE_PROPERTIES =
    "alignment-baseline baseline-shift clip clip-path clip-rule color color-interpolation-filters direction dominant-baseline " +
        "fill fill-opacity fill-rule filter font-kerning font-size font-stretch font-style font-variant font-weight image-rendering " +
        "letter-spacing marker marker-end marker-mid marker-start mask mask-type opacity overflow paint-order shape-rendering " +
        "stroke stroke-dasharray stroke-dashoffset stroke-linecap stroke-linejoin stroke-miterlimit stroke-opacity stroke-width " +
        "text-anchor text-decoration transform-origin unicode-bidi vector-effect viewport-fill viewport-fill-opacity visibility " +
        "word-spacing writing-mode"

/** The style properties that no attribute sets. */
private const val CSS_ONLY_PROPERTIES = "isolation mix-blend-mode"

/** The style properties that take any value. */
private const val SILENT_PROPERTIES = "display font-family"

private val FILTER_FUNCTIONS =
    listOf(
        "blur(@)",
        "brightness(@)",
        "contrast(@)",
        "drop-shadow(@)",
        "drop-shadow(@ 1)",
        "drop-shadow(1 @)",
        "drop-shadow(1 1 @)",
        "drop-shadow(1 1 1 1 @)",
        "drop-shadow(red @)",
        "grayscale(@)",
        "hue-rotate(@)",
        "invert(@)",
        "opacity(@)",
        "saturate(@)",
        "sepia(@)",
        "@(1)",
        "@(1",
        "blur(1) @",
    )

private fun words(list: String): Set<String> = list.split(' ').toSet()
