package com.parsleyj.vektor.core.style

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * AC4 — row/field bijection for [presentationProps]: the descriptor table
 * must have exactly one row per [Style] constructor parameter, no more and
 * no fewer, with unique CSS names. Also pins the read-time defaults: every
 * [ResolvedStyle] accessor on an all-null [Style] returns its row's
 * [StyleProp.resolvedDefault], and every row with a non-null
 * [StyleProp.initial] resolves to that same value.
 */
class PresentationPropTableStructureTest {
    @Test
    fun `table has exactly 51 rows with unique css names`() {
        assertEquals(51, presentationProps.size, "the table must carry exactly one row per Style field (51)")
        assertEquals(
            51,
            presentationProps.map { it.cssName }.distinct().size,
            "every row's css name must be unique — no property described twice",
        )
    }

    @Test
    fun `every field is reachable through exactly one row's get-lens`() {
        val fixture = PresentationPropertyFixtures.style
        val expected = PresentationPropertyFixtures.valuesByCssName

        assertEquals(
            expected.keys,
            presentationProps.map { it.cssName }.toSet(),
            "the table's css names must match the full 51-field set exactly (no missing, no extra)",
        )

        for (row in presentationProps) {
            assertEquals(
                expected[row.cssName],
                row.get(fixture),
                "row '${row.cssName}' must read back the fixture's own value for its field, not another row's",
            )
        }
    }

    @Test
    fun `every ResolvedStyle accessor on an all-null Style returns its row's resolvedDefault`() {
        val resolved = ResolvedStyle(Style())
        assertEquals(
            presentationProps.map { it.cssName }.toSet(),
            resolvedAccessors.keys,
            "every row must have exactly one ResolvedStyle accessor in this test's map",
        )
        for (row in presentationProps) {
            val accessor = resolvedAccessors.getValue(row.cssName)
            assertEquals(
                row.resolvedDefault,
                accessor(resolved),
                "ResolvedStyle accessor for '${row.cssName}' must fall back to its row's resolvedDefault",
            )
        }
    }

    @Test
    fun `rows with an initial resolve to that same value`() {
        for (row in presentationProps.filter { it.initial != null }) {
            assertEquals(
                row.initial,
                row.resolvedDefault,
                "row '${row.cssName}' declares one initial but resolves another default",
            )
        }
    }

    private companion object {
        val resolvedAccessors: Map<String, (ResolvedStyle) -> Any?> =
            mapOf(
                "fill" to { it.fill },
                "stroke" to { it.stroke },
                "stroke-width" to { it.strokeWidth },
                "stroke-linecap" to { it.strokeLineCap },
                "stroke-linejoin" to { it.strokeLineJoin },
                "stroke-miterlimit" to { it.strokeMiterLimit },
                "stroke-dasharray" to { it.strokeDashArray },
                "stroke-dashoffset" to { it.strokeDashOffset },
                "fill-opacity" to { it.fillOpacity },
                "stroke-opacity" to { it.strokeOpacity },
                "opacity" to { it.opacity },
                "fill-rule" to { it.fillRule },
                "color" to { it.color },
                "clip-path" to { it.clipPath },
                "clip" to { it.clip },
                "clip-rule" to { it.clipRule },
                // ResolvedStyle has no `filter` accessor (read straight off Style); its row default is null.
                "filter" to { null },
                "mask" to { it.mask },
                "mask-type" to { it.maskType },
                "font-family" to { it.fontFamily },
                "font-size" to { it.fontSize },
                "font-weight" to { it.fontWeight },
                "font-style" to { it.fontStyle },
                "font-stretch" to { it.fontStretch },
                "font-variant" to { it.fontVariant },
                "font-kerning" to { it.fontKerning },
                "text-anchor" to { it.textAnchor },
                "text-decoration" to { it.textDecoration },
                "letter-spacing" to { it.letterSpacing },
                "word-spacing" to { it.wordSpacing },
                "baseline-shift" to { it.baselineShift },
                "mix-blend-mode" to { it.mixBlendMode },
                "isolation" to { it.isolation },
                "overflow" to { it.overflow },
                "display" to { it.display },
                "visibility" to { it.visibility },
                "paint-order" to { it.paintOrder },
                "marker-start" to { it.markerStart },
                "marker-mid" to { it.markerMid },
                "marker-end" to { it.markerEnd },
                "image-rendering" to { it.imageRendering },
                "shape-rendering" to { it.shapeRendering },
                "transform-origin" to { it.transformOrigin },
                "direction" to { it.direction },
                "writing-mode" to { it.writingMode },
                "dominant-baseline" to { it.dominantBaseline },
                "alignment-baseline" to { it.alignmentBaseline },
                "unicode-bidi" to { it.unicodeBidi },
                "vector-effect" to { it.vectorEffect },
                "viewport-fill" to { it.viewportFill },
                "viewport-fill-opacity" to { it.viewportFillOpacity },
            )
    }
}
