package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.ClipEdge
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.ClipValue
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.FontKerning
import com.parsleyj.vektor.document.style.FontStretch
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.FontVariant
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.ShapeRendering
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.TextDecoration
import com.parsleyj.vektor.document.style.TransformOrigin
import com.parsleyj.vektor.document.style.UnicodeBidi
import com.parsleyj.vektor.document.style.VectorEffect
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.document.style.WritingMode
import com.parsleyj.vektor.document.style.internal.domain.StyleAccumulator
import com.parsleyj.vektor.document.style.internal.domain.StyleProp
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import kotlinx.collections.immutable.persistentListOf

/**
 * Shared test fixture for the presentation-property descriptor-table
 * tests: one non-initial, mutually-distinguishable value per [Style] field,
 * defined once and exposed two ways — as a fully-populated [style] and as
 * [valuesByCssName] keyed by CSS name for table-driven row lookups.
 *
 * Every value here is deliberately DIFFERENT from that field's SVG initial
 * value (see [SvgInitialValues] / the doc comments on [Style]'s
 * properties), so a silent reset-to-null, a wrong-inherit, or a
 * missing/duplicated table row is detectable field-by-field instead of
 * being masked by a coincidental match with the initial value.
 *
 * `internal` (module-visible across packages, not just this file's
 * package) so the style table/cascade tests and the projection fold test can
 * share one definition — see the no-local-functions/DRY house rule.
 */
internal object PresentationPropertyFixtures {
    val fill: Paint = Paint.Solid(color = Color.Resolved(r = 0.10f, g = 0.20f, b = 0.30f, a = 1f))
    val stroke: Paint = Paint.Solid(color = Color.Resolved(r = 0.40f, g = 0.50f, b = 0.60f, a = 1f))
    val strokeWidth: Float = 7f
    val strokeLineCap: StrokeLineCap = StrokeLineCap.Round
    val strokeLineJoin: StrokeLineJoin = StrokeLineJoin.Round
    val strokeMiterLimit: Float = 9f
    val strokeDashArray = persistentListOf(3f, 1f)
    val strokeDashOffset: Float = 5f
    val fillOpacity: Float = 0.6f
    val strokeOpacity: Float = 0.7f
    val opacity: Float = 0.8f
    val fillRule: FillRule = FillRule.EvenOdd
    val color: Color = Color.Resolved(r = 0.15f, g = 0.25f, b = 0.35f, a = 1f)
    val clipPath: ClipPathValue = ClipPathValue.Ref(id = "clipA")
    val clip: ClipValue =
        ClipValue.Rect(
            top = ClipEdge.Offset(length = Length(value = 1f, unit = LengthUnit.PX)),
            right = ClipEdge.Auto,
            bottom = ClipEdge.Offset(length = Length(value = 2f, unit = LengthUnit.PX)),
            left = ClipEdge.Auto,
        )
    val clipRule: FillRule = FillRule.EvenOdd
    val filter: FilterValue = FilterValue.Ref(id = "filterA")
    val mask: MaskValue = MaskValue.Ref(id = "maskA")
    val maskType: MaskType = MaskType.ALPHA
    val fontFamily: String = "Consolas"
    val fontSize: Float = 42f
    val fontWeight: Int = 700
    val fontStyle: FontStyle = FontStyle.ITALIC
    val fontStretch: FontStretch = FontStretch.Condensed
    val fontVariant: FontVariant = FontVariant.SMALL_CAPS
    val fontKerning: FontKerning = FontKerning.NONE
    val textAnchor: TextAnchor = TextAnchor.END
    val textDecoration: TextDecoration = TextDecoration(underline = true, overline = false, lineThrough = true)
    val letterSpacing: Float = 3f
    val wordSpacing: Float = 4f
    val baselineShift: BaselineShift = BaselineShift.Sub
    val mixBlendMode: BlendMode = BlendMode.Multiply
    val isolation: Isolation = Isolation.ISOLATE
    val overflow: Overflow = Overflow.VISIBLE
    val display: Display = Display.None
    val visibility: Visibility = Visibility.Hidden
    val paintOrder = persistentListOf(PaintOrderSlot.MARKERS, PaintOrderSlot.FILL, PaintOrderSlot.STROKE)
    val markerStart: String = "mStart"
    val markerMid: String = "mMid"
    val markerEnd: String = "mEnd"
    val imageRendering: ImageRendering = ImageRendering.Pixelated
    val shapeRendering: ShapeRendering = ShapeRendering.CrispEdges
    val transformOrigin: TransformOrigin =
        TransformOrigin(x = OriginComponent.Percent(fraction = 0.25f), y = OriginComponent.Percent(fraction = 0.75f))
    val direction: Direction = Direction.RTL
    val writingMode: WritingMode = WritingMode.VERTICAL_RL
    val dominantBaseline: DominantBaseline = DominantBaseline.HANGING
    val alignmentBaseline: AlignmentBaseline = AlignmentBaseline.MIDDLE
    val unicodeBidi: UnicodeBidi = UnicodeBidi.BIDI_OVERRIDE
    val vectorEffect: VectorEffect = VectorEffect.NonScalingStroke
    val viewportFill: Paint = Paint.Solid(color = Color.Resolved(r = 0.9f, g = 0.8f, b = 0.7f, a = 1f))
    val viewportFillOpacity: Float = 0.33f
    val colorInterpolation: ColorInterpolation = ColorInterpolation.LINEAR_RGB
    val colorInterpolationLinear: Boolean = false
    val enableBackground: EnableBackground =
        EnableBackground.New(
            region = Rect(x = 1f, y = 2f, width = 3f, height = 4f),
        )

    /** A [Style] with every field set to its fixture value above. */
    val style: Style =
        Style(
            fill = fill,
            stroke = stroke,
            strokeWidth = strokeWidth,
            strokeLineCap = strokeLineCap,
            strokeLineJoin = strokeLineJoin,
            strokeMiterLimit = strokeMiterLimit,
            strokeDashArray = strokeDashArray,
            strokeDashOffset = strokeDashOffset,
            fillOpacity = fillOpacity,
            strokeOpacity = strokeOpacity,
            opacity = opacity,
            fillRule = fillRule,
            color = color,
            clipPath = clipPath,
            clip = clip,
            clipRule = clipRule,
            filter = filter,
            mask = mask,
            maskType = maskType,
            fontFamily = fontFamily,
            fontSize = fontSize,
            fontWeight = fontWeight,
            fontStyle = fontStyle,
            fontStretch = fontStretch,
            fontVariant = fontVariant,
            fontKerning = fontKerning,
            textAnchor = textAnchor,
            textDecoration = textDecoration,
            letterSpacing = letterSpacing,
            wordSpacing = wordSpacing,
            baselineShift = baselineShift,
            mixBlendMode = mixBlendMode,
            isolation = isolation,
            overflow = overflow,
            display = display,
            visibility = visibility,
            paintOrder = paintOrder,
            markerStart = markerStart,
            markerMid = markerMid,
            markerEnd = markerEnd,
            imageRendering = imageRendering,
            shapeRendering = shapeRendering,
            transformOrigin = transformOrigin,
            direction = direction,
            writingMode = writingMode,
            dominantBaseline = dominantBaseline,
            alignmentBaseline = alignmentBaseline,
            unicodeBidi = unicodeBidi,
            vectorEffect = vectorEffect,
            viewportFill = viewportFill,
            viewportFillOpacity = viewportFillOpacity,
            colorInterpolation = colorInterpolation,
            colorInterpolationLinear = colorInterpolationLinear,
            enableBackground = enableBackground,
        )

    /**
     * The same values as [style], keyed by CSS name — for table-driven
     * tests that look a value up by [StyleProp.cssName] rather than by
     * field name.
     */
    val valuesByCssName: Map<String, Any?> =
        mapOf(
            "fill" to fill,
            "stroke" to stroke,
            "stroke-width" to strokeWidth,
            "stroke-linecap" to strokeLineCap,
            "stroke-linejoin" to strokeLineJoin,
            "stroke-miterlimit" to strokeMiterLimit,
            "stroke-dasharray" to strokeDashArray,
            "stroke-dashoffset" to strokeDashOffset,
            "fill-opacity" to fillOpacity,
            "stroke-opacity" to strokeOpacity,
            "opacity" to opacity,
            "fill-rule" to fillRule,
            "color" to color,
            "clip-path" to clipPath,
            "clip" to clip,
            "clip-rule" to clipRule,
            "filter" to filter,
            "mask" to mask,
            "mask-type" to maskType,
            "font-family" to fontFamily,
            "font-size" to fontSize,
            "font-weight" to fontWeight,
            "font-style" to fontStyle,
            "font-stretch" to fontStretch,
            "font-variant" to fontVariant,
            "font-kerning" to fontKerning,
            "text-anchor" to textAnchor,
            "text-decoration" to textDecoration,
            "letter-spacing" to letterSpacing,
            "word-spacing" to wordSpacing,
            "baseline-shift" to baselineShift,
            "mix-blend-mode" to mixBlendMode,
            "isolation" to isolation,
            "overflow" to overflow,
            "display" to display,
            "visibility" to visibility,
            "paint-order" to paintOrder,
            "marker-start" to markerStart,
            "marker-mid" to markerMid,
            "marker-end" to markerEnd,
            "image-rendering" to imageRendering,
            "shape-rendering" to shapeRendering,
            "transform-origin" to transformOrigin,
            "direction" to direction,
            "writing-mode" to writingMode,
            "dominant-baseline" to dominantBaseline,
            "alignment-baseline" to alignmentBaseline,
            "unicode-bidi" to unicodeBidi,
            "vector-effect" to vectorEffect,
            "viewport-fill" to viewportFill,
            "viewport-fill-opacity" to viewportFillOpacity,
            "color-interpolation" to colorInterpolation,
            "color-interpolation-filters" to colorInterpolationLinear,
            "enable-background" to enableBackground,
        )

    /**
     * Writes [value] into [acc] through [row]'s type-erased [StyleProp.writeInto].
     *
     * `writeInto` uses its type parameter contravariantly (a function
     * parameter), so a `StyleProp<*, *>` star-projects it to
     * `(StyleAccumulator, Nothing?) -> Unit` — safe for `null` only. The
     * unchecked cast is required to drive it generically from a
     * `List<StyleProp<*, *>>`; it is sound here because [value] always comes
     * from [valuesByCssName], which was built against the same fields the
     * production row list describes.
     */
    @Suppress("UNCHECKED_CAST")
    fun writeRowValue(
        row: StyleProp<*, *>,
        acc: StyleAccumulator,
        value: Any?,
    ) {
        val write = row.writeInto as (StyleAccumulator, Any?) -> Unit
        write(acc, value)
    }
}
