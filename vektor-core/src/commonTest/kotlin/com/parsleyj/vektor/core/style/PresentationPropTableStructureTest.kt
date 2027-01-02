package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.style.PresentationPropertyFixtures
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.StyleProp
import com.parsleyj.vektor.document.style.internal.domain.filterColorInterpolationProp
import com.parsleyj.vektor.document.style.internal.domain.presentationProps
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Row/field bijection for [presentationProps]: the descriptor table
 * must have exactly one row per [Style] constructor parameter, no more and
 * no fewer, with unique CSS names. Also pins the read-time defaults: every
 * [ResolvedStyle] accessor on an all-null [Style] returns its row's
 * [StyleProp.resolvedDefault].
 */
class PresentationPropTableStructureTest {
    @Test
    fun `table has exactly 54 rows with unique css names`() {
        assertEquals(
            expected = 54,
            actual = presentationProps.size,
            message = "the table must carry exactly one row per Style field",
        )
        assertEquals(
            expected = 54,
            actual = presentationProps.map { it.cssName }.distinct().size,
            message = "every row's css name must be unique — no property described twice",
        )
    }

    @Test
    fun `every field is reachable through exactly one row's get-lens`() {
        val fixture = PresentationPropertyFixtures.style
        val expected = PresentationPropertyFixtures.valuesByCssName

        assertEquals(
            expected = expected.keys,
            actual = presentationProps.map { it.cssName }.toSet(),
            message = "the table's css names must match the full field set exactly",
        )

        for (row in presentationProps) {
            assertEquals(
                expected = expected[row.cssName],
                actual = row.get(fixture),
                message = "row '${row.cssName}' must read back the fixture's own value for its field, not another row's",
            )
        }
    }

    @Test
    fun `every ResolvedStyle accessor on an all-null Style returns its row's resolvedDefault`() {
        val resolved = ResolvedStyle(style = Style())
        // The working space defaults on the filter definition, which has no ResolvedStyle.
        val shapeRows = presentationProps.filter { it != filterColorInterpolationProp }
        assertEquals(
            expected = shapeRows.map { it.cssName }.toSet(),
            actual = RESOLVED_ACCESSORS.keys,
            message = "every row must have exactly one ResolvedStyle accessor in this test's map",
        )
        for (row in shapeRows) {
            val accessor = RESOLVED_ACCESSORS.getValue(key = row.cssName)
            assertEquals(
                expected = row.resolvedDefault,
                actual = accessor(resolved),
                message = "ResolvedStyle accessor for '${row.cssName}' must fall back to its row's resolvedDefault",
            )
        }
    }

    private companion object {
        val RESOLVED_ACCESSORS: Map<String, (ResolvedStyle) -> Any?> =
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
                "color-interpolation" to { it.colorInterpolation },
                "enable-background" to { it.enableBackground },
            )
    }
}
