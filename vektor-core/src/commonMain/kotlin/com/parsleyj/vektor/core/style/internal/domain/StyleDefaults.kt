package com.parsleyj.vektor.core.style.internal.domain

import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ColorInterpolation
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.AlignmentBaseline
import com.parsleyj.vektor.core.style.BaselineShift
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.DominantBaseline
import com.parsleyj.vektor.core.style.EnableBackground
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontKerning
import com.parsleyj.vektor.core.style.FontStretch
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.FontVariant
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.TextDecoration
import com.parsleyj.vektor.core.style.UnicodeBidi
import com.parsleyj.vektor.core.style.VectorEffect
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.core.style.WritingMode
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
internal object SvgInitialValues {
    /** Initial `color`: opaque black — also what `currentColor` resolves to at the root. */
    internal val COLOR: Color.Resolved = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)

    /** Initial `fill`: solid black. */
    internal val FILL: Paint = Paint.Solid(color = COLOR)

    /** Initial `stroke`: not stroked. */
    internal val STROKE: Paint = Paint.None

    /** Initial `stroke-width`: 1 user unit. */
    internal const val STROKE_WIDTH: Float = 1f

    /** Initial `stroke-linecap`. */
    internal val STROKE_LINE_CAP: StrokeLineCap = StrokeLineCap.Butt

    /** Initial `stroke-linejoin`. */
    internal val STROKE_LINE_JOIN: StrokeLineJoin = StrokeLineJoin.Miter

    /** Initial `stroke-miterlimit`. */
    internal const val STROKE_MITER_LIMIT: Float = 4f

    /** Initial `stroke-dasharray`: empty (solid stroke). */
    internal val STROKE_DASH_ARRAY: ImmutableList<Float> = persistentListOf()

    /** Initial `stroke-dashoffset`. */
    internal const val STROKE_DASH_OFFSET: Float = 0f

    /** Initial `fill-opacity`. */
    internal const val FILL_OPACITY: Float = 1f

    /** Initial `stroke-opacity`. */
    internal const val STROKE_OPACITY: Float = 1f

    /** Initial `opacity`. */
    internal const val OPACITY: Float = 1f

    /** Initial `fill-rule`. */
    internal val FILL_RULE: FillRule = FillRule.NonZero

    /** Initial `clip-rule`. */
    internal val CLIP_RULE: FillRule = FillRule.NonZero

    /** Initial `font-size`: 16 user units (the SVG/CSS `medium`). */
    internal const val FONT_SIZE: Float = 16f

    /** Initial `font-weight`: 400 (`normal`). */
    internal const val FONT_WEIGHT: Int = 400

    /** Initial `font-style`. */
    internal val FONT_STYLE: FontStyle = FontStyle.NORMAL

    /** Initial `font-stretch`: [FontStretch.Normal] — 100% width. */
    internal val FONT_STRETCH: FontStretch = FontStretch.Normal

    /** Initial `font-variant`: [FontVariant.NORMAL] — no small-caps. */
    internal val FONT_VARIANT: FontVariant = FontVariant.NORMAL

    /** Initial `font-kerning`: [FontKerning.AUTO]. */
    internal val FONT_KERNING: FontKerning = FontKerning.AUTO

    /** Initial `text-anchor`. */
    internal val TEXT_ANCHOR: TextAnchor = TextAnchor.START

    /** Initial `text-decoration`: no lines. */
    internal val TEXT_DECORATION: TextDecoration = TextDecoration.NONE

    /** Initial `letter-spacing`: `0f` user units — the resolved form of `normal`. */
    internal const val LETTER_SPACING: Float = 0f

    /** Initial `word-spacing`: `0f` user units — the resolved form of `normal`. */
    internal const val WORD_SPACING: Float = 0f

    /** Initial `baseline-shift`: [BaselineShift.Baseline] — no shift. */
    internal val BASELINE_SHIFT: BaselineShift = BaselineShift.Baseline

    /** Initial `mix-blend-mode`: [BlendMode.Normal] — plain source-over, no blending. */
    internal val MIX_BLEND_MODE: BlendMode = BlendMode.Normal

    /** Initial `isolation`: [Isolation.AUTO]. */
    internal val ISOLATION: Isolation = Isolation.AUTO

    /**
     * Initial `overflow`: [Overflow.HIDDEN] — the SVG user-agent viewport
     * default, which CLIPS. NOTE: this is the SVG UA default, NOT the CSS
     * property initial (`visible`); SVG's UA stylesheet sets `overflow:hidden`
     * on viewport-establishing elements, so unset viewports clip.
     */
    internal val OVERFLOW: Overflow = Overflow.HIDDEN

    /** Initial `display`. */
    internal val DISPLAY: Display = Display.Inline

    /** Initial `visibility`: [Visibility.Visible]. */
    internal val VISIBILITY: Visibility = Visibility.Visible

    /** Initial `paint-order`: the canonical `FILL, STROKE, MARKERS` sequence. */
    internal val PAINT_ORDER: ImmutableList<PaintOrderSlot> =
        persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS)

    /** Initial `color-interpolation`: [ColorInterpolation.SRGB]. */
    public val COLOR_INTERPOLATION: ColorInterpolation = ColorInterpolation.SRGB

    /** Initial `image-rendering`: [ImageRendering.Smooth]. */
    internal val IMAGE_RENDERING: ImageRendering = ImageRendering.Smooth

    /** Initial `shape-rendering`: [ShapeRendering.GeometricPrecision]. */
    internal val SHAPE_RENDERING: ShapeRendering = ShapeRendering.GeometricPrecision

    /** Initial `direction`: [Direction.LTR] — left-to-right base writing direction. */
    internal val DIRECTION: Direction = Direction.LTR

    /** Initial `writing-mode`: [WritingMode.HORIZONTAL_TB]; read-time default only, not seeded. */
    internal val WRITING_MODE: WritingMode = WritingMode.HORIZONTAL_TB

    /** Initial `dominant-baseline`: [DominantBaseline.AUTO]; read-time default only, not seeded. */
    internal val DOMINANT_BASELINE: DominantBaseline = DominantBaseline.AUTO

    /** Initial `alignment-baseline`: [AlignmentBaseline.BASELINE]; read-time default only, not seeded. */
    internal val ALIGNMENT_BASELINE: AlignmentBaseline = AlignmentBaseline.BASELINE

    /** Initial `mask-type`: [MaskType.LUMINANCE]; read-time default only, not seeded. */
    internal val MASK_TYPE: MaskType = MaskType.LUMINANCE

    /** Initial `unicode-bidi`: [UnicodeBidi.NORMAL] — default bidi participation. */
    internal val UNICODE_BIDI: UnicodeBidi = UnicodeBidi.NORMAL

    /** Initial `vector-effect`: [VectorEffect.None] — no effect. */
    internal val VECTOR_EFFECT: VectorEffect = VectorEffect.None

    /**
     * Initial `viewport-fill-opacity`: 1 (fully opaque). Note there is NO
     * `VIEWPORT_FILL` constant — `viewport-fill`'s initial is `none`, encoded
     * as `null` (the [Style.viewportFill] / [ResolvedStyle.viewportFill]
     * nullable-by-design path), so it needs no non-null seed.
     */
    internal const val VIEWPORT_FILL_OPACITY: Float = 1f

    /** Initial `enable-background`: [EnableBackground.Accumulate] — no backdrop buffer. */
    internal val ENABLE_BACKGROUND: EnableBackground = EnableBackground.Accumulate
}

/** Wrap this [Style] in a defaulting [ResolvedStyle] view. */
internal fun Style.resolved(): ResolvedStyle = ResolvedStyle(style = this)
