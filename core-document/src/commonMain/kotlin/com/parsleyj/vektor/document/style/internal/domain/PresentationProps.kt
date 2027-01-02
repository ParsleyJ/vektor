package com.parsleyj.vektor.document.style.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.BlendMode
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
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.ResolvedStyle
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
@InternalVektorApi
public class StyleProp<T, out D : T?>(
    /** The CSS property name (e.g. `stroke-width`), authoritative for cross-module linkage. */
    @InternalVektorApi
    public val cssName: String,
    /** Whether the property inherits from parent to child in the cascade. */
    @InternalVektorApi
    public val inherited: Boolean,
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
     * [com.parsleyj.vektor.document.style.internal.domain.CascadeStyle].
     */
    @InternalVektorApi
    public val seededInInitial: Boolean,
    /**
     * The value [ResolvedStyle] supplies when this row's field is null —
     * the single home of every read-time default, including the
     * null-propagation rows not seeded into [Style.INITIAL]. `null` only
     * for rows [ResolvedStyle] passes through as nullable by design.
     */
    @InternalVektorApi
    public val resolvedDefault: D,
    /** Reads this row's field off a [Style]. */
    @InternalVektorApi
    public val get: (Style) -> T?,
    /** Writes a value for this row's field into a mutable [StyleAccumulator]. */
    @InternalVektorApi
    public val writeInto: (StyleAccumulator, T?) -> Unit,
)

@InternalVektorApi
public val fillProp: StyleProp<Paint, Paint> =
    StyleProp(
        cssName = "fill",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FILL,
        get = { it.fill },
        writeInto = { acc, v -> acc.fill = v },
    )

@InternalVektorApi
public val strokeProp: StyleProp<Paint, Paint> =
    StyleProp(
        cssName = "stroke",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE,
        get = { it.stroke },
        writeInto = { acc, v -> acc.stroke = v },
    )

@InternalVektorApi
public val strokeWidthProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "stroke-width",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_WIDTH,
        get = { it.strokeWidth },
        writeInto = { acc, v -> acc.strokeWidth = v },
    )

@InternalVektorApi
public val strokeLineCapProp: StyleProp<StrokeLineCap, StrokeLineCap> =
    StyleProp(
        cssName = "stroke-linecap",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_LINE_CAP,
        get = { it.strokeLineCap },
        writeInto = { acc, v -> acc.strokeLineCap = v },
    )

@InternalVektorApi
public val strokeLineJoinProp: StyleProp<StrokeLineJoin, StrokeLineJoin> =
    StyleProp(
        cssName = "stroke-linejoin",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_LINE_JOIN,
        get = { it.strokeLineJoin },
        writeInto = { acc, v -> acc.strokeLineJoin = v },
    )

@InternalVektorApi
public val strokeMiterLimitProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "stroke-miterlimit",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_MITER_LIMIT,
        get = { it.strokeMiterLimit },
        writeInto = { acc, v -> acc.strokeMiterLimit = v },
    )

@InternalVektorApi
public val strokeDashArrayProp: StyleProp<ImmutableList<Float>, ImmutableList<Float>> =
    StyleProp(
        cssName = "stroke-dasharray",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_DASH_ARRAY,
        get = { it.strokeDashArray },
        writeInto = { acc, v -> acc.strokeDashArray = v },
    )

@InternalVektorApi
public val strokeDashOffsetProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "stroke-dashoffset",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_DASH_OFFSET,
        get = { it.strokeDashOffset },
        writeInto = { acc, v -> acc.strokeDashOffset = v },
    )

@InternalVektorApi
public val fillOpacityProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "fill-opacity",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FILL_OPACITY,
        get = { it.fillOpacity },
        writeInto = { acc, v -> acc.fillOpacity = v },
    )

@InternalVektorApi
public val strokeOpacityProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "stroke-opacity",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.STROKE_OPACITY,
        get = { it.strokeOpacity },
        writeInto = { acc, v -> acc.strokeOpacity = v },
    )

@InternalVektorApi
public val opacityProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "opacity",
        inherited = false,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.OPACITY,
        get = { it.opacity },
        writeInto = { acc, v -> acc.opacity = v },
    )

@InternalVektorApi
public val fillRuleProp: StyleProp<FillRule, FillRule> =
    StyleProp(
        cssName = "fill-rule",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FILL_RULE,
        get = { it.fillRule },
        writeInto = { acc, v -> acc.fillRule = v },
    )

@InternalVektorApi
public val colorProp: StyleProp<Color, Color.Resolved> =
    StyleProp(
        cssName = "color",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.COLOR,
        get = { it.color },
        writeInto = { acc, v -> acc.color = v },
    )

@InternalVektorApi
public val clipPathProp: StyleProp<ClipPathValue, Nothing?> =
    StyleProp(
        cssName = "clip-path",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.clipPath },
        writeInto = { acc, v -> acc.clipPath = v },
    )

@InternalVektorApi
public val clipProp: StyleProp<ClipValue, Nothing?> =
    StyleProp(
        cssName = "clip",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.clip },
        writeInto = { acc, v -> acc.clip = v },
    )

@InternalVektorApi
public val clipRuleProp: StyleProp<FillRule, FillRule> =
    StyleProp(
        cssName = "clip-rule",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.CLIP_RULE,
        get = { it.clipRule },
        writeInto = { acc, v -> acc.clipRule = v },
    )

@InternalVektorApi
public val filterProp: StyleProp<FilterValue, Nothing?> =
    StyleProp(
        cssName = "filter",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.filter },
        writeInto = { acc, v -> acc.filter = v },
    )

@InternalVektorApi
public val maskProp: StyleProp<MaskValue, Nothing?> =
    StyleProp(
        cssName = "mask",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.mask },
        writeInto = { acc, v -> acc.mask = v },
    )

@InternalVektorApi
public val maskTypeProp: StyleProp<MaskType, MaskType> =
    StyleProp(
        cssName = "mask-type",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.MASK_TYPE,
        get = { it.maskType },
        writeInto = { acc, v -> acc.maskType = v },
    )

@InternalVektorApi
public val fontFamilyProp: StyleProp<String, Nothing?> =
    StyleProp(
        cssName = "font-family",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.fontFamily },
        writeInto = { acc, v -> acc.fontFamily = v },
    )

@InternalVektorApi
public val fontSizeProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "font-size",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FONT_SIZE,
        get = { it.fontSize },
        writeInto = { acc, v -> acc.fontSize = v },
    )

@InternalVektorApi
public val fontWeightProp: StyleProp<Int, Int> =
    StyleProp(
        cssName = "font-weight",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FONT_WEIGHT,
        get = { it.fontWeight },
        writeInto = { acc, v -> acc.fontWeight = v },
    )

@InternalVektorApi
public val fontStyleProp: StyleProp<FontStyle, FontStyle> =
    StyleProp(
        cssName = "font-style",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.FONT_STYLE,
        get = { it.fontStyle },
        writeInto = { acc, v -> acc.fontStyle = v },
    )

@InternalVektorApi
public val fontStretchProp: StyleProp<FontStretch, FontStretch> =
    StyleProp(
        cssName = "font-stretch",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.FONT_STRETCH,
        get = { it.fontStretch },
        writeInto = { acc, v -> acc.fontStretch = v },
    )

@InternalVektorApi
public val fontVariantProp: StyleProp<FontVariant, FontVariant> =
    StyleProp(
        cssName = "font-variant",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.FONT_VARIANT,
        get = { it.fontVariant },
        writeInto = { acc, v -> acc.fontVariant = v },
    )

@InternalVektorApi
public val fontKerningProp: StyleProp<FontKerning, FontKerning> =
    StyleProp(
        cssName = "font-kerning",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.FONT_KERNING,
        get = { it.fontKerning },
        writeInto = { acc, v -> acc.fontKerning = v },
    )

@InternalVektorApi
public val textAnchorProp: StyleProp<TextAnchor, TextAnchor> =
    StyleProp(
        cssName = "text-anchor",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.TEXT_ANCHOR,
        get = { it.textAnchor },
        writeInto = { acc, v -> acc.textAnchor = v },
    )

@InternalVektorApi
public val textDecorationProp: StyleProp<TextDecoration, TextDecoration> =
    StyleProp(
        cssName = "text-decoration",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.TEXT_DECORATION,
        get = { it.textDecoration },
        writeInto = { acc, v -> acc.textDecoration = v },
    )

@InternalVektorApi
public val letterSpacingProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "letter-spacing",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.LETTER_SPACING,
        get = { it.letterSpacing },
        writeInto = { acc, v -> acc.letterSpacing = v },
    )

@InternalVektorApi
public val wordSpacingProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "word-spacing",
        inherited = true,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.WORD_SPACING,
        get = { it.wordSpacing },
        writeInto = { acc, v -> acc.wordSpacing = v },
    )

@InternalVektorApi
public val baselineShiftProp: StyleProp<BaselineShift, BaselineShift> =
    StyleProp(
        cssName = "baseline-shift",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.BASELINE_SHIFT,
        get = { it.baselineShift },
        writeInto = { acc, v -> acc.baselineShift = v },
    )

@InternalVektorApi
public val mixBlendModeProp: StyleProp<BlendMode, BlendMode> =
    StyleProp(
        cssName = "mix-blend-mode",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.MIX_BLEND_MODE,
        get = { it.mixBlendMode },
        writeInto = { acc, v -> acc.mixBlendMode = v },
    )

@InternalVektorApi
public val isolationProp: StyleProp<Isolation, Isolation> =
    StyleProp(
        cssName = "isolation",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.ISOLATION,
        get = { it.isolation },
        writeInto = { acc, v -> acc.isolation = v },
    )

@InternalVektorApi
public val overflowProp: StyleProp<Overflow, Overflow> =
    StyleProp(
        cssName = "overflow",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.OVERFLOW,
        get = { it.overflow },
        writeInto = { acc, v -> acc.overflow = v },
    )

@InternalVektorApi
public val displayProp: StyleProp<Display, Display> =
    StyleProp(
        cssName = "display",
        inherited = false,
        seededInInitial = true,
        resolvedDefault = SvgInitialValues.DISPLAY,
        get = { it.display },
        writeInto = { acc, v -> acc.display = v },
    )

@InternalVektorApi
public val visibilityProp: StyleProp<Visibility, Visibility> =
    StyleProp(
        cssName = "visibility",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.VISIBILITY,
        get = { it.visibility },
        writeInto = { acc, v -> acc.visibility = v },
    )

@InternalVektorApi
public val paintOrderProp: StyleProp<ImmutableList<PaintOrderSlot>, ImmutableList<PaintOrderSlot>> =
    StyleProp(
        cssName = "paint-order",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.PAINT_ORDER,
        get = { it.paintOrder },
        writeInto = { acc, v -> acc.paintOrder = v },
    )

@InternalVektorApi
public val markerStartProp: StyleProp<String, Nothing?> =
    StyleProp(
        cssName = "marker-start",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.markerStart },
        writeInto = { acc, v -> acc.markerStart = v },
    )

@InternalVektorApi
public val markerMidProp: StyleProp<String, Nothing?> =
    StyleProp(
        cssName = "marker-mid",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.markerMid },
        writeInto = { acc, v -> acc.markerMid = v },
    )

@InternalVektorApi
public val markerEndProp: StyleProp<String, Nothing?> =
    StyleProp(
        cssName = "marker-end",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.markerEnd },
        writeInto = { acc, v -> acc.markerEnd = v },
    )

@InternalVektorApi
public val imageRenderingProp: StyleProp<ImageRendering, ImageRendering> =
    StyleProp(
        cssName = "image-rendering",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.IMAGE_RENDERING,
        get = { it.imageRendering },
        writeInto = { acc, v -> acc.imageRendering = v },
    )

@InternalVektorApi
public val shapeRenderingProp: StyleProp<ShapeRendering, ShapeRendering> =
    StyleProp(
        cssName = "shape-rendering",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.SHAPE_RENDERING,
        get = { it.shapeRendering },
        writeInto = { acc, v -> acc.shapeRendering = v },
    )

@InternalVektorApi
public val filterColorInterpolationProp: StyleProp<Boolean, Boolean> =
    StyleProp(
        cssName = "color-interpolation-filters",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = true,
        get = { it.colorInterpolationLinear },
        writeInto = { acc, v -> acc.colorInterpolationLinear = v },
    )

@InternalVektorApi
public val transformOriginProp: StyleProp<TransformOrigin, Nothing?> =
    StyleProp(
        cssName = "transform-origin",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.transformOrigin },
        writeInto = { acc, v -> acc.transformOrigin = v },
    )

@InternalVektorApi
public val directionProp: StyleProp<Direction, Direction> =
    StyleProp(
        cssName = "direction",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.DIRECTION,
        get = { it.direction },
        writeInto = { acc, v -> acc.direction = v },
    )

@InternalVektorApi
public val writingModeProp: StyleProp<WritingMode, WritingMode> =
    StyleProp(
        cssName = "writing-mode",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.WRITING_MODE,
        get = { it.writingMode },
        writeInto = { acc, v -> acc.writingMode = v },
    )

@InternalVektorApi
public val dominantBaselineProp: StyleProp<DominantBaseline, DominantBaseline> =
    StyleProp(
        cssName = "dominant-baseline",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.DOMINANT_BASELINE,
        get = { it.dominantBaseline },
        writeInto = { acc, v -> acc.dominantBaseline = v },
    )

@InternalVektorApi
public val alignmentBaselineProp: StyleProp<AlignmentBaseline, AlignmentBaseline> =
    StyleProp(
        cssName = "alignment-baseline",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.ALIGNMENT_BASELINE,
        get = { it.alignmentBaseline },
        writeInto = { acc, v -> acc.alignmentBaseline = v },
    )

@InternalVektorApi
public val unicodeBidiProp: StyleProp<UnicodeBidi, UnicodeBidi> =
    StyleProp(
        cssName = "unicode-bidi",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.UNICODE_BIDI,
        get = { it.unicodeBidi },
        writeInto = { acc, v -> acc.unicodeBidi = v },
    )

@InternalVektorApi
public val vectorEffectProp: StyleProp<VectorEffect, VectorEffect> =
    StyleProp(
        cssName = "vector-effect",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.VECTOR_EFFECT,
        get = { it.vectorEffect },
        writeInto = { acc, v -> acc.vectorEffect = v },
    )

@InternalVektorApi
public val viewportFillProp: StyleProp<Paint, Nothing?> =
    StyleProp(
        cssName = "viewport-fill",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = null,
        get = { it.viewportFill },
        writeInto = { acc, v -> acc.viewportFill = v },
    )

@InternalVektorApi
public val viewportFillOpacityProp: StyleProp<Float, Float> =
    StyleProp(
        cssName = "viewport-fill-opacity",
        inherited = false,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.VIEWPORT_FILL_OPACITY,
        get = { it.viewportFillOpacity },
        writeInto = { acc, v -> acc.viewportFillOpacity = v },
    )

@InternalVektorApi
public val colorInterpolationProp: StyleProp<ColorInterpolation, ColorInterpolation> =
    StyleProp(
        cssName = "color-interpolation",
        inherited = true,
        seededInInitial = false,
        resolvedDefault = SvgInitialValues.COLOR_INTERPOLATION,
        get = { it.colorInterpolation },
        writeInto = { acc, v -> acc.colorInterpolation = v },
    )

@InternalVektorApi
public val enableBackgroundProp: StyleProp<EnableBackground, EnableBackground> =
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
 * them through the generic loop — see [com.parsleyj.vektor.document.style.internal.domain.CascadeStyle] and
 * `ExpandUses.foldUseLayer` for the bespoke rules (a `currentColor` keyword
 * kept in `fill`/`stroke` and settled in the own-only `viewport-fill`,
 * opacity concretization/multiplication, context-paint
 * fallback).
 */
@InternalVektorApi
public val presentationProps: List<StyleProp<*, *>> =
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
@InternalVektorApi
public class StyleAccumulator {
    @InternalVektorApi
    public var fill: Paint? = null
    @InternalVektorApi
    public var stroke: Paint? = null
    @InternalVektorApi
    public var strokeWidth: Float? = null
    @InternalVektorApi
    public var strokeLineCap: StrokeLineCap? = null
    @InternalVektorApi
    public var strokeLineJoin: StrokeLineJoin? = null
    @InternalVektorApi
    public var strokeMiterLimit: Float? = null
    @InternalVektorApi
    public var strokeDashArray: ImmutableList<Float>? = null
    @InternalVektorApi
    public var strokeDashOffset: Float? = null
    @InternalVektorApi
    public var fillOpacity: Float? = null
    @InternalVektorApi
    public var strokeOpacity: Float? = null
    @InternalVektorApi
    public var opacity: Float? = null
    @InternalVektorApi
    public var fillRule: FillRule? = null
    @InternalVektorApi
    public var color: Color? = null
    @InternalVektorApi
    public var clipPath: ClipPathValue? = null
    @InternalVektorApi
    public var clip: ClipValue? = null
    @InternalVektorApi
    public var clipRule: FillRule? = null
    @InternalVektorApi
    public var filter: FilterValue? = null
    @InternalVektorApi
    public var mask: MaskValue? = null
    @InternalVektorApi
    public var maskType: MaskType? = null
    @InternalVektorApi
    public var fontFamily: String? = null
    @InternalVektorApi
    public var fontSize: Float? = null
    @InternalVektorApi
    public var fontWeight: Int? = null
    @InternalVektorApi
    public var fontStyle: FontStyle? = null
    @InternalVektorApi
    public var fontStretch: FontStretch? = null
    @InternalVektorApi
    public var fontVariant: FontVariant? = null
    @InternalVektorApi
    public var fontKerning: FontKerning? = null
    @InternalVektorApi
    public var textAnchor: TextAnchor? = null
    @InternalVektorApi
    public var textDecoration: TextDecoration? = null
    @InternalVektorApi
    public var letterSpacing: Float? = null
    @InternalVektorApi
    public var wordSpacing: Float? = null
    @InternalVektorApi
    public var baselineShift: BaselineShift? = null
    @InternalVektorApi
    public var mixBlendMode: BlendMode? = null
    @InternalVektorApi
    public var isolation: Isolation? = null
    @InternalVektorApi
    public var overflow: Overflow? = null
    @InternalVektorApi
    public var display: Display? = null
    @InternalVektorApi
    public var visibility: Visibility? = null
    @InternalVektorApi
    public var paintOrder: ImmutableList<PaintOrderSlot>? = null
    @InternalVektorApi
    public var markerStart: String? = null
    @InternalVektorApi
    public var markerMid: String? = null
    @InternalVektorApi
    public var markerEnd: String? = null
    @InternalVektorApi
    public var imageRendering: ImageRendering? = null
    @InternalVektorApi
    public var shapeRendering: ShapeRendering? = null
    @InternalVektorApi
    public var transformOrigin: TransformOrigin? = null
    @InternalVektorApi
    public var direction: Direction? = null
    @InternalVektorApi
    public var writingMode: WritingMode? = null
    @InternalVektorApi
    public var dominantBaseline: DominantBaseline? = null
    @InternalVektorApi
    public var alignmentBaseline: AlignmentBaseline? = null
    @InternalVektorApi
    public var unicodeBidi: UnicodeBidi? = null
    @InternalVektorApi
    public var vectorEffect: VectorEffect? = null
    @InternalVektorApi
    public var viewportFill: Paint? = null
    @InternalVektorApi
    public var viewportFillOpacity: Float? = null
    @InternalVektorApi
    public var colorInterpolation: ColorInterpolation? = null
    @InternalVektorApi
    public var colorInterpolationLinear: Boolean? = null
    @InternalVektorApi
    public var enableBackground: EnableBackground? = null

    /** Materialises the accumulated fields into a single [Style]. */
    @InternalVektorApi
    public fun toStyle(): Style =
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
