package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** CSS keywords can be written in any mix of upper and lower case, in style sheets and in attributes. */
class CssKeywordCaseTest {
    @Test
    fun `keywords are read in upper case too`() =
        runTest {
            val unread = mutableListOf<String>()
            for (entry in keywords) {
                for (keyword in entry.value.split(' ') + "inherit") {
                    for (place in listOf(STYLE_SHEET, ATTRIBUTE)) {
                        if (read(property = entry.key, value = keyword.uppercase(), place = place) !=
                            read(property = entry.key, value = keyword, place = place)
                        ) {
                            unread += "${entry.key}: ${keyword.uppercase()} in $place"
                        }
                    }
                }
            }
            assertEquals(expected = emptyList(), actual = unread)
        }

    /** What [property] with this [value] gives over a weaker rule, and the warnings without the value in them. */
    private suspend fun read(
        property: String,
        value: String,
        place: String,
    ): String {
        // A `transform` attribute takes lower case only, as in browsers; the other two take no keywords.
        val asAttribute = place == ATTRIBUTE && property !in listOf("transform", "width", "rx")
        val weaker = weakerValues[property] ?: "1"
        val style = "<style>rect { $property: $weaker } #a { $property: $value }</style>"
        val svg =
            if (asAttribute) {
                """<svg><g fill="red"><rect id="a" width="1" height="1" $property="$value"/></g></svg>"""
            } else {
                """<svg>$style<g fill="red"><rect id="a" width="1" height="1"/></g></svg>"""
            }
        val result = VektorParser.parse(xml = svg)
        val rect = assertIs<SvgRect>(value = result.doc.getElementById(svgId = "a"))
        return "${rect.style} ${rect.transform} ${rect.width} ${rect.rx} ${result.issues.map {
            it.message.replace(
                oldValue = value,
                newValue = "",
            )
        }}"
    }
}

private const val STYLE_SHEET = "a style sheet"
private const val ATTRIBUTE = "an attribute"

private val weakerValues =
    mapOf(
        "fill" to "blue",
        "stroke" to "blue",
        "filter" to "url(#f)",
        "mask" to "url(#f)",
        "clip-path" to "url(#f)",
        "marker" to "url(#f)",
        "marker-start" to "url(#f)",
        "display" to "block",
        "visibility" to "visible",
        "transform" to "scale(2)",
        "text-decoration" to "underline",
        "font-style" to "oblique",
        "cursor" to "help",
    )

private val keywords =
    mapOf(
        "fill" to "none currentColor red context-fill",
        "stroke" to "none currentColor red context-stroke",
        "color" to "currentColor red",
        "stop-color" to "currentColor red",
        "flood-color" to "currentColor red",
        "filter" to "none blur(1px)",
        "mask" to "none",
        "clip-path" to "none circle(closest-side)",
        "marker" to "none",
        "marker-start" to "none",
        "display" to "none inline",
        "visibility" to "hidden collapse",
        "overflow" to "hidden visible auto",
        "clip" to "auto rect(auto,auto,auto,auto)",
        "clip-rule" to "evenodd nonzero",
        "fill-rule" to "evenodd nonzero",
        "stroke-linecap" to "round square butt",
        "stroke-linejoin" to "round bevel miter miter-clip",
        "stroke-dasharray" to "none",
        "vector-effect" to "none non-scaling-stroke",
        "transform" to "none translate(1px)",
        "transform-origin" to "left top center",
        "transform-box" to "fill-box view-box",
        "text-anchor" to "middle end start",
        "text-decoration" to "none underline overline line-through",
        "text-rendering" to "auto optimizeSpeed",
        "letter-spacing" to "normal",
        "word-spacing" to "normal",
        "baseline-shift" to "sub super baseline",
        "dominant-baseline" to "auto middle central",
        "alignment-baseline" to "auto middle central",
        "font-style" to "italic normal",
        "font-variant" to "small-caps normal",
        "font-weight" to "bold bolder lighter normal",
        "font-stretch" to "condensed normal",
        "font-kerning" to "auto none normal",
        "font-size" to "medium larger smaller x-large",
        "font" to "inherit",
        "direction" to "rtl ltr",
        "unicode-bidi" to "embed normal bidi-override",
        "writing-mode" to "tb lr vertical-rl",
        "image-rendering" to "auto pixelated optimizeSpeed",
        "shape-rendering" to "crispEdges auto",
        "mask-type" to "alpha luminance",
        "mix-blend-mode" to "multiply normal",
        "isolation" to "isolate auto",
        "paint-order" to "stroke normal",
        "color-interpolation" to "linearRGB sRGB auto",
        "color-interpolation-filters" to "linearRGB sRGB auto",
        "enable-background" to "new accumulate",
        "pointer-events" to "none all",
        "cursor" to "auto pointer",
        "width" to "auto",
        "rx" to "auto",
        "opacity" to "initial",
    )
