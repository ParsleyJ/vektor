package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.presentationPropertyNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * AC5 — bidirectional linkage between the core presentation-property table
 * ([Style.presentationPropertyNames]) and the parser's style-handler table
 * ([StyleAttributeReader.styleHandlers], reachable here only through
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
 * Each direction is gated behind an explicit `assertEquals(52, ...)` on
 * `Style.presentationPropertyNames`, so a core table that shrank back to
 * empty (or partial) would fail loudly rather than passing vacuously (an
 * empty set trivially satisfies "every element of the empty set...").
 */
class StylePropertyLinkageTest {
    private val reader = StyleAttributeReader(attribute = { null }, warn = {})

    @Test
    fun `every core table css name resolves to a parser style handler`() {
        assertEquals(
            52,
            Style.presentationPropertyNames.size,
            "core table must be populated before this linkage check is meaningful",
        )
        for (cssName in Style.presentationPropertyNames) {
            assertNotNull(
                reader.lookupStyleHandler(cssName),
                "core row '$cssName' has no matching parser StyleDeclHandler",
            )
        }
    }

    @Test
    fun `every parser handler except the marker shorthand appears as a core table row`() {
        assertEquals(
            52,
            PARSER_HANDLER_CSS_NAMES_EXCLUDING_MARKER_SHORTHAND.size,
            "sanity: this test's own hardcoded parser-handler reference list must list 52 names",
        )
        for (cssName in PARSER_HANDLER_CSS_NAMES_EXCLUDING_MARKER_SHORTHAND) {
            assertTrue(
                cssName in Style.presentationPropertyNames,
                "parser handler '$cssName' has no matching core table row",
            )
        }
    }

    @Test
    fun `the marker shorthand still resolves despite its exemption from the core table`() {
        assertNotNull(
            reader.lookupStyleHandler("marker"),
            "the marker shorthand handler must still be registered on the parser side",
        )
    }
}

/**
 * Every CSS name registered in [StyleAttributeReader]'s `styleHandlers`
 * table EXCEPT the `marker` shorthand (see the class doc). Hardcoded here
 * because the production class exposes lookup-by-name
 * ([StyleAttributeReader.lookupStyleHandler]) but no enumeration of the
 * full handler list — this is the test's own reference enumeration, kept
 * in sync with `StyleAttributeReader.styleHandlers` by hand.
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
    )
