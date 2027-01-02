package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.internal.domain.StyleProp
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.document.style.internal.domain.alignmentBaselineProp
import com.parsleyj.vektor.document.style.internal.domain.baselineShiftProp
import com.parsleyj.vektor.document.style.internal.domain.clipRuleProp
import com.parsleyj.vektor.document.style.internal.domain.colorInterpolationProp
import com.parsleyj.vektor.document.style.internal.domain.colorProp
import com.parsleyj.vektor.document.style.internal.domain.directionProp
import com.parsleyj.vektor.document.style.internal.domain.displayProp
import com.parsleyj.vektor.document.style.internal.domain.dominantBaselineProp
import com.parsleyj.vektor.document.style.internal.domain.enableBackgroundProp
import com.parsleyj.vektor.document.style.internal.domain.fillOpacityProp
import com.parsleyj.vektor.document.style.internal.domain.fillProp
import com.parsleyj.vektor.document.style.internal.domain.fillRuleProp
import com.parsleyj.vektor.document.style.internal.domain.fontKerningProp
import com.parsleyj.vektor.document.style.internal.domain.fontSizeProp
import com.parsleyj.vektor.document.style.internal.domain.fontStretchProp
import com.parsleyj.vektor.document.style.internal.domain.fontStyleProp
import com.parsleyj.vektor.document.style.internal.domain.fontVariantProp
import com.parsleyj.vektor.document.style.internal.domain.fontWeightProp
import com.parsleyj.vektor.document.style.internal.domain.imageRenderingProp
import com.parsleyj.vektor.document.style.internal.domain.isolationProp
import com.parsleyj.vektor.document.style.internal.domain.letterSpacingProp
import com.parsleyj.vektor.document.style.internal.domain.maskTypeProp
import com.parsleyj.vektor.document.style.internal.domain.mixBlendModeProp
import com.parsleyj.vektor.document.style.internal.domain.opacityProp
import com.parsleyj.vektor.document.style.internal.domain.overflowProp
import com.parsleyj.vektor.document.style.internal.domain.paintOrderProp
import com.parsleyj.vektor.document.style.internal.domain.shapeRenderingProp
import com.parsleyj.vektor.document.style.internal.domain.strokeDashArrayProp
import com.parsleyj.vektor.document.style.internal.domain.strokeDashOffsetProp
import com.parsleyj.vektor.document.style.internal.domain.strokeLineCapProp
import com.parsleyj.vektor.document.style.internal.domain.strokeLineJoinProp
import com.parsleyj.vektor.document.style.internal.domain.strokeMiterLimitProp
import com.parsleyj.vektor.document.style.internal.domain.strokeOpacityProp
import com.parsleyj.vektor.document.style.internal.domain.strokeProp
import com.parsleyj.vektor.document.style.internal.domain.strokeWidthProp
import com.parsleyj.vektor.document.style.internal.domain.textAnchorProp
import com.parsleyj.vektor.document.style.internal.domain.textDecorationProp
import com.parsleyj.vektor.document.style.internal.domain.unicodeBidiProp
import com.parsleyj.vektor.document.style.internal.domain.vectorEffectProp
import com.parsleyj.vektor.document.style.internal.domain.viewportFillOpacityProp
import com.parsleyj.vektor.document.style.internal.domain.visibilityProp
import com.parsleyj.vektor.document.style.internal.domain.wordSpacingProp
import com.parsleyj.vektor.document.style.internal.domain.writingModeProp
import kotlinx.collections.immutable.ImmutableList
import kotlin.jvm.JvmInline

/**
 * A read-only view over a [Style] that exposes every presentation attribute as a
 * resolved, NON-null value: the underlying field when set, otherwise its
 * table row's [StyleProp.resolvedDefault] (sourced from [SvgInitialValues]).
 *
 * This is the single defaulting point for projection. The projector cannot assume
 * the cascade ran (stage isolation), so it must default defensively; this view is
 * the one place that defaulting lives. Every accessor defaults unconditionally,
 * regardless of whether the cascade ran.
 *
 * Two fields stay nullable BY DESIGN, mirroring [Style]: [fontFamily] (UA default
 * face) and [clipPath] (no clip) — neither has a non-null initial encoding.
 */
@JvmInline
public value class ResolvedStyle(
    private val style: Style,
) {
    /** Resolved `fill` (initial: solid black). */
    public val fill: Paint get() = style.fill ?: fillProp.resolvedDefault

    /** Resolved `stroke` (initial: none). */
    public val stroke: Paint get() = style.stroke ?: strokeProp.resolvedDefault

    /** Resolved `stroke-width` (initial: 1). */
    public val strokeWidth: Float get() = style.strokeWidth ?: strokeWidthProp.resolvedDefault

    /** Resolved `stroke-linecap` (initial: Butt). */
    public val strokeLineCap: StrokeLineCap get() = style.strokeLineCap ?: strokeLineCapProp.resolvedDefault

    /** Resolved `stroke-linejoin` (initial: Miter). */
    public val strokeLineJoin: StrokeLineJoin get() = style.strokeLineJoin ?: strokeLineJoinProp.resolvedDefault

    /** Resolved `stroke-miterlimit` (initial: 4). */
    public val strokeMiterLimit: Float get() = style.strokeMiterLimit ?: strokeMiterLimitProp.resolvedDefault

    /** Resolved `stroke-dasharray` (initial: empty). */
    public val strokeDashArray: ImmutableList<Float> get() =
        style.strokeDashArray
            ?: strokeDashArrayProp.resolvedDefault

    /** Resolved `stroke-dashoffset` (initial: 0). */
    public val strokeDashOffset: Float get() = style.strokeDashOffset ?: strokeDashOffsetProp.resolvedDefault

    /** Resolved `fill-opacity` (initial: 1). */
    public val fillOpacity: Float get() = style.fillOpacity ?: fillOpacityProp.resolvedDefault

    /** Resolved `stroke-opacity` (initial: 1). */
    public val strokeOpacity: Float get() = style.strokeOpacity ?: strokeOpacityProp.resolvedDefault

    /** Resolved `opacity` (initial: 1). */
    public val opacity: Float get() = style.opacity ?: opacityProp.resolvedDefault

    /** Resolved `fill-rule` (initial: NonZero). */
    public val fillRule: FillRule get() = style.fillRule ?: fillRuleProp.resolvedDefault

    /** Resolved `color` (initial: black). */
    public val color: Color get() = style.color ?: colorProp.resolvedDefault

    /** Resolved `clip-rule` (initial: NonZero). */
    public val clipRule: FillRule get() = style.clipRule ?: clipRuleProp.resolvedDefault

    /** Resolved `font-size` (initial: 16). */
    public val fontSize: Float get() = style.fontSize ?: fontSizeProp.resolvedDefault

    /** Resolved `font-weight` (initial: 400). */
    public val fontWeight: Int get() = style.fontWeight ?: fontWeightProp.resolvedDefault

    /** Resolved `font-style` (initial: NORMAL). */
    public val fontStyle: FontStyle get() = style.fontStyle ?: fontStyleProp.resolvedDefault

    /** Resolved `font-stretch` (initial: [FontStretch.Normal]). */
    public val fontStretch: FontStretch get() = style.fontStretch ?: fontStretchProp.resolvedDefault

    /** Resolved `font-variant` (initial: [FontVariant.NORMAL]). */
    public val fontVariant: FontVariant get() = style.fontVariant ?: fontVariantProp.resolvedDefault

    /** Resolved `font-kerning` (initial: [FontKerning.AUTO]). */
    public val fontKerning: FontKerning get() = style.fontKerning ?: fontKerningProp.resolvedDefault

    /** Resolved `text-anchor` (initial: START). */
    public val textAnchor: TextAnchor get() = style.textAnchor ?: textAnchorProp.resolvedDefault

    /** Resolved `text-decoration` (initial: NONE). */
    public val textDecoration: TextDecoration get() = style.textDecoration ?: textDecorationProp.resolvedDefault

    /** Resolved `letter-spacing` in user units (initial: `0f` — `normal`). */
    public val letterSpacing: Float get() = style.letterSpacing ?: letterSpacingProp.resolvedDefault

    /** Resolved `word-spacing` in user units (initial: `0f` — `normal`). */
    public val wordSpacing: Float get() = style.wordSpacing ?: wordSpacingProp.resolvedDefault

    /** Resolved `baseline-shift` (initial: [BaselineShift.Baseline] — no shift). */
    public val baselineShift: BaselineShift get() = style.baselineShift ?: baselineShiftProp.resolvedDefault

    /** Resolved `mix-blend-mode` (initial: [BlendMode.Normal] — no blending). */
    public val mixBlendMode: BlendMode get() = style.mixBlendMode ?: mixBlendModeProp.resolvedDefault

    /** Resolved `isolation` (initial: [Isolation.AUTO]). */
    public val isolation: Isolation get() = style.isolation ?: isolationProp.resolvedDefault

    /** Resolved `overflow` (initial: [Overflow.HIDDEN] — the SVG UA viewport default; clips). */
    public val overflow: Overflow get() = style.overflow ?: overflowProp.resolvedDefault

    /** Resolved `display` (initial: Inline). */
    public val display: Display get() = style.display ?: displayProp.resolvedDefault

    /** Resolved `visibility` (initial: Visible). */
    public val visibility: Visibility get() = style.visibility ?: visibilityProp.resolvedDefault

    /** Resolved `paint-order` (initial: canonical `FILL, STROKE, MARKERS`). */
    public val paintOrder: ImmutableList<PaintOrderSlot> get() = style.paintOrder ?: paintOrderProp.resolvedDefault

    /** Resolved `color-interpolation` (initial: [ColorInterpolation.SRGB]). */
    public val colorInterpolation: ColorInterpolation get() =
        style.colorInterpolation
            ?: colorInterpolationProp.resolvedDefault

    /** Resolved `image-rendering` (initial: Smooth). */
    public val imageRendering: ImageRendering get() = style.imageRendering ?: imageRenderingProp.resolvedDefault

    /** Resolved `shape-rendering` (initial: GeometricPrecision). */
    public val shapeRendering: ShapeRendering get() = style.shapeRendering ?: shapeRenderingProp.resolvedDefault

    /** Resolved `direction` (initial: [Direction.LTR] — left-to-right). */
    public val direction: Direction get() = style.direction ?: directionProp.resolvedDefault

    /** Resolved `writing-mode` (initial: [WritingMode.HORIZONTAL_TB]). */
    public val writingMode: WritingMode get() = style.writingMode ?: writingModeProp.resolvedDefault

    /** Resolved `dominant-baseline` (initial: [DominantBaseline.AUTO]). */
    public val dominantBaseline: DominantBaseline get() = style.dominantBaseline ?: dominantBaselineProp.resolvedDefault

    /** Resolved `alignment-baseline` (initial: [AlignmentBaseline.BASELINE]). */
    public val alignmentBaseline: AlignmentBaseline get() =
        style.alignmentBaseline
            ?: alignmentBaselineProp.resolvedDefault

    /** Resolved `unicode-bidi` (initial: [UnicodeBidi.NORMAL] — default bidi participation). */
    public val unicodeBidi: UnicodeBidi get() = style.unicodeBidi ?: unicodeBidiProp.resolvedDefault

    /** Resolved `vector-effect` (initial: [VectorEffect.None] — no effect). */
    public val vectorEffect: VectorEffect get() = style.vectorEffect ?: vectorEffectProp.resolvedDefault

    /** Resolved `viewport-fill-opacity` (initial: 1). */
    public val viewportFillOpacity: Float get() = style.viewportFillOpacity ?: viewportFillOpacityProp.resolvedDefault

    /** Declared `font-family` list as written; resolved at draw time (ADR-0026). Null selects the UA default face. */
    public val fontFamily: String? get() = style.fontFamily

    /** Nullable BY DESIGN (no clip); passes [Style.clipPath] through unchanged. */
    public val clipPath: ClipPathValue? get() = style.clipPath

    /** Marker id, `""` for explicit none, or `null` for unset; passes [Style.markerStart] through unchanged. */
    public val markerStart: String? get() = style.markerStart

    /** Marker id, `""` for explicit none, or `null` for unset; passes [Style.markerMid] through unchanged. */
    public val markerMid: String? get() = style.markerMid

    /** Marker id, `""` for explicit none, or `null` for unset; passes [Style.markerEnd] through unchanged. */
    public val markerEnd: String? get() = style.markerEnd

    /**
     * Nullable BY DESIGN (no mask / unset); passes [Style.mask] through
     * unchanged. `null` = unset, [MaskValue.None] = explicit `mask:none`.
     */
    public val mask: MaskValue? get() = style.mask

    /** Resolved `mask-type` (initial: [MaskType.LUMINANCE] — the SVG default). */
    public val maskType: MaskType get() = style.maskType ?: maskTypeProp.resolvedDefault

    /** Nullable BY DESIGN (no clip); passes [Style.clip] (deprecated `clip="rect(...)"`) through unchanged. */
    public val clip: ClipValue? get() = style.clip

    /** Nullable BY DESIGN (initial `0 0` has no non-null encoding); passes [Style.transformOrigin] through unchanged. */
    public val transformOrigin: TransformOrigin? get() = style.transformOrigin

    /** Nullable BY DESIGN (initial `none` has no non-null encoding); passes [Style.viewportFill] through unchanged. */
    public val viewportFill: Paint? get() = style.viewportFill

    /** Resolved `enable-background` (initial: [EnableBackground.Accumulate]). */
    public val enableBackground: EnableBackground get() = style.enableBackground ?: enableBackgroundProp.resolvedDefault
}
