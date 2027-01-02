package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.presentationPropertyNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Bidirectional linkage between the core presentation-property table
 * ([Style.presentationPropertyNames]) and the parser's style-handler table
 * (reachable here only through
 * [StyleAttributeReader.lookupStyleHandler]).
 *
 * Two failure modes this guards against:
 * - a core table row with no parser handler — an authored value could
 *   never reach that field;
 * - a parser handler with no core table row — a value the parser accepts
 *   but the shared cascade/fold/INITIAL table-driven machinery would never
 *   iterate.
 *
 * The `marker` shorthand is the one legitimate exception on the parser
 * side: it fans out to `marker-start`/`-mid`/`-end` and owns no single
 * `Style` field, so it is deliberately excluded from
 * [PARSER_HANDLER_CSS_NAMES_EXCLUDING_MARKER_SHORTHAND].
 *
 * Both tables' sizes are checked so an incomplete table fails even if the
 * remaining entries all match.
 */
class StylePropertyLinkageTest {
    private val reader = StyleAttributeReader(attribute = { null }, warn = {})

    @Test
    fun `readers share handler instances`() {
        val otherReader = StyleAttributeReader(attribute = { "different" }, warn = { error(message = it) })
        val fill = assertNotNull(actual = reader.lookupStyleHandler(cssName = "fill"))
        assertSame(expected = fill, actual = otherReader.lookupStyleHandler(cssName = "fill"))
    }

    @Test
    fun `every core table css name resolves to a parser style handler`() {
        assertEquals(
            expected = 54,
            actual = Style.presentationPropertyNames.size,
            message = "core table must be populated before this linkage check is meaningful",
        )
        for (cssName in Style.presentationPropertyNames) {
            assertNotNull(
                actual = reader.lookupStyleHandler(cssName = cssName),
                message = "core row '$cssName' has no matching parser StyleDeclHandler",
            )
        }
    }

    @Test
    fun `every parser handler except the marker shorthand appears as a core table row`() {
        assertEquals(
            expected = 54,
            actual = PARSER_HANDLER_CSS_NAMES_EXCLUDING_MARKER_SHORTHAND.size,
            message = "the parser-handler reference list must include every presentation property",
        )
        for (cssName in PARSER_HANDLER_CSS_NAMES_EXCLUDING_MARKER_SHORTHAND) {
            assertTrue(
                actual = cssName in Style.presentationPropertyNames,
                message = "parser handler '$cssName' has no matching core table row",
            )
        }
    }

    @Test
    fun `the marker shorthand still resolves despite its exemption from the core table`() {
        assertNotNull(
            actual = reader.lookupStyleHandler(cssName = "marker"),
            message = "the marker shorthand handler must still be registered on the parser side",
        )
    }
}

/**
 * Every CSS name registered in [StyleAttributeReader]'s `styleHandlers`
 * table EXCEPT the `marker` shorthand (see the class doc). Hardcoded here
 * because the reader exposes lookup-by-name
 * ([StyleAttributeReader.lookupStyleHandler]) but no enumeration of the
 * full handler list — this is the test's own reference enumeration, kept
 * in sync with the shared handler table by hand.
 */
private val PARSER_HANDLER_CSS_NAMES_EXCLUDING_MARKER_SHORTHAND: Set<String> =
    setOf(
        "fill",
        "stroke",
        "stroke-width",
        "stroke-linecap",
        "stroke-linejoin",
        "stroke-miterlimit",
        "stroke-dasharray",
        "stroke-dashoffset",
        "fill-opacity",
        "stroke-opacity",
        "opacity",
        "fill-rule",
        "color",
        "clip-path",
        "clip",
        "filter",
        "color-interpolation-filters",
        "mask",
        "mask-type",
        "clip-rule",
        "font-family",
        "font-size",
        "font-weight",
        "font-style",
        "font-stretch",
        "font-variant",
        "font-kerning",
        "text-anchor",
        "text-decoration",
        "letter-spacing",
        "word-spacing",
        "baseline-shift",
        "mix-blend-mode",
        "isolation",
        "overflow",
        "direction",
        "writing-mode",
        "dominant-baseline",
        "alignment-baseline",
        "unicode-bidi",
        "display",
        "visibility",
        "paint-order",
        "marker-start",
        "marker-mid",
        "marker-end",
        "color-interpolation",
        "image-rendering",
        "shape-rendering",
        "transform-origin",
        "vector-effect",
        "viewport-fill",
        "viewport-fill-opacity",
        "enable-background",
    )
