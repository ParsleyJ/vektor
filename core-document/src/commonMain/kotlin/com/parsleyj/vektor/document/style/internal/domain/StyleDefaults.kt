package com.parsleyj.vektor.document.style.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.BaselineShift
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FontKerning
import com.parsleyj.vektor.document.style.FontStretch
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.FontVariant
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.ShapeRendering
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.TextDecoration
import com.parsleyj.vektor.document.style.UnicodeBidi
import com.parsleyj.vektor.document.style.VectorEffect
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.document.style.WritingMode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * The SVG initial value of each presentation attribute as a non-null
 * constant — the single source of truth behind [Style.INITIAL].
 *
 * Use these (not literals) wherever a nullable [Style] field needs a
 * guaranteed fallback. For projection reads the canonical path is the
 * [ResolvedStyle] view (`style.resolved().fill`), which defaults every
 * field through these constants; reference them directly only when
 * seeding [Style.INITIAL] or merging in the cascade. Keeping one
 * definition prevents fallback literals from silently diverging from
 * the seeded cascade values.
 */
@InternalVektorApi
public object SvgInitialValues {
    /** Initial `color`: opaque black — also what `currentColor` resolves to at the root. */
    @InternalVektorApi
    public val COLOR: Color.Resolved = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)

    /** Initial `fill`: solid black. */
    @InternalVektorApi
    public val FILL: Paint = Paint.Solid(color = COLOR)

    /** Initial `stroke`: not stroked. */
    @InternalVektorApi
    public val STROKE: Paint = Paint.None

    /** Initial `stroke-width`: 1 user unit. */
    @InternalVektorApi
    public const val STROKE_WIDTH: Float = 1f

    /** Initial `stroke-linecap`. */
    @InternalVektorApi
    public val STROKE_LINE_CAP: StrokeLineCap = StrokeLineCap.Butt

    /** Initial `stroke-linejoin`. */
    @InternalVektorApi
    public val STROKE_LINE_JOIN: StrokeLineJoin = StrokeLineJoin.Miter

    /** Initial `stroke-miterlimit`. */
    @InternalVektorApi
    public const val STROKE_MITER_LIMIT: Float = 4f

    /** Initial `stroke-dasharray`: empty (solid stroke). */
    @InternalVektorApi
    public val STROKE_DASH_ARRAY: ImmutableList<Float> = persistentListOf()

    /** Initial `stroke-dashoffset`. */
    @InternalVektorApi
    public const val STROKE_DASH_OFFSET: Float = 0f

    /** Initial `fill-opacity`. */
    @InternalVektorApi
    public const val FILL_OPACITY: Float = 1f

    /** Initial `stroke-opacity`. */
    @InternalVektorApi
    public const val STROKE_OPACITY: Float = 1f

    /** Initial `opacity`. */
    @InternalVektorApi
    public const val OPACITY: Float = 1f

    /** Initial `fill-rule`. */
    @InternalVektorApi
    public val FILL_RULE: FillRule = FillRule.NonZero

    /** Initial `clip-rule`. */
    @InternalVektorApi
    public val CLIP_RULE: FillRule = FillRule.NonZero

    /** Initial `font-size`: 16 user units (the SVG/CSS `medium`). */
    @InternalVektorApi
    public const val FONT_SIZE: Float = 16f

    /** Initial `font-weight`: 400 (`normal`). */
    @InternalVektorApi
    public const val FONT_WEIGHT: Int = 400

    /** Initial `font-style`. */
    @InternalVektorApi
    public val FONT_STYLE: FontStyle = FontStyle.NORMAL

    /** Initial `font-stretch`: [FontStretch.Normal] — 100% width. */
    @InternalVektorApi
    public val FONT_STRETCH: FontStretch = FontStretch.Normal

    /** Initial `font-variant`: [FontVariant.NORMAL] — no small-caps. */
    @InternalVektorApi
    public val FONT_VARIANT: FontVariant = FontVariant.NORMAL

    /** Initial `font-kerning`: [FontKerning.AUTO]. */
    @InternalVektorApi
    public val FONT_KERNING: FontKerning = FontKerning.AUTO

    /** Initial `text-anchor`. */
    @InternalVektorApi
    public val TEXT_ANCHOR: TextAnchor = TextAnchor.START

    /** Initial `text-decoration`: no lines. */
    @InternalVektorApi
    public val TEXT_DECORATION: TextDecoration = TextDecoration.NONE

    /** Initial `letter-spacing`: `0f` user units — the resolved form of `normal`. */
    @InternalVektorApi
    public const val LETTER_SPACING: Float = 0f

    /** Initial `word-spacing`: `0f` user units — the resolved form of `normal`. */
    @InternalVektorApi
    public const val WORD_SPACING: Float = 0f

    /** Initial `baseline-shift`: [BaselineShift.Baseline] — no shift. */
    @InternalVektorApi
    public val BASELINE_SHIFT: BaselineShift = BaselineShift.Baseline

    /** Initial `mix-blend-mode`: [BlendMode.Normal] — plain source-over, no blending. */
    @InternalVektorApi
    public val MIX_BLEND_MODE: BlendMode = BlendMode.Normal

    /** Initial `isolation`: [Isolation.AUTO]. */
    @InternalVektorApi
    public val ISOLATION: Isolation = Isolation.AUTO

    /**
     * Initial `overflow`: [Overflow.HIDDEN] — the SVG user-agent viewport
     * default, which CLIPS. NOTE: this is the SVG UA default, NOT the CSS
     * property initial (`visible`); SVG's UA stylesheet sets `overflow:hidden`
     * on viewport-establishing elements, so unset viewports clip.
     */
    @InternalVektorApi
    public val OVERFLOW: Overflow = Overflow.HIDDEN

    /** Initial `display`. */
    @InternalVektorApi
    public val DISPLAY: Display = Display.Inline

    /** Initial `visibility`: [Visibility.Visible]. */
    @InternalVektorApi
    public val VISIBILITY: Visibility = Visibility.Visible

    /** Initial `paint-order`: the canonical `FILL, STROKE, MARKERS` sequence. */
    @InternalVektorApi
    public val PAINT_ORDER: ImmutableList<PaintOrderSlot> =
        persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS)

    /** Initial `color-interpolation`: [ColorInterpolation.SRGB]. */
    public val COLOR_INTERPOLATION: ColorInterpolation = ColorInterpolation.SRGB

    /** Initial `image-rendering`: [ImageRendering.Smooth]. */
    @InternalVektorApi
    public val IMAGE_RENDERING: ImageRendering = ImageRendering.Smooth

    /** Initial `shape-rendering`: [ShapeRendering.GeometricPrecision]. */
    @InternalVektorApi
    public val SHAPE_RENDERING: ShapeRendering = ShapeRendering.GeometricPrecision

    /** Initial `direction`: [Direction.LTR] — left-to-right base writing direction. */
    @InternalVektorApi
    public val DIRECTION: Direction = Direction.LTR

    /** Initial `writing-mode`: [WritingMode.HORIZONTAL_TB]; read-time default only, not seeded. */
    @InternalVektorApi
    public val WRITING_MODE: WritingMode = WritingMode.HORIZONTAL_TB

    /** Initial `dominant-baseline`: [DominantBaseline.AUTO]; read-time default only, not seeded. */
    @InternalVektorApi
    public val DOMINANT_BASELINE: DominantBaseline = DominantBaseline.AUTO

    /** Initial `alignment-baseline`: [AlignmentBaseline.BASELINE]; read-time default only, not seeded. */
    @InternalVektorApi
    public val ALIGNMENT_BASELINE: AlignmentBaseline = AlignmentBaseline.BASELINE

    /** Initial `mask-type`: [MaskType.LUMINANCE]; read-time default only, not seeded. */
    @InternalVektorApi
    public val MASK_TYPE: MaskType = MaskType.LUMINANCE

    /** Initial `unicode-bidi`: [UnicodeBidi.NORMAL] — default bidi participation. */
    @InternalVektorApi
    public val UNICODE_BIDI: UnicodeBidi = UnicodeBidi.NORMAL

    /** Initial `vector-effect`: [VectorEffect.None] — no effect. */
    @InternalVektorApi
    public val VECTOR_EFFECT: VectorEffect = VectorEffect.None

    /**
     * Initial `viewport-fill-opacity`: 1 (fully opaque). Note there is NO
     * `VIEWPORT_FILL` constant — `viewport-fill`'s initial is `none`, encoded
     * as `null` (the [Style.viewportFill] / [ResolvedStyle.viewportFill]
     * nullable-by-design path), so it needs no non-null seed.
     */
    @InternalVektorApi
    public const val VIEWPORT_FILL_OPACITY: Float = 1f

    /** Initial `enable-background`: [EnableBackground.Accumulate] — no backdrop buffer. */
    @InternalVektorApi
    public val ENABLE_BACKGROUND: EnableBackground = EnableBackground.Accumulate
}

/** Wrap this [Style] in a defaulting [ResolvedStyle] view. */
@InternalVektorApi
public fun Style.resolved(): ResolvedStyle = ResolvedStyle(style = this)
