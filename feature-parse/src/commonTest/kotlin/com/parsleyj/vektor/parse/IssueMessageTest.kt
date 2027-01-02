package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.model.page
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class IssueMessageTest {
    private val payload = "PRIVATE0".repeat(n = 25_000)
    private val uri = "data:image/png,$payload"
    private val name = "n".repeat(n = 60) + payload

    @Test
    fun `attribute and transform warnings omit the data payload`() =
        runTest {
            assertBounded(
                result = VektorParser.parse(xml = """<svg><rect filter="url($uri)"/></svg>"""),
                expected = "filter=",
            )
            for (attribute in listOf("width", "transform", "clip-path", "fill")) {
                assertBounded(
                    result = VektorParser.parse(xml = """<svg><rect $attribute="url($uri)"/></svg>"""),
                    expected = "$attribute=",
                )
                assertBounded(
                    result = VektorParser.parse(xml = """<svg><rect $attribute="$name"/></svg>"""),
                    expected = "$attribute=",
                )
            }
            assertBounded(
                result = VektorParser.parse(xml = """<svg><rect width="-1${" ".repeat(n = 200_000)}"/></svg>"""),
                expected = "negative width=",
            )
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
                assertBounded(
                    result = VektorParser.parse(xml = """<svg><rect style="${entry.key}"/></svg>"""),
                    expected = entry.value,
                )
                assertBounded(
                    result = VektorParser.parse(xml = "<svg><style>rect { ${entry.key} }</style><rect/></svg>"),
                    expected = entry.value,
                )
            }
        }

    @Test
    fun `every attribute quotes only a preview of a long value`() =
        runTest {
            val expected = words(list = ATTRIBUTES) + words(list = STYLE_PROPERTIES)
            val attributes =
                expected + words(list = SILENT_ATTRIBUTES) + words(list = CSS_ONLY_PROPERTIES) +
                    words(list = SILENT_PROPERTIES)
            val quoted = mutableSetOf<String>()
            for (value in listOf(uri.take(n = 500), name.take(n = 500))) {
                for (entry in ELEMENTS) {
                    for (element in words(list = entry.value)) {
                        val markup =
                            attributes.joinToString(
                                separator = " ",
                                prefix = "${entry.key}<$element ",
                                postfix = "/>",
                            ) {
                                "$it=\"$value\""
                            }
                        val issues = VektorParser.parse(xml = markup).issues
                        issues.forEach { assertBounded(message = it.message, input = element) }
                        quoted += attributes.filter { attribute -> issues.any { " $attribute=\"" in it.message } }
                    }
                }
            }
            assertEquals(expected = expected, actual = quoted)
        }

    @Test
    fun `every style property and filter function quotes only a preview of a long value`() =
        runTest {
            val expected = words(list = STYLE_PROPERTIES) + words(list = CSS_ONLY_PROPERTIES)
            val properties = expected + words(list = SILENT_PROPERTIES)
            val quoted = mutableSetOf<String>()
            for (value in listOf(uri.take(n = 500), name.take(n = 500))) {
                for (declaration in properties.map { "$it:$value" } +
                    FILTER_FUNCTIONS.map { "filter:${it.replace(oldValue = "@", newValue = value)}" }) {
                    for (body in listOf("<rect style=\"$declaration\"/>", "<style>rect{$declaration}</style><rect/>")) {
                        val issues = VektorParser.parse(xml = "<svg>$body</svg>").issues
                        issues.forEach { assertBounded(message = it.message, input = declaration.take(n = 80)) }
                        quoted += properties.filter { property -> issues.any { " $property: " in it.message } }
                    }
                }
            }
            assertEquals(expected = expected, actual = quoted)
        }

    @Test
    fun `gradient stop warnings omit long values`() =
        runTest {
            for (value in listOf("url($uri)", name, "url(data:image/svg+xml;charset=UTF-8,a;stop-opacity:$payload)")) {
                val stop = """<stop style="stop-color:$value"/>"""
                assertBounded(
                    result = VektorParser.parse(xml = "<svg><linearGradient>$stop</linearGradient></svg>"),
                    expected = "could not parse stop-color: ",
                )
            }
        }

    @Test
    fun `unknown element names are bounded in every kind of parent`() =
        runTest {
            for (parent in listOf("g", "linearGradient", "filter", "text")) {
                assertBounded(
                    result = VektorParser.parse(xml = "<svg><$parent><$name/></$parent></svg>"),
                    expected = "skipping",
                )
            }
            for (primitive in listOf("feMerge", "feComponentTransfer")) {
                assertBounded(
                    result = VektorParser.parse(xml = "<svg><filter><$primitive><$name/></$primitive></filter></svg>"),
                    expected = "inside <$primitive>",
                )
            }
            assertBounded(result = VektorParser.parse(xml = "<svg><g/></$name></svg>"), expected = "no element is left")
            assertBounded(result = VektorParser.parse(xml = "<svg><g></$name></svg>"), expected = "closes <g>")
            assertBounded(
                result = VektorParser.parse(xml = "<svg><$name>", unknown = UnknownPolicy.RecurseChildren),
                expected = "without closing <n",
            )
            assertBounded(
                result = VektorParser.parse(xml = "<svg><$name></svg>", unknown = UnknownPolicy.RecurseChildren),
                expected = "is not closed before </svg>",
            )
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
                assertBounded(
                    result = VektorParser.parse(xml = """<svg><rect style="$style"/></svg>"""),
                    expected = "",
                    input = style,
                )
                assertBounded(
                    result = VektorParser.parse(xml = "<svg><style>rect { $style }</style><rect/></svg>"),
                    expected = "",
                    input = style,
                )
            }
            assertBounded(
                result = VektorParser.parse(xml = """<svg><rect filter="data:,PRIVATE(1)"/></svg>"""),
                expected = "could not parse filter=",
            )
        }

    @Test
    fun `braces inside a data URI do not make its rules quotable`() =
        runTest {
            val embedded = "url('data:image/svg+xml;utf8,<svg><style>.a{x:1}.b{PRIVATE:1}@media screen{.b{fill:PRIVATE}}</style></svg>')"
            val sheet = "<style><![CDATA[rect{fill:$embedded}]]></style>"
            assertBounded(
                result = VektorParser.parse(xml = """<svg>$sheet<rect class="b"/></svg>"""),
                expected = "could not parse fill: ",
            )
        }

    @Test
    fun `a data URI leaves the warnings about other declarations as they are`() =
        runTest {
            val style = "colour:red;stroke:nope;fill:url(data:image/png;base64,PRIVATE);stroke-width:thick"
            val rule = "@font-face{src:url(data:font/woff;base64,PRIVATE)}circle{fill:url(data:image/png;base64,PRIVATE)}rect{colour:red}"
            assertEquals(
                expected =
                    listOf(
                        "unknown style property 'colour'; skipped",
                        "could not parse stroke: nope; ignoring the declaration",
                        "could not parse fill: url(data:image/png (34 characters); ignoring the declaration",
                        "could not parse stroke-width: thick; ignoring the declaration",
                    ),
                actual =
                    VektorParser
                        .parse(xml = """<svg><rect style="$style"/></svg>""")
                        .issues
                        .map { it.message }
                        .distinct(),
            )
            assertEquals(
                expected = listOf(element = "unknown style property 'colour'; skipped"),
                actual = VektorParser.parse(xml = "<svg><style>$rule</style><rect/></svg>").issues.map { it.message },
            )
        }

    @Test
    fun `unsupported features return a normal name whole and bound a very long one`() =
        runTest {
            val result = VektorParser.parse(xml = "<svg><widget/><$name/></svg>")
            assertBounded(result = result, expected = "skipping unsupported element")
            assertEquals(
                expected = setOf("element:widget", "element:${"n".repeat(n = 60)}…"),
                actual = result.unsupportedFeatures(),
            )
        }

    @Test
    fun `an element name with the prefix data is no data URI`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = "<svg><data:widget/><g><data:Series/></g><linearGradient><data:stop/></linearGradient></svg>",
                )
            assertEquals(
                expected = setOf("element:data:widget", "element:data:Series", "element:data:stop"),
                actual = result.unsupportedFeatures(),
            )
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
                    """<filter id="f"><feOffset in="$name"/></filter>$rect filter="url(#f)"/>""" to
                        "does not match any earlier result",
                    """<filter id="f"><feImage href="#$name"/></filter>$rect filter="url(#f)"/>""" to
                        "renderable element",
                    """<filter id="f"><feImage href="$uri"/></filter>$rect filter="url(#f)"/>""" to "not a loaded image",
                    """<text><textPath href="#$name">a</textPath></text>""" to "textPath href",
                )
            for (entry in drawings) {
                val document = VektorParser.parse(xml = """<svg viewBox="0 0 9 9">${entry.key}</svg>""").doc
                val issues =
                    buildList<SvgIssue> { ProjectAssembly.pipeline().renderTree(document = document, onIssue = ::add) }
                assertBounded(result = ParseResult(doc = document, issues = issues), expected = entry.value)
            }
        }

    @Test
    fun `an unknown page error bounds the names and ids it lists`() =
        runTest {
            val page = """<svg data-page="$name" id="$uri" width="9" height="9"/>"""
            val document = VektorParser.parse(xml = """<svg viewBox="0 0 9 9">$page</svg>""").doc
            val failure = assertFailsWith<IllegalArgumentException> { document.page(key = "$name?") }
            assertBounded(message = failure.message.let(block = ::assertNotNull), input = "pages")
        }

    @Test
    fun `strict mode adds source information to a bounded error`() =
        runTest {
            val failure =
                assertFailsWith<IllegalArgumentException> { VektorParser.parse(xml = "<$name/>", strict = true) }
            val message = failure.message.let(block = ::assertNotNull)
            assertBounded(message = message, input = name.take(n = 10))
            assertTrue(actual = "expected root" in message && "line 1" in message)
        }

    private fun assertBounded(
        result: ParseResult,
        expected: String,
        input: String = expected,
    ) {
        assertTrue(
            actual = result.issues.any { expected in it.message },
            message = "no issue with '$expected' for $input",
        )
        result.issues.forEach { assertBounded(message = it.message, input = input) }
    }

    private fun assertBounded(
        message: String,
        input: String,
    ) {
        assertTrue(actual = message.length <= 300, message = "message has ${message.length} characters for $input")
        assertTrue(actual = "PRIVATE" !in message, message = "payload in '$message' for $input")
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
