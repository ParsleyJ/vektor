package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import kotlinx.collections.immutable.ImmutableList

/**
 * One per-property descriptor row of the presentation-property table
 * (`Style` has 51 fields; see [presentationProps]).
 *
 * A row carries everything the shared cascade/`INITIAL`/`<use>`-fold
 * loops need to treat a `Style` field generically: its CSS name, a
 * get-lens onto the field, whether it inherits, its SVG initial value,
 * whether it is seeded into [Style.INITIAL], and a [writeInto] that
 * writes a value into a mutable [StyleAccumulator] so those loops
 * allocate O(1) per node instead of chaining `copy()` calls.
 *
 * @param T the field's payload type (the non-null element type; the
 *   `Style` field itself is `T?`).
 */
internal class StyleProp<T>(
    /** The CSS property name (e.g. `stroke-width`), authoritative for cross-module linkage. */
    val cssName: String,
    /** Whether the property inherits from parent to child in the cascade. */
    val inherited: Boolean,
    /**
     * Whether this row is seeded into [Style.INITIAL].
     *
     * Encodes ADR-0008's rule: list-valued and null-propagation-valued
     * properties are deliberately NOT seeded into [Style.INITIAL], to
     * preserve copy-on-write node identity — seeding them would force
     * every unset node to rebuild a fresh `Style` (and a fresh list),
     * breaking the `assertSame` identity invariant the cascade relies on.
     * The resolved boundary ([ResolvedStyle]) supplies the effective
     * default for such rows instead.
     *
     * See `docs/adr/0008-*.md` and the identity-preservation note in
     * [CascadeStyle].
     */
    val seededInInitial: Boolean,
    /**
     * The SVG initial value (from [SvgInitialValues]); `null` for the
     * null-is-initial fields (`clipPath`, `clip`, `filter`, `mask`,
     * `maskType`, `fontFamily`, `transformOrigin`, `viewportFill`), whose
     * "initial" has no non-null encoding.
     */
    val initial: T?,
    /** Reads this row's field off a [Style]. */
    val get: (Style) -> T?,
    /** Writes a value for this row's field into a mutable [StyleAccumulator]. */
    val writeInto: (StyleAccumulator, T?) -> Unit,
)

/**
 * The presentation-property table: one [StyleProp] row per [Style]
 * constructor parameter, ordered to match that constructor.
 *
 * Five rows (`fill`, `stroke`, `opacity`, `color`, `viewport-fill`) carry
 * accurate metadata (css name / inherited / seededInInitial / initial /
 * get-lens / writeInto) like every other row, but the cascade merge and
 * the `<use>` fold treat them as explicit specials rather than folding
 * them through the generic loop — see [CascadeStyle] and
 * `ExpandUses.foldUseLayer` for the bespoke rules (currentColor
 * rewriting, opacity concretization/multiplication, context-paint
 * fallback).
 */
internal val presentationProps: List<StyleProp<*>> =
    listOf(
        StyleProp(
            cssName = "fill",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.FILL,
            get = { it.fill },
            writeInto = { acc, v -> acc.fill = v },
        ),
        StyleProp(
            cssName = "stroke",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.STROKE,
            get = { it.stroke },
            writeInto = { acc, v -> acc.stroke = v },
        ),
        StyleProp(
            cssName = "stroke-width",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.STROKE_WIDTH,
            get = { it.strokeWidth },
            writeInto = { acc, v -> acc.strokeWidth = v },
        ),
        StyleProp(
            cssName = "stroke-linecap",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.STROKE_LINE_CAP,
            get = { it.strokeLineCap },
            writeInto = { acc, v -> acc.strokeLineCap = v },
        ),
        StyleProp(
            cssName = "stroke-linejoin",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.STROKE_LINE_JOIN,
            get = { it.strokeLineJoin },
            writeInto = { acc, v -> acc.strokeLineJoin = v },
        ),
        StyleProp(
            cssName = "stroke-miterlimit",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.STROKE_MITER_LIMIT,
            get = { it.strokeMiterLimit },
            writeInto = { acc, v -> acc.strokeMiterLimit = v },
        ),
        StyleProp(
            cssName = "stroke-dasharray",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.STROKE_DASH_ARRAY,
            get = { it.strokeDashArray },
            writeInto = { acc, v -> acc.strokeDashArray = v },
        ),
        StyleProp(
            cssName = "stroke-dashoffset",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.STROKE_DASH_OFFSET,
            get = { it.strokeDashOffset },
            writeInto = { acc, v -> acc.strokeDashOffset = v },
        ),
        StyleProp(
            cssName = "fill-opacity",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.FILL_OPACITY,
            get = { it.fillOpacity },
            writeInto = { acc, v -> acc.fillOpacity = v },
        ),
        StyleProp(
            cssName = "stroke-opacity",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.STROKE_OPACITY,
            get = { it.strokeOpacity },
            writeInto = { acc, v -> acc.strokeOpacity = v },
        ),
        StyleProp(
            cssName = "opacity",
            inherited = false,
            seededInInitial = true,
            initial = SvgInitialValues.OPACITY,
            get = { it.opacity },
            writeInto = { acc, v -> acc.opacity = v },
        ),
        StyleProp(
            cssName = "fill-rule",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.FILL_RULE,
            get = { it.fillRule },
            writeInto = { acc, v -> acc.fillRule = v },
        ),
        StyleProp(
            cssName = "color",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.COLOR,
            get = { it.color },
            writeInto = { acc, v -> acc.color = v },
        ),
        StyleProp(
            cssName = "clip-path",
            inherited = false,
            seededInInitial = false,
            initial = null,
            get = { it.clipPath },
            writeInto = { acc, v -> acc.clipPath = v },
        ),
        StyleProp(
            cssName = "clip",
            inherited = false,
            seededInInitial = false,
            initial = null,
            get = { it.clip },
            writeInto = { acc, v -> acc.clip = v },
        ),
        StyleProp(
            cssName = "clip-rule",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.CLIP_RULE,
            get = { it.clipRule },
            writeInto = { acc, v -> acc.clipRule = v },
        ),
        StyleProp(
            cssName = "filter",
            inherited = false,
            seededInInitial = false,
            initial = null,
            get = { it.filter },
            writeInto = { acc, v -> acc.filter = v },
        ),
        StyleProp(
            cssName = "mask",
            inherited = false,
            seededInInitial = false,
            initial = null,
            get = { it.mask },
            writeInto = { acc, v -> acc.mask = v },
        ),
        StyleProp(
            cssName = "mask-type",
            inherited = false,
            seededInInitial = false,
            initial = null,
            get = { it.maskType },
            writeInto = { acc, v -> acc.maskType = v },
        ),
        StyleProp(
            cssName = "font-family",
            inherited = true,
            seededInInitial = false,
            initial = null,
            get = { it.fontFamily },
            writeInto = { acc, v -> acc.fontFamily = v },
        ),
        StyleProp(
            cssName = "font-size",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.FONT_SIZE,
            get = { it.fontSize },
            writeInto = { acc, v -> acc.fontSize = v },
        ),
        StyleProp(
            cssName = "font-weight",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.FONT_WEIGHT,
            get = { it.fontWeight },
            writeInto = { acc, v -> acc.fontWeight = v },
        ),
        StyleProp(
            cssName = "font-style",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.FONT_STYLE,
            get = { it.fontStyle },
            writeInto = { acc, v -> acc.fontStyle = v },
        ),
        StyleProp(
            cssName = "font-stretch",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.FONT_STRETCH,
            get = { it.fontStretch },
            writeInto = { acc, v -> acc.fontStretch = v },
        ),
        StyleProp(
            cssName = "font-variant",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.FONT_VARIANT,
            get = { it.fontVariant },
            writeInto = { acc, v -> acc.fontVariant = v },
        ),
        StyleProp(
            cssName = "font-kerning",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.FONT_KERNING,
            get = { it.fontKerning },
            writeInto = { acc, v -> acc.fontKerning = v },
        ),
        StyleProp(
            cssName = "text-anchor",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.TEXT_ANCHOR,
            get = { it.textAnchor },
            writeInto = { acc, v -> acc.textAnchor = v },
        ),
        StyleProp(
            cssName = "text-decoration",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.TEXT_DECORATION,
            get = { it.textDecoration },
            writeInto = { acc, v -> acc.textDecoration = v },
        ),
        StyleProp(
            cssName = "letter-spacing",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.LETTER_SPACING,
            get = { it.letterSpacing },
            writeInto = { acc, v -> acc.letterSpacing = v },
        ),
        StyleProp(
            cssName = "word-spacing",
            inherited = true,
            seededInInitial = true,
            initial = SvgInitialValues.WORD_SPACING,
            get = { it.wordSpacing },
            writeInto = { acc, v -> acc.wordSpacing = v },
        ),
        StyleProp(
            cssName = "baseline-shift",
            inherited = false,
            seededInInitial = false,
            initial = SvgInitialValues.BASELINE_SHIFT,
            get = { it.baselineShift },
            writeInto = { acc, v -> acc.baselineShift = v },
        ),
        StyleProp(
            cssName = "mix-blend-mode",
            inherited = false,
            seededInInitial = false,
            initial = SvgInitialValues.MIX_BLEND_MODE,
            get = { it.mixBlendMode },
            writeInto = { acc, v -> acc.mixBlendMode = v },
        ),
        StyleProp(
            cssName = "isolation",
            inherited = false,
            seededInInitial = false,
            initial = SvgInitialValues.ISOLATION,
            get = { it.isolation },
            writeInto = { acc, v -> acc.isolation = v },
        ),
        StyleProp(
            cssName = "overflow",
            inherited = false,
            seededInInitial = false,
            initial = SvgInitialValues.OVERFLOW,
            get = { it.overflow },
            writeInto = { acc, v -> acc.overflow = v },
        ),
        StyleProp(
            cssName = "display",
            inherited = false,
            seededInInitial = true,
            initial = SvgInitialValues.DISPLAY,
            get = { it.display },
            writeInto = { acc, v -> acc.display = v },
        ),
        StyleProp(
            cssName = "visibility",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.VISIBILITY,
            get = { it.visibility },
            writeInto = { acc, v -> acc.visibility = v },
        ),
        StyleProp(
            cssName = "paint-order",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.PAINT_ORDER,
            get = { it.paintOrder },
            writeInto = { acc, v -> acc.paintOrder = v },
        ),
        StyleProp(
            cssName = "marker-start",
            inherited = true,
            seededInInitial = false,
            initial = null,
            get = { it.markerStart },
            writeInto = { acc, v -> acc.markerStart = v },
        ),
        StyleProp(
            cssName = "marker-mid",
            inherited = true,
            seededInInitial = false,
            initial = null,
            get = { it.markerMid },
            writeInto = { acc, v -> acc.markerMid = v },
        ),
        StyleProp(
            cssName = "marker-end",
            inherited = true,
            seededInInitial = false,
            initial = null,
            get = { it.markerEnd },
            writeInto = { acc, v -> acc.markerEnd = v },
        ),
        StyleProp(
            cssName = "image-rendering",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.IMAGE_RENDERING,
            get = { it.imageRendering },
            writeInto = { acc, v -> acc.imageRendering = v },
        ),
        StyleProp(
            cssName = "shape-rendering",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.SHAPE_RENDERING,
            get = { it.shapeRendering },
            writeInto = { acc, v -> acc.shapeRendering = v },
        ),
        StyleProp(
            cssName = "transform-origin",
            inherited = false,
            seededInInitial = false,
            initial = null,
            get = { it.transformOrigin },
            writeInto = { acc, v -> acc.transformOrigin = v },
        ),
        StyleProp(
            cssName = "direction",
            inherited = true,
            seededInInitial = false,
            initial = SvgInitialValues.DIRECTION,
            get = { it.direction },
            writeInto = { acc, v -> acc.direction = v },
        ),
        StyleProp(
            cssName = "writing-mode",
            inherited = true,
            seededInInitial = false,
            initial = null,
            get = { it.writingMode },
            writeInto = { acc, v -> acc.writingMode = v },
        ),
        StyleProp(
            cssName = "dominant-baseline",
            inherited = true,
            seededInInitial = false,
            initial = null,
            get = { it.dominantBaseline },
            writeInto = { acc, v -> acc.dominantBaseline = v },
        ),
        StyleProp(
            cssName = "alignment-baseline",
            inherited = false,
            seededInInitial = false,
            initial = null,
            get = { it.alignmentBaseline },
            writeInto = { acc, v -> acc.alignmentBaseline = v },
        ),
        StyleProp(
            cssName = "unicode-bidi",
            inherited = false,
            seededInInitial = false,
            initial = SvgInitialValues.UNICODE_BIDI,
            get = { it.unicodeBidi },
            writeInto = { acc, v -> acc.unicodeBidi = v },
        ),
        StyleProp(
            cssName = "vector-effect",
            inherited = false,
            seededInInitial = false,
            initial = SvgInitialValues.VECTOR_EFFECT,
            get = { it.vectorEffect },
            writeInto = { acc, v -> acc.vectorEffect = v },
        ),
        StyleProp(
            cssName = "viewport-fill",
            inherited = false,
            seededInInitial = false,
            initial = null,
            get = { it.viewportFill },
            writeInto = { acc, v -> acc.viewportFill = v },
        ),
        StyleProp(
            cssName = "viewport-fill-opacity",
            inherited = false,
            seededInInitial = false,
            initial = SvgInitialValues.VIEWPORT_FILL_OPACITY,
            get = { it.viewportFillOpacity },
            writeInto = { acc, v -> acc.viewportFillOpacity = v },
        ),
    )

/**
 * A mutable builder with one `var` per [Style] field and a single
 * [toStyle] that materialises them into one `Style(...)`.
 *
 * This is the O(1)-allocation vehicle for the table-driven cascade merge
 * and the `<use>` fold: each loop mutates one accumulator and calls
 * [toStyle] once, instead of chaining 51 `copy()` calls. It is a class
 * (not a local function) so its per-iteration mutable state lives on an
 * instance, per the no-local-functions house rule.
 *
 * NOTE: `internal` (not `private`) because [StyleProp.writeInto] names
 * this type in its signature and [StyleProp] is `internal` — a
 * file-private type could not appear in an internal declaration's
 * signature.
 */
internal class StyleAccumulator {
    var fill: Paint? = null
    var stroke: Paint? = null
    var strokeWidth: Float? = null
    var strokeLineCap: StrokeLineCap? = null
    var strokeLineJoin: StrokeLineJoin? = null
    var strokeMiterLimit: Float? = null
    var strokeDashArray: ImmutableList<Float>? = null
    var strokeDashOffset: Float? = null
    var fillOpacity: Float? = null
    var strokeOpacity: Float? = null
    var opacity: Float? = null
    var fillRule: FillRule? = null
    var color: Color? = null
    var clipPath: ClipPathValue? = null
    var clip: ClipValue? = null
    var clipRule: FillRule? = null
    var filter: FilterValue? = null
    var mask: MaskValue? = null
    var maskType: MaskType? = null
    var fontFamily: String? = null
    var fontSize: Float? = null
    var fontWeight: Int? = null
    var fontStyle: FontStyle? = null
    var fontStretch: FontStretch? = null
    var fontVariant: FontVariant? = null
    var fontKerning: FontKerning? = null
    var textAnchor: TextAnchor? = null
    var textDecoration: TextDecoration? = null
    var letterSpacing: Float? = null
    var wordSpacing: Float? = null
    var baselineShift: BaselineShift? = null
    var mixBlendMode: BlendMode? = null
    var isolation: Isolation? = null
    var overflow: Overflow? = null
    var display: Display? = null
    var visibility: Visibility? = null
    var paintOrder: ImmutableList<PaintOrderSlot>? = null
    var markerStart: String? = null
    var markerMid: String? = null
    var markerEnd: String? = null
    var imageRendering: ImageRendering? = null
    var shapeRendering: ShapeRendering? = null
    var transformOrigin: TransformOrigin? = null
    var direction: Direction? = null
    var writingMode: WritingMode? = null
    var dominantBaseline: DominantBaseline? = null
    var alignmentBaseline: AlignmentBaseline? = null
    var unicodeBidi: UnicodeBidi? = null
    var vectorEffect: VectorEffect? = null
    var viewportFill: Paint? = null
    var viewportFillOpacity: Float? = null

    /** Materialises the accumulated fields into a single [Style]. */
    fun toStyle(): Style =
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
        )
}

/**
 * The set of CSS property names covered by the presentation-property
 * table ([presentationProps]).
 *
 * Exposed publicly so the cross-module parser-linkage test (in
 * `vektor-parser`) can assert the core table and the parser's
 * `styleHandlers` cover the same CSS names. This is the only new public
 * member the descriptor-table work adds to `vektor-core`.
 */
public val Style.Companion.presentationPropertyNames: Set<String>
    get() = presentationProps.map { it.cssName }.toSet()
