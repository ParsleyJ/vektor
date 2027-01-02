package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.core.projection.internal.domain.foldUseLayer
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.PresentationPropertyFixtures
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * `<use>` fold preserves every one of [Style]'s presentation
 * properties.
 *
 * [Style.foldUseLayer] is the layer [com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses] folds a `<use>`
 * element's own style UNDER its target's, once per clone (see the 9
 * `inline*` call sites in ExpandUses.kt). Before the table-driven rewrite,
 * `foldUseLayer` built its result with a `Style(...)` literal naming only
 * 16 of the 51 constructor parameters, so every other field defaulted to
 * `null` regardless of what the `use` argument carried — a `<use>`
 * authoring (say) `filter`, `mask`, `marker-start`, or `paint-order` had
 * that value silently discarded when folded onto an unset target.
 *
 * [use style folds onto a fully-unset target - every field survives] pins
 * the generic fold rule (`target.field ?: use.field`) across all fields
 * at once via [PresentationPropertyFixtures].
 *
 * The remaining tests pin the four fields with BESPOKE fold semantics
 * (context-paint fallback on fill/stroke, multiplicative opacity, and
 * `display:none` suppression) as regression guards.
 */
class FoldUseLayerAllPropertiesTest {
    @Test
    fun `use style folds onto a fully-unset target - every field survives`() {
        val use = PresentationPropertyFixtures.style
        val result = Style().foldUseLayer(use = use)

        val checks =
            listOf(
                "fill" to (result.fill == use.fill),
                "stroke" to (result.stroke == use.stroke),
                "strokeWidth" to (result.strokeWidth == use.strokeWidth),
                "strokeLineCap" to (result.strokeLineCap == use.strokeLineCap),
                "strokeLineJoin" to (result.strokeLineJoin == use.strokeLineJoin),
                "strokeMiterLimit" to (result.strokeMiterLimit == use.strokeMiterLimit),
                "strokeDashArray" to (result.strokeDashArray == use.strokeDashArray),
                "strokeDashOffset" to (result.strokeDashOffset == use.strokeDashOffset),
                "fillOpacity" to (result.fillOpacity == use.fillOpacity),
                "strokeOpacity" to (result.strokeOpacity == use.strokeOpacity),
                "opacity" to (result.opacity == use.opacity),
                "fillRule" to (result.fillRule == use.fillRule),
                "color" to (result.color == use.color),
                "clipPath" to (result.clipPath == use.clipPath),
                "clip" to (result.clip == use.clip),
                "clipRule" to (result.clipRule == use.clipRule),
                "filter" to (result.filter == use.filter),
                "mask" to (result.mask == use.mask),
                "maskType" to (result.maskType == use.maskType),
                "fontFamily" to (result.fontFamily == use.fontFamily),
                "fontSize" to (result.fontSize == use.fontSize),
                "fontWeight" to (result.fontWeight == use.fontWeight),
                "fontStyle" to (result.fontStyle == use.fontStyle),
                "fontStretch" to (result.fontStretch == use.fontStretch),
                "fontVariant" to (result.fontVariant == use.fontVariant),
                "fontKerning" to (result.fontKerning == use.fontKerning),
                "textAnchor" to (result.textAnchor == use.textAnchor),
                "textDecoration" to (result.textDecoration?.copy() == use.textDecoration),
                "letterSpacing" to (result.letterSpacing == use.letterSpacing),
                "wordSpacing" to (result.wordSpacing == use.wordSpacing),
                "baselineShift" to (result.baselineShift == use.baselineShift),
                "mixBlendMode" to (result.mixBlendMode == use.mixBlendMode),
                "isolation" to (result.isolation == use.isolation),
                "overflow" to (result.overflow == use.overflow),
                "display" to (result.display == use.display),
                "visibility" to (result.visibility == use.visibility),
                "paintOrder" to (result.paintOrder == use.paintOrder),
                "markerStart" to (result.markerStart == use.markerStart),
                "markerMid" to (result.markerMid == use.markerMid),
                "markerEnd" to (result.markerEnd == use.markerEnd),
                "imageRendering" to (result.imageRendering == use.imageRendering),
                "colorInterpolation" to (result.colorInterpolation == use.colorInterpolation),
                "shapeRendering" to (result.shapeRendering == use.shapeRendering),
                "transformOrigin" to (result.transformOrigin == use.transformOrigin),
                "direction" to (result.direction == use.direction),
                "writingMode" to (result.writingMode == use.writingMode),
                "dominantBaseline" to (result.dominantBaseline == use.dominantBaseline),
                "alignmentBaseline" to (result.alignmentBaseline == use.alignmentBaseline),
                "unicodeBidi" to (result.unicodeBidi == use.unicodeBidi),
                "vectorEffect" to (result.vectorEffect == use.vectorEffect),
                "viewportFill" to (result.viewportFill == use.viewportFill),
                "viewportFillOpacity" to (result.viewportFillOpacity == use.viewportFillOpacity),
                "colorInterpolationLinear" to (result.colorInterpolationLinear == use.colorInterpolationLinear),
            )

        assertEquals(expected = 53, actual = checks.size, message = "sanity: this fixture must cover all Style fields")
        val lost = checks.filterNot { it.second }.map { it.first }
        assertEquals(
            expected = emptyList(),
            actual = lost,
            message = "fields reset to null (or otherwise diverged) by the fold instead of falling back to the use's value",
        )
    }

    @Test
    fun `fill=context-fill defers to the use's fill rather than its stroke`() {
        val target = Style(fill = Paint.ContextFill)
        val use =
            Style(
                fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)),
            )
        val result = target.foldUseLayer(use = use)
        assertEquals(
            expected = use.fill,
            actual = result.fill,
            message = "context-fill on the target must defer to the use's OWN fill",
        )
    }

    @Test
    fun `stroke=context-stroke defers to the use's stroke rather than its fill`() {
        val target = Style(stroke = Paint.ContextStroke)
        val use =
            Style(
                fill = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)),
            )
        val result = target.foldUseLayer(use = use)
        assertEquals(
            expected = use.stroke,
            actual = result.stroke,
            message = "context-stroke on the target must defer to the use's OWN stroke",
        )
    }

    @Test
    fun `target opacity is multiplied by use opacity`() {
        val target = Style(opacity = 0.4f)
        val use = Style(opacity = 0.5f)
        val result = target.foldUseLayer(use = use)
        assertEquals(expected = 0.2f, actual = result.opacity.let(block = ::assertNotNull), absoluteTolerance = 1e-6f)
    }

    @Test
    fun `use display none suppresses the target subtree even when the target has its own display`() {
        val target = Style(display = Display.Inline)
        val use = Style(display = Display.None)
        val result = target.foldUseLayer(use = use)
        assertEquals(
            expected = Display.None,
            actual = result.display,
            message = "the use's explicit display:none must beat the target's own non-null display",
        )
    }
}
