package com.parsleyj.vektor.core.style.internal.domain

import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ColorInterpolation
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.AlignmentBaseline
import com.parsleyj.vektor.core.style.BaselineShift
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.ClipValue
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.DominantBaseline
import com.parsleyj.vektor.core.style.EnableBackground
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.FontKerning
import com.parsleyj.vektor.core.style.FontStretch
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.FontVariant
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.TextDecoration
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.core.style.UnicodeBidi
import com.parsleyj.vektor.core.style.VectorEffect
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.core.style.WritingMode
import kotlinx.collections.immutable.ImmutableList

/**
 * One per-property descriptor row of the presentation-property table
 * (see [presentationProps] for the full list).
 *
 * A row carries everything the shared cascade/`INITIAL`/`<use>`-fold
 * loops need to treat a `Style` field generically: its CSS name, a
 * get-lens onto the field, whether it inherits, whether it is seeded
 * into [Style.INITIAL], the [resolvedDefault] [ResolvedStyle] falls back
 * to when the field is null (and, for seeded rows, the value written
 * into [Style.INITIAL]), and a [writeInto] that
 * writes a value into a mutable [StyleAccumulator] so those loops
 * allocate O(1) per node instead of chaining `copy()` calls.
 *
 * @param T the field's payload type (the non-null element type; the
 *   `Style` field itself is `T?`).
 * @param D the type of [resolvedDefault]: `T` for rows [ResolvedStyle]
 *   defaults, `Nothing?` for rows it passes through as nullable.
 */
internal class StyleProp<T, out D : T?>(
    /** The CSS property name (e.g. `stroke-width`), authoritative for cross-module linkage. */
    internal val cssName: String,
    /** Whether the property inherits from parent to child in the cascade. */
    internal val inherited: Boolean,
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
     * [com.parsleyj.vektor.core.style.internal.domain.CascadeStyle].
     */
    internal val seededInInitial: Boolean,
    /**
     * The value [ResolvedStyle] supplies when this row's field is null —
     * the single home of every read-time default, including the
     * null-propagation rows not seeded into [Style.INITIAL]. `null` only
     * for rows [ResolvedStyle] passes through as nullable by design.
     */
    internal val resolvedDefault: D,
    /** Reads this row's field off a [Style]. */
    internal val get: (Style) -> T?,
    /** Writes a value for this row's field into a mutable [StyleAccumulator]. */
    internal val writeInto: (StyleAccumulator, T?) -> Unit,
)

internal val fillProp: StyleProp<Paint, Paint> =
    StyleProp(
        cssName = "fill",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FILL,
        get = { it.fill },
        writeInto = { acc, v -> acc.fill = v },
    )

internal val strokeProp: StyleProp<Paint, Paint> =
    StyleProp(
        cssName = "stroke",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE,
        get = { it.stroke },
        writeInto = { acc, v -> acc.stroke = v },
    )

internal val strokeWidthProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "stroke-width",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_WIDTH,
        get = { it.strokeWidth },
        writeInto = { acc, v -> acc.strokeWidth = v },
    )

internal val strokeLineCapProp: StyleProp<StrokeLineCap, StrokeLineCap> =
    StyleProp(
        cssName = "stroke-linecap",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_LINE_CAP,
        get = { it.strokeLineCap },
        writeInto = { acc, v -> acc.strokeLineCap = v },
    )

internal val strokeLineJoinProp: StyleProp<StrokeLineJoin, StrokeLineJoin> =
    StyleProp(
        cssName = "stroke-linejoin",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_LINE_JOIN,
        get = { it.strokeLineJoin },
        writeInto = { acc, v -> acc.strokeLineJoin = v },
    )

internal val strokeMiterLimitProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "stroke-miterlimit",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_MITER_LIMIT,
        get = { it.strokeMiterLimit },
        writeInto = { acc, v -> acc.strokeMiterLimit = v },
    )

internal val strokeDashArrayProp: StyleProp<ImmutableList<Float>, ImmutableList<Float>> =
    StyleProp(
        cssName = "stroke-dasharray",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_DASH_ARRAY,
        get = { it.strokeDashArray },
        writeInto = { acc, v -> acc.strokeDashArray = v },
    )

internal val strokeDashOffsetProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "stroke-dashoffset",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_DASH_OFFSET,
        get = { it.strokeDashOffset },
        writeInto = { acc, v -> acc.strokeDashOffset = v },
    )

internal val fillOpacityProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "fill-opacity",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FILL_OPACITY,
        get = { it.fillOpacity },
        writeInto = { acc, v -> acc.fillOpacity = v },
    )

internal val strokeOpacityProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "stroke-opacity",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_OPACITY,
        get = { it.strokeOpacity },
        writeInto = { acc, v -> acc.strokeOpacity = v },
    )

internal val opacityProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "opacity",
        inherited = false,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.OPACITY,
        get = { it.opacity },
        writeInto = { acc, v -> acc.opacity = v },
    )

internal val fillRuleProp: StyleProp<FillRule, FillRule> =
    StyleProp(
        cssName = "fill-rule",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FILL_RULE,
        get = { it.fillRule },
        writeInto = { acc, v -> acc.fillRule = v },
    )

internal val colorProp: StyleProp<Color, Color.Resolved> =
    StyleProp(
        cssName = "color",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.COLOR,
        get = { it.color },
        writeInto = { acc, v -> acc.color = v },
    )

internal val clipPathProp: StyleProp<ClipPathValue, Nothing?> =
    StyleProp(
        cssName = "clip-path",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.clipPath },
        writeInto = { acc, v -> acc.clipPath = v },
    )

internal val clipProp: StyleProp<ClipValue, Nothing?> =
    StyleProp(
        cssName = "clip",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.clip },
        writeInto = { acc, v -> acc.clip = v },
    )

internal val clipRuleProp: StyleProp<FillRule, FillRule> =
    StyleProp(
        cssName = "clip-rule",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.CLIP_RULE,
        get = { it.clipRule },
        writeInto = { acc, v -> acc.clipRule = v },
    )

internal val filterProp: StyleProp<FilterValue, Nothing?> =
    StyleProp(
        cssName = "filter",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.filter },
        writeInto = { acc, v -> acc.filter = v },
    )

internal val maskProp: StyleProp<MaskValue, Nothing?> =
    StyleProp(
        cssName = "mask",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.mask },
        writeInto = { acc, v -> acc.mask = v },
    )

internal val maskTypeProp: StyleProp<MaskType, MaskType> =
    StyleProp(
        cssName = "mask-type",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.MASK_TYPE,
        get = { it.maskType },
        writeInto = { acc, v -> acc.maskType = v },
    )

internal val fontFamilyProp: StyleProp<String, Nothing?> =
    StyleProp(
        cssName = "font-family",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.fontFamily },
        writeInto = { acc, v -> acc.fontFamily = v },
    )

internal val fontSizeProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "font-size",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FONT_SIZE,
        get = { it.fontSize },
        writeInto = { acc, v -> acc.fontSize = v },
    )

internal val fontWeightProp: StyleProp<Int, Int> =
    StyleProp(
        cssName = "font-weight",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FONT_WEIGHT,
        get = { it.fontWeight },
        writeInto = { acc, v -> acc.fontWeight = v },
    )

internal val fontStyleProp: StyleProp<FontStyle, FontStyle> =
    StyleProp(
        cssName = "font-style",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FONT_STYLE,
        get = { it.fontStyle },
        writeInto = { acc, v -> acc.fontStyle = v },
    )

internal val fontStretchProp: StyleProp<FontStretch, FontStretch> =
    StyleProp(
        cssName = "font-stretch",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.FONT_STRETCH,
        get = { it.fontStretch },
        writeInto = { acc, v -> acc.fontStretch = v },
    )

internal val fontVariantProp: StyleProp<FontVariant, FontVariant> =
    StyleProp(
        cssName = "font-variant",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.FONT_VARIANT,
        get = { it.fontVariant },
        writeInto = { acc, v -> acc.fontVariant = v },
    )

internal val fontKerningProp: StyleProp<FontKerning, FontKerning> =
    StyleProp(
        cssName = "font-kerning",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.FONT_KERNING,
        get = { it.fontKerning },
        writeInto = { acc, v -> acc.fontKerning = v },
    )

internal val textAnchorProp: StyleProp<TextAnchor, TextAnchor> =
    StyleProp(
        cssName = "text-anchor",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.TEXT_ANCHOR,
        get = { it.textAnchor },
        writeInto = { acc, v -> acc.textAnchor = v },
    )

internal val textDecorationProp: StyleProp<TextDecoration, TextDecoration> =
    StyleProp(
        cssName = "text-decoration",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.TEXT_DECORATION,
        get = { it.textDecoration },
        writeInto = { acc, v -> acc.textDecoration = v },
    )

internal val letterSpacingProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "letter-spacing",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.LETTER_SPACING,
        get = { it.letterSpacing },
        writeInto = { acc, v -> acc.letterSpacing = v },
    )

internal val wordSpacingProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "word-spacing",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.WORD_SPACING,
        get = { it.wordSpacing },
        writeInto = { acc, v -> acc.wordSpacing = v },
    )

internal val baselineShiftProp: StyleProp<BaselineShift, BaselineShift> =
    StyleProp(
        cssName = "baseline-shift",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.BASELINE_SHIFT,
        get = { it.baselineShift },
        writeInto = { acc, v -> acc.baselineShift = v },
    )

internal val mixBlendModeProp: StyleProp<BlendMode, BlendMode> =
    StyleProp(
        cssName = "mix-blend-mode",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.MIX_BLEND_MODE,
        get = { it.mixBlendMode },
        writeInto = { acc, v -> acc.mixBlendMode = v },
    )

internal val isolationProp: StyleProp<Isolation, Isolation> =
    StyleProp(
        cssName = "isolation",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.ISOLATION,
        get = { it.isolation },
        writeInto = { acc, v -> acc.isolation = v },
    )

internal val overflowProp: StyleProp<Overflow, Overflow> =
    StyleProp(
        cssName = "overflow",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.OVERFLOW,
        get = { it.overflow },
        writeInto = { acc, v -> acc.overflow = v },
    )

internal val displayProp: StyleProp<Display, Display> =
    StyleProp(
        cssName = "display",
        inherited = false,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.DISPLAY,
        get = { it.display },
        writeInto = { acc, v -> acc.display = v },
    )

internal val visibilityProp: StyleProp<Visibility, Visibility> =
    StyleProp(
        cssName = "visibility",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.VISIBILITY,
        get = { it.visibility },
        writeInto = { acc, v -> acc.visibility = v },
    )

internal val paintOrderProp: StyleProp<ImmutableList<PaintOrderSlot>, ImmutableList<PaintOrderSlot>> =
    StyleProp(
        cssName = "paint-order",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.PAINT_ORDER,
        get = { it.paintOrder },
        writeInto = { acc, v -> acc.paintOrder = v },
    )

internal val markerStartProp: StyleProp<String, Nothing?> =
    StyleProp(
        cssName = "marker-start",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.markerStart },
        writeInto = { acc, v -> acc.markerStart = v },
    )

internal val markerMidProp: StyleProp<String, Nothing?> =
    StyleProp(
        cssName = "marker-mid",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.markerMid },
        writeInto = { acc, v -> acc.markerMid = v },
    )

internal val markerEndProp: StyleProp<String, Nothing?> =
    StyleProp(
        cssName = "marker-end",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.markerEnd },
        writeInto = { acc, v -> acc.markerEnd = v },
    )

internal val imageRenderingProp: StyleProp<ImageRendering, ImageRendering> =
    StyleProp(
        cssName = "image-rendering",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.IMAGE_RENDERING,
        get = { it.imageRendering },
        writeInto = { acc, v -> acc.imageRendering = v },
    )

internal val shapeRenderingProp: StyleProp<ShapeRendering, ShapeRendering> =
    StyleProp(
        cssName = "shape-rendering",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.SHAPE_RENDERING,
        get = { it.shapeRendering },
        writeInto = { acc, v -> acc.shapeRendering = v },
    )

internal val filterColorInterpolationProp: StyleProp<Boolean, Boolean> =
    StyleProp(
        cssName = "color-interpolation-filters",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = true,
        get = { it.colorInterpolationLinear },
        writeInto = { acc, v -> acc.colorInterpolationLinear = v },
    )

internal val transformOriginProp: StyleProp<TransformOrigin, Nothing?> =
    StyleProp(
        cssName = "transform-origin",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.transformOrigin },
        writeInto = { acc, v -> acc.transformOrigin = v },
    )

internal val directionProp: StyleProp<Direction, Direction> =
    StyleProp(
        cssName = "direction",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.DIRECTION,
        get = { it.direction },
        writeInto = { acc, v -> acc.direction = v },
    )

internal val writingModeProp: StyleProp<WritingMode, WritingMode> =
    StyleProp(
        cssName = "writing-mode",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.WRITING_MODE,
        get = { it.writingMode },
        writeInto = { acc, v -> acc.writingMode = v },
    )

internal val dominantBaselineProp: StyleProp<DominantBaseline, DominantBaseline> =
    StyleProp(
        cssName = "dominant-baseline",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.DOMINANT_BASELINE,
        get = { it.dominantBaseline },
        writeInto = { acc, v -> acc.dominantBaseline = v },
    )

internal val alignmentBaselineProp: StyleProp<AlignmentBaseline, AlignmentBaseline> =
    StyleProp(
        cssName = "alignment-baseline",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.ALIGNMENT_BASELINE,
        get = { it.alignmentBaseline },
        writeInto = { acc, v -> acc.alignmentBaseline = v },
    )

internal val unicodeBidiProp: StyleProp<UnicodeBidi, UnicodeBidi> =
    StyleProp(
        cssName = "unicode-bidi",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.UNICODE_BIDI,
        get = { it.unicodeBidi },
        writeInto = { acc, v -> acc.unicodeBidi = v },
    )

internal val vectorEffectProp: StyleProp<VectorEffect, VectorEffect> =
    StyleProp(
        cssName = "vector-effect",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.VECTOR_EFFECT,
        get = { it.vectorEffect },
        writeInto = { acc, v -> acc.vectorEffect = v },
    )

internal val viewportFillProp: StyleProp<Paint, Nothing?> =
    StyleProp(
        cssName = "viewport-fill",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.viewportFill },
        writeInto = { acc, v -> acc.viewportFill = v },
    )

internal val viewportFillOpacityProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "viewport-fill-opacity",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.VIEWPORT_FILL_OPACITY,
        get = { it.viewportFillOpacity },
        writeInto = { acc, v -> acc.viewportFillOpacity = v },
    )

internal val colorInterpolationProp: StyleProp<ColorInterpolation, ColorInterpolation> =
    StyleProp(
        cssName = "color-interpolation",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.COLOR_INTERPOLATION,
        get = { it.colorInterpolation },
        writeInto = { acc, v -> acc.colorInterpolation = v },
    )

internal val enableBackgroundProp: StyleProp<EnableBackground, EnableBackground> =
    StyleProp(
        cssName = "enable-background",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.ENABLE_BACKGROUND,
        get = { it.enableBackground },
        writeInto = { acc, v -> acc.enableBackground = v },
    )

/**
 * The presentation-property table: one [StyleProp] row per [Style]
 * constructor parameter, ordered to match that constructor.
 *
 * Five rows (`fill`, `stroke`, `opacity`, `color`, `viewport-fill`) carry
 * accurate metadata (css name / inherited / seededInInitial / resolvedDefault /
 * get-lens / writeInto) like every other row, but the cascade merge and
 * the `<use>` fold treat them as explicit specials rather than folding
 * them through the generic loop — see [com.parsleyj.vektor.core.style.internal.domain.CascadeStyle] and
 * `ExpandUses.foldUseLayer` for the bespoke rules (a `currentColor` keyword
 * kept in `fill`/`stroke` and settled in the own-only `viewport-fill`,
 * opacity concretization/multiplication, context-paint
 * fallback).
 */
internal val presentationProps: List<StyleProp<*, *>> =
    listOf(
        fillProp,
        strokeProp,
        strokeWidthProp,
        strokeLineCapProp,
        strokeLineJoinProp,
        strokeMiterLimitProp,
        strokeDashArrayProp,
        strokeDashOffsetProp,
        fillOpacityProp,
        strokeOpacityProp,
        opacityProp,
        fillRuleProp,
        colorProp,
        clipPathProp,
        clipProp,
        clipRuleProp,
        filterProp,
        maskProp,
        maskTypeProp,
        fontFamilyProp,
        fontSizeProp,
        fontWeightProp,
        fontStyleProp,
        fontStretchProp,
        fontVariantProp,
        fontKerningProp,
        textAnchorProp,
        textDecorationProp,
        letterSpacingProp,
        wordSpacingProp,
        baselineShiftProp,
        mixBlendModeProp,
        isolationProp,
        overflowProp,
        displayProp,
        visibilityProp,
        paintOrderProp,
        markerStartProp,
        markerMidProp,
        markerEndProp,
        imageRenderingProp,
        shapeRenderingProp,
        transformOriginProp,
        directionProp,
        writingModeProp,
        dominantBaselineProp,
        alignmentBaselineProp,
        unicodeBidiProp,
        vectorEffectProp,
        viewportFillProp,
        viewportFillOpacityProp,
        colorInterpolationProp,
        filterColorInterpolationProp,
        enableBackgroundProp,
    )

/**
 * A mutable builder with one `var` per [Style] field and a single
 * [toStyle] that materialises them into one `Style(...)`.
 *
 * This is the O(1)-allocation vehicle for the table-driven cascade merge
 * and the `<use>` fold: each loop mutates one accumulator and calls
 * [toStyle] once, instead of chaining a `copy()` call per field. It is a class
 * (not a local function) so its per-iteration mutable state lives on an
 * instance, per the no-local-functions house rule.
 *
 * NOTE: `internal` (not `private`) because [StyleProp.writeInto] names
 * this type in its signature and [StyleProp] is `internal` — a
 * file-private type could not appear in an internal declaration's
 * signature.
 */
internal class StyleAccumulator {
    internal var fill: Paint? = null
    internal var stroke: Paint? = null
    internal var strokeWidth: Float? = null
    internal var strokeLineCap: StrokeLineCap? = null
    internal var strokeLineJoin: StrokeLineJoin? = null
    internal var strokeMiterLimit: Float? = null
    internal var strokeDashArray: ImmutableList<Float>? = null
    internal var strokeDashOffset: Float? = null
    internal var fillOpacity: Float? = null
    internal var strokeOpacity: Float? = null
    internal var opacity: Float? = null
    internal var fillRule: FillRule? = null
    internal var color: Color? = null
    internal var clipPath: ClipPathValue? = null
    internal var clip: ClipValue? = null
    internal var clipRule: FillRule? = null
    internal var filter: FilterValue? = null
    internal var mask: MaskValue? = null
    internal var maskType: MaskType? = null
    internal var fontFamily: String? = null
    internal var fontSize: Float? = null
    internal var fontWeight: Int? = null
    internal var fontStyle: FontStyle? = null
    internal var fontStretch: FontStretch? = null
    internal var fontVariant: FontVariant? = null
    internal var fontKerning: FontKerning? = null
    internal var textAnchor: TextAnchor? = null
    internal var textDecoration: TextDecoration? = null
    internal var letterSpacing: Float? = null
    internal var wordSpacing: Float? = null
    internal var baselineShift: BaselineShift? = null
    internal var mixBlendMode: BlendMode? = null
    internal var isolation: Isolation? = null
    internal var overflow: Overflow? = null
    internal var display: Display? = null
    internal var visibility: Visibility? = null
    internal var paintOrder: ImmutableList<PaintOrderSlot>? = null
    internal var markerStart: String? = null
    internal var markerMid: String? = null
    internal var markerEnd: String? = null
    internal var imageRendering: ImageRendering? = null
    internal var shapeRendering: ShapeRendering? = null
    internal var transformOrigin: TransformOrigin? = null
    internal var direction: Direction? = null
    internal var writingMode: WritingMode? = null
    internal var dominantBaseline: DominantBaseline? = null
    internal var alignmentBaseline: AlignmentBaseline? = null
    internal var unicodeBidi: UnicodeBidi? = null
    internal var vectorEffect: VectorEffect? = null
    internal var viewportFill: Paint? = null
    internal var viewportFillOpacity: Float? = null
    internal var colorInterpolation: ColorInterpolation? = null
    internal var colorInterpolationLinear: Boolean? = null
    internal var enableBackground: EnableBackground? = null

    /** Materialises the accumulated fields into a single [Style]. */
    internal fun toStyle(): Style =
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
}
