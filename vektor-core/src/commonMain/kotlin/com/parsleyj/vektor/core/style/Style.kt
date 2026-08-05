package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * Shape of a stroke's endpoints (`stroke-linecap`).
 */
public enum class StrokeLineCap {
    /** Flat cap, flush with the endpoint. */
    Butt,

    /** Semicircular cap extending half the stroke width past the endpoint. */
    Round,

    /** Square cap extending half the stroke width past the endpoint. */
    Square,
}

/**
 * Shape of a stroke's corners (`stroke-linejoin`).
 */
public enum class StrokeLineJoin {
    /** Sharp corner extended to a point (subject to `stroke-miterlimit`). */
    Miter,

    /** Rounded corner. */
    Round,

    /** Corner flattened with a straight bevel. */
    Bevel,
}

/**
 * Winding rule used to decide interior-ness when filling (`fill-rule`).
 */
public enum class FillRule {
    /** Non-zero winding: a point is inside if the signed crossing count is non-zero. */
    NonZero,

    /** Even-odd: a point is inside if the crossing count is odd. */
    EvenOdd,
}

/**
 * Whether an element generates box-level rendered output (`display`).
 *
 * [None] removes the element and its entire subtree from layout, bounding-box
 * computation, and rendering — as if the element were absent from the document.
 * This differs from `visibility:hidden`, which keeps the element in layout
 * (preserving its space and contributing to bounding boxes) while suppressing
 * paint.
 *
 * **NOT inherited.** A `display:none` ancestor prunes its whole subtree at
 * projection regardless of the `display` value on any descendant.
 *
 * Initial value: [Inline].
 */
public enum class Display {
    /** Element participates in layout and rendering. The initial value. */
    Inline,

    /**
     * Element and its entire subtree are excluded from layout, bounding-box
     * computation, and rendering. Distinct from `visibility:hidden`: the
     * element occupies no space and contributes no geometry.
     */
    None,
}

/**
 * Whether a painted element's content is shown (`visibility`).
 *
 * **Inherited** (unlike [Display], which is not). The initial value is
 * [Visible]; a `null` [Style.visibility] means "unset — inherit from
 * parent" (resolved to [Visible] at the cascade root by
 * [SvgInitialValues.VISIBILITY]).
 *
 * **Key contrasts with [Display.None]:**
 * - [Hidden] suppresses paint only. The element still participates in
 *   layout and bounding-box computation — it occupies space and
 *   contributes to ancestor bounds.
 * - [Display.None] removes the element and its subtree from layout,
 *   bounding-box computation, and rendering entirely.
 *
 * **Re-showability:** because `visibility` is inherited, a descendant
 * that explicitly sets `visibility:visible` ([Visible]) will be painted
 * even when an ancestor is [Hidden]. This is different from
 * [Display.None], which prunes the whole subtree unconditionally.
 *
 * **`collapse`:** the CSS keyword `collapse` is coerced to [Hidden] for
 * all non-table elements (SVG has no table layout); it is not a distinct
 * enum member.
 */
public enum class Visibility {
    /** Element content is painted. The initial value. */
    Visible,

    /**
     * Element content is not painted, but the element still occupies
     * layout space and contributes to bounding-box computation.
     *
     * A descendant that explicitly carries [Visible] will be painted even
     * under a [Hidden] ancestor — visibility is re-settable per subtree.
     */
    Hidden,
}

/**
 * Resampling hint for scaled raster `<image>` content (`image-rendering`).
 *
 * **Inherited.** Initial value: [Smooth].
 *
 * The seven CSS/SVG keywords (`auto`, `optimizeQuality`, `smooth`,
 * `high-quality`, `optimizeSpeed`, `crisp-edges`, `pixelated`) collapse to
 * these two effective modes at parse time.
 */
public enum class ImageRendering {
    /** Smooth (bilinear/quality) resampling. The initial value. */
    Smooth,

    /** Nearest-neighbour resampling — preserve hard pixel edges. */
    Pixelated,
}

/**
 * Antialiasing hint for vector shape edges (`shape-rendering`).
 *
 * **Inherited.** Initial value: [GeometricPrecision].
 *
 * The CSS/SVG keywords collapse to these two effective modes at parse
 * time: `auto`/`geometricPrecision` → [GeometricPrecision] (antialiased,
 * the initial value); `optimizeSpeed`/`crispEdges` → [CrispEdges]
 * (antialiasing OFF). NOTE: the renderer does NOT honor [CrispEdges]
 * (Compose `DrawScope` cannot disable antialiasing without a
 * native-paint fork); the hint is parsed, cascaded, and resolvable but
 * render-honoring is not yet implemented.
 */
public enum class ShapeRendering {
    /** Antialiased shape edges (`auto`/`geometricPrecision`). The initial value. */
    GeometricPrecision,

    /** Antialiasing OFF — crisp pixel-aligned edges (`optimizeSpeed`/`crispEdges`). */
    CrispEdges,
}

/** Horizontal anchoring of a text chunk around its x position (`text-anchor`). */
public enum class TextAnchor {
    /** Anchor the start edge of the text at x. */
    START,

    /** Center the text on x. */
    MIDDLE,

    /** Anchor the end edge of the text at x. */
    END,
}

/** Slant selection (`font-style`); `oblique` lowers to [ITALIC]. */
public enum class FontStyle {
    /** Upright. */
    NORMAL,

    /** Italic (also the target of `oblique`). */
    ITALIC,
}

/**
 * The presentation attributes of one SVG element, as written in the
 * source document — *not* the values that take effect when drawing.
 *
 * Every field is nullable: `null` means the attribute was not
 * specified on the element, so its effective value comes from the
 * inheritance cascade or, at the root, from the SVG
 * initial value (e.g. black fill, no stroke). This unset/set
 * distinction is what makes inheritance representable — a default
 * like `fill = black` could not tell "explicitly black" apart from
 * "inherit whatever the parent has".
 *
 * The full field surface is declared here so node classes never
 * change shape again. Many properties are now parsed and cascade-resolved;
 * see [ResolvedStyle] for the defaulted projection view.
 */
public data class Style(
    /** Fill paint (`fill`). Initial: solid black. */
    val fill: Paint? = null,
    /** Stroke paint (`stroke`). Initial: [Paint.None]. */
    val stroke: Paint? = null,
    /** Stroke width in user units (`stroke-width`). Initial: 1. */
    val strokeWidth: Float? = null,
    /** Stroke endpoint shape (`stroke-linecap`). Initial: [StrokeLineCap.Butt]. */
    val strokeLineCap: StrokeLineCap? = null,
    /** Stroke corner shape (`stroke-linejoin`). Initial: [StrokeLineJoin.Miter]. */
    val strokeLineJoin: StrokeLineJoin? = null,
    /** Miter-length cutoff (`stroke-miterlimit`). Initial: 4. */
    val strokeMiterLimit: Float? = null,
    /** Dash pattern lengths (`stroke-dasharray`). Initial: none (solid). */
    val strokeDashArray: ImmutableList<Float>? = null,
    /** Offset into the dash pattern (`stroke-dashoffset`). Initial: 0. */
    val strokeDashOffset: Float? = null,
    /** Fill alpha multiplier (`fill-opacity`). Initial: 1. */
    val fillOpacity: Float? = null,
    /** Stroke alpha multiplier (`stroke-opacity`). Initial: 1. */
    val strokeOpacity: Float? = null,
    /** Element alpha multiplier (`opacity`). Initial: 1. */
    val opacity: Float? = null,
    /** Fill winding rule (`fill-rule`). Initial: [FillRule.NonZero]. */
    val fillRule: FillRule? = null,
    /** The color `currentColor` resolves to (`color`). Initial: black. */
    val color: Color? = null,
    /**
     * Clip region (`clip-path`): a [ClipPathValue] — either a
     * `url(#id)` reference ([ClipPathValue.Ref]) or a CSS
     * `<basic-shape>` ([ClipPathValue.Shape]) — or `null` for
     * none/unset. NOT inherited — the cascade resolves it own-only;
     * clipping a group clips its rendered output via
     * `Renderable.Container`, not via style inheritance.
     */
    val clipPath: ClipPathValue? = null,
    /**
     * Deprecated clip region (`clip="rect(...)"`): a [ClipValue] — the
     * `auto` keyword ([ClipValue.Auto]) or a `rect(t, r, b, l)`
     * rectangle ([ClipValue.Rect]) — or `null` for none/unset. NOT
     * inherited — the cascade resolves it own-only, like [clipPath].
     * Initial: `null` BY DESIGN (like [clipPath] and [filter]) — "no
     * clip" has no non-null encoding.
     *
     * **Currently** only `<image>` elements honour this property;
     * other viewport-establishing elements are not yet supported.
     */
    val clip: ClipValue? = null,
    /** Winding rule for clipPath children (`clip-rule`). Inherited. Initial: [FillRule.NonZero]. */
    val clipRule: FillRule? = null,
    /**
     * Filter effect (`filter`): a [FilterValue] carrying either a `url(#id)`
     * reference to a `<filter>` element ([FilterValue.Ref]) or a CSS
     * filter-function list desugared to inline primitives ([FilterValue.Inline],
     * e.g. `blur(4px) saturate(150%)`), or `null` for none/unset.
     *
     * **NOT inherited** — the cascade resolves it own-only (like [clipPath]);
     * the effect is applied as a post-paint layer on the element's rendered
     * output, not propagated to descendants via style inheritance.
     *
     * Initial: `null` BY DESIGN — "no filter" has no non-null encoding (the
     * third exception to the all-non-null [INITIAL] convention, alongside
     * [clipPath] and [fontFamily]).
     *
     * **Gotcha — sum type, not a url string:** readers must branch on
     * [FilterValue.Ref] vs [FilterValue.Inline] rather than treat the value as
     * a bare fragment id. See ADR-0007.
     */
    val filter: FilterValue? = null,
    /**
     * Mask reference (`mask`): a [MaskValue] — either a `url(#id)`
     * reference to a `<mask>` element ([MaskValue.Ref]) or the explicit
     * [MaskValue.None] keyword — or `null` for unset.
     *
     * **NOT inherited** — the cascade resolves it own-only (like [clipPath]
     * and [filter]); the mask is applied as a per-pixel coverage layer on
     * the element's rendered output, not propagated to descendants via
     * style inheritance.
     *
     * Initial: `null` BY DESIGN — "no mask" (the unset state) has no
     * non-null encoding (following the [clipPath] / [filter] precedent).
     * [MaskValue.None] is DISTINCT from `null`: it actively suppresses a
     * value that would otherwise cascade in from a lower-specificity CSS
     * rule. **NOT seeded in [INITIAL].**
     *
     * @see MaskValue
     */
    val mask: MaskValue? = null,
    /**
     * Mask coverage interpretation (`mask-type`): [MaskType.LUMINANCE] or
     * [MaskType.ALPHA], or `null` for unset. Carried on [SvgMask.style]
     * — the projection reads this field off the **referenced `<mask>`
     * node's** resolved style, not off the masked element's style.
     *
     * **NOT inherited** — own value only; authors set it on the `<mask>`
     * element itself via a `mask-type` presentation attribute or
     * `style="mask-type:alpha"`. Initial: [MaskType.LUMINANCE] (the
     * projection defaults `null` → luminance). **NOT seeded in [INITIAL].**
     *
     * @see MaskType
     */
    val maskType: MaskType? = null,
    /**
     * Font family name (`font-family`). Inherited. Initial: `null` BY
     * DESIGN (the user agent's default face) — the second exception to
     * the all-non-null INITIAL convention, like [clipPath]: there is no
     * portable non-null encoding of "whatever the platform default is".
     */
    val fontFamily: String? = null,
    /** Font size in user units (`font-size`). Inherited. Initial: 16. */
    val fontSize: Float? = null,
    /** Numeric font weight (`font-weight`, 100-900). Inherited. Initial: 400. */
    val fontWeight: Int? = null,
    /** Slant (`font-style`). Inherited. Initial: [FontStyle.NORMAL]. */
    val fontStyle: FontStyle? = null,
    /**
     * Width-axis face selection (`font-stretch`). **Inherited.** Initial:
     * [FontStretch.Normal].
     *
     * `null` means unset — the value propagates from the parent through the
     * cascade. **NOT seeded in [INITIAL]** (the [visibility]/[textDecoration]
     * null-propagation precedent): the resolved boundary
     * ([ResolvedStyle.fontStretch]) defaults `null` → [FontStretch.Normal] via
     * [SvgInitialValues.FONT_STRETCH], so unset nodes preserve copy-on-write
     * identity.
     *
     * **Known limitation — plumb-only, NOT rendered:** parsed and cascaded but never
     * reaches the renderer (Compose MP has no faceted-width selection).
     *
     * @see SvgInitialValues.FONT_STRETCH
     * @see ResolvedStyle.fontStretch
     */
    val fontStretch: FontStretch? = null,
    /**
     * Small-caps selection (`font-variant`, the supported subset). **Inherited.** Initial:
     * [FontVariant.NORMAL].
     *
     * `null` means unset — the value propagates from the parent through the
     * cascade. **NOT seeded in [INITIAL]** (the [visibility]/[textDecoration]
     * null-propagation precedent): the resolved boundary
     * ([ResolvedStyle.fontVariant]) defaults `null` → [FontVariant.NORMAL] via
     * [SvgInitialValues.FONT_VARIANT], so unset nodes preserve copy-on-write
     * identity.
     *
     * **Known limitation — plumb-only, NOT rendered:** parsed and cascaded but never
     * reaches the renderer (no OpenType small-caps control in Compose MP).
     *
     * @see SvgInitialValues.FONT_VARIANT
     * @see ResolvedStyle.fontVariant
     */
    val fontVariant: FontVariant? = null,
    /**
     * Kerning control (`font-kerning`). **Inherited.** Initial:
     * [FontKerning.AUTO].
     *
     * `null` means unset — the value propagates from the parent through the
     * cascade. **NOT seeded in [INITIAL]** (the [visibility]/[textDecoration]
     * null-propagation precedent): the resolved boundary
     * ([ResolvedStyle.fontKerning]) defaults `null` → [FontKerning.AUTO] via
     * [SvgInitialValues.FONT_KERNING], so unset nodes preserve copy-on-write
     * identity.
     *
     * **Known limitation — plumb-only, NOT rendered:** parsed and cascaded but never
     * reaches the renderer (can't disable Skia kerning via Compose MP).
     *
     * @see SvgInitialValues.FONT_KERNING
     * @see ResolvedStyle.fontKerning
     */
    val fontKerning: FontKerning? = null,
    /** Text chunk anchoring (`text-anchor`). Inherited. Initial: [TextAnchor.START]. */
    val textAnchor: TextAnchor? = null,
    /**
     * Decoration lines (`text-decoration`). **Inherited.**
     *
     * `null` means unset — the value propagates from the parent through the
     * cascade, preserving copy-on-write identity for nodes that never touch
     * this property (the [Visibility] precedent: only explicit
     * [Visibility.Hidden]/[Visibility.Visible] values travel through the cascade,
     * and `text-decoration` follows the same pattern).
     *
     * **NOT seeded in [INITIAL]** — unlike most inherited fields, this field
     * remains `null` in [INITIAL]. The resolved boundary ([ResolvedStyle]) defaults
     * `null` → [TextDecoration.NONE] via [SvgInitialValues.TEXT_DECORATION], so
     * rendering is correct while unset nodes pay no rebuild cost.
     *
     * @see SvgInitialValues.TEXT_DECORATION
     * @see com.parsleyj.vektor.core.projection.ResolvedTextStyle.textDecoration
     */
    val textDecoration: TextDecoration? = null,
    /**
     * Additional inter-character spacing in user units (`letter-spacing`).
     * **Inherited.** Initial: `0f` (`normal`).
     *
     * Carries a resolved user-unit scalar — `normal` lowers to `0f` at parse
     * time, so this field never carries a keyword. Negative values are valid
     * (tighten inter-character gaps). `null` means unset; the value propagates
     * from the parent through the cascade.
     *
     * **Seeded in [INITIAL]** as `0f` — the [fontSize] precedent, NOT the
     * [textDecoration]/[visibility] null-propagation pattern: letter-spacing has a
     * clean non-null `0f` initial, so the cascade root carries it directly rather
     * than relying on the resolved-boundary default.
     *
     * @see SvgInitialValues.LETTER_SPACING
     * @see com.parsleyj.vektor.core.projection.ResolvedTextStyle.letterSpacing
     */
    val letterSpacing: Float? = null,
    /**
     * Additional inter-word spacing in user units (`word-spacing`).
     * **Inherited.** Initial: `0f` (`normal`).
     *
     * Carries a resolved user-unit scalar — `normal` lowers to `0f` at parse
     * time, so this field never carries a keyword. Negative values are valid
     * (tighten the gaps at space characters). `null` means unset; the value
     * propagates from the parent through the cascade.
     *
     * **Seeded in [INITIAL]** as `0f` — the [fontSize]/[letterSpacing]
     * precedent, NOT the [textDecoration]/[visibility] null-propagation
     * pattern: word-spacing has a clean non-null `0f` initial, so the cascade
     * root carries it directly rather than relying on the resolved-boundary
     * default.
     *
     * @see SvgInitialValues.WORD_SPACING
     * @see com.parsleyj.vektor.core.projection.ResolvedTextStyle.wordSpacing
     */
    val wordSpacing: Float? = null,
    /**
     * Dominant-baseline raise/lower for this element (`baseline-shift`).
     * NOT inherited — only the element's own authored value is used; parent values
     * never propagate to children through the cascade.
     *
     * `null` means unset. The resolved default ([BaselineShift.Baseline] — no shift)
     * is applied at the resolved boundary ([ResolvedStyle.baselineShift]), not here,
     * matching the [display]/[transformOrigin] null-is-unset convention for
     * non-inherited properties.
     *
     * @see SvgInitialValues.BASELINE_SHIFT
     * @see ResolvedStyle.baselineShift
     */
    val baselineShift: BaselineShift? = null,
    /**
     * Blend operator against the backdrop (`mix-blend-mode`). NOT inherited —
     * only the element's own authored value is used; parent values never
     * propagate to children through the cascade.
     *
     * **CSS-only:** has NO presentation-attribute form — honoured only via
     * `style=""`/CSS, never as a bare `mix-blend-mode="..."` attribute.
     *
     * `null` means unset. The resolved default ([BlendMode.Normal] — no
     * blending) is applied at the resolved boundary ([ResolvedStyle.mixBlendMode]),
     * not here, matching the [baselineShift]/[transformOrigin] null-is-unset
     * convention for non-inherited properties. **NOT seeded in [INITIAL].**
     *
     * @see SvgInitialValues.MIX_BLEND_MODE
     * @see ResolvedStyle.mixBlendMode
     */
    val mixBlendMode: BlendMode? = null,
    /**
     * Whether this element isolates its descendants' blending (`isolation`).
     * NOT inherited — only the element's own authored value is used; parent
     * values never propagate to children through the cascade.
     *
     * **CSS-only:** has NO presentation-attribute form — honoured only via
     * `style=""`/CSS, never as a bare `isolation="..."` attribute.
     *
     * `null` means unset. The resolved default ([Isolation.AUTO]) is applied at
     * the resolved boundary ([ResolvedStyle.isolation]), not here, matching the
     * [baselineShift]/[transformOrigin] null-is-unset convention for
     * non-inherited properties. **NOT seeded in [INITIAL].**
     *
     * @see SvgInitialValues.ISOLATION
     * @see ResolvedStyle.isolation
     */
    val isolation: Isolation? = null,
    /**
     * How a viewport-establishing element clips overflowing content
     * (`overflow`). NOT inherited — only the element's own authored value is
     * used; parent values never propagate to children through the cascade.
     *
     * **Presentation attribute** (NOT CSS-only, unlike [mixBlendMode]/
     * [isolation]): honoured both as a bare `overflow="..."` attribute and via
     * `style=""`/CSS.
     *
     * `null` means unset. The resolved default ([Overflow.HIDDEN] — the SVG UA
     * viewport default, which CLIPS) is applied at the resolved boundary
     * ([ResolvedStyle.overflow]), not here, matching the [baselineShift]/
     * [mixBlendMode] null-is-unset convention for non-inherited properties.
     * **NOT seeded in [INITIAL].**
     *
     * **Currently** only `<symbol>` viewport instances honour this. `auto`/
     * `scroll`/unset all clip; only explicit [Overflow.VISIBLE] suppresses
     * the viewport clip.
     *
     * @see SvgInitialValues.OVERFLOW
     * @see ResolvedStyle.overflow
     */
    val overflow: Overflow? = null,
    /** Box generation (`display`). NOT inherited. Initial: [Display.Inline]. */
    val display: Display? = null,
    /** Content visibility (`visibility`). Inherited. Initial: [Visibility.Visible]. */
    val visibility: Visibility? = null,
    /**
     * Paint sequence for fill/stroke/markers (`paint-order`). **Inherited.**
     * Initial: the canonical order `FILL, STROKE, MARKERS`.
     *
     * An ordered [ImmutableList] of [PaintOrderSlot] (a 3-permutation). `null`
     * means unset — the value propagates from the parent through the cascade.
     * **NOT seeded in [INITIAL]** (the [visibility]/[textDecoration]
     * null-propagation precedent, chosen here for a list value to avoid
     * copy-on-write fixture churn): the resolved boundary
     * ([ResolvedStyle.paintOrder]) defaults `null` → the canonical order via
     * [SvgInitialValues.PAINT_ORDER], so unset nodes preserve copy-on-write
     * identity.
     *
     * The [PaintOrderSlot.MARKERS] position is honoured: when it precedes both
     * FILL and STROKE, marker instances are drawn before the shape in the
     * synthesised [Container]'s child list (see ADR-0016).
     *
     * @see SvgInitialValues.PAINT_ORDER
     * @see ResolvedStyle.paintOrder
     */
    val paintOrder: ImmutableList<PaintOrderSlot>? = null,
    /**
     * Start-vertex marker reference (`marker-start`, issue #185): the bare
     * fragment id of a `<marker>` (the `url(#id)` form, `#`-stripped), or `null`
     * for none/unset. **Inherited** (replacement) — a marker reference propagates
     * to descendants through the cascade like [paintOrder].
     *
     * `null` means unset — the value propagates from the parent. **NOT seeded in
     * [INITIAL]** (the [paintOrder]/[visibility] null-propagation precedent): the
     * SVG initial is `none`, which has no non-null encoding, so unset nodes
     * preserve copy-on-write identity. The resolved boundary
     * ([ResolvedStyle.markerStart]) passes it through nullable, like [clipPath].
     *
     * **Gotcha:** stored as a bare fragment id (`String?`), NOT a sum type like
     * [clipPath]/[filter]/[mask]. The `none` keyword and a missing attribute both
     * map to `null`; there is no explicit-none vs unset distinction at this scope.
     *
     * @see markerMid
     * @see markerEnd
     */
    val markerStart: String? = null,
    /**
     * Mid-vertex marker reference (`marker-mid`, issue #185): the bare fragment id
     * of a `<marker>` painted at every interior vertex, or `null` for none/unset.
     * **Inherited** (replacement), **NOT seeded in [INITIAL]** — see [markerStart]
     * for the full contract and gotchas.
     *
     * @see markerStart
     * @see markerEnd
     */
    val markerMid: String? = null,
    /**
     * End-vertex marker reference (`marker-end`, issue #185): the bare fragment id
     * of a `<marker>` painted at the final vertex, or `null` for none/unset.
     * **Inherited** (replacement), **NOT seeded in [INITIAL]** — see [markerStart]
     * for the full contract and gotchas.
     *
     * @see markerStart
     * @see markerMid
     */
    val markerEnd: String? = null,
    /** Raster resampling hint (`image-rendering`). Inherited. Initial: [ImageRendering.Smooth]. */
    val imageRendering: ImageRendering? = null,
    /** Shape edge antialiasing hint (`shape-rendering`). Inherited. Initial: [ShapeRendering.GeometricPrecision]. */
    val shapeRendering: ShapeRendering? = null,
    /**
     * Pivot point for the element's `transform` (`transform-origin`), or
     * `null` for unset. NOT inherited — the cascade resolves it own-only
     * (like [clipPath]).
     *
     * `null` IS the SVG initial value (`0 0`): unlike most fields, it is
     * NOT seeded in [INITIAL] — there is no non-null encoding of "default
     * pivot at the canvas origin", following the [clipPath] / [filter]
     * null-is-initial convention.
     *
     * **Gotcha:** pivot coordinates resolve against the SVG viewport viewBox
     * (SVG2 `transform-box: view-box`), not the element's bounding box. See
     * [TransformOrigin] and ADR-0006.
     */
    val transformOrigin: TransformOrigin? = null,
    /**
     * Base writing direction for text (`direction`). **Inherited.** Initial:
     * [Direction.LTR].
     *
     * `null` means unset — the value propagates from the parent through the
     * cascade. **NOT seeded in [INITIAL]** (the [visibility]/[textDecoration]
     * null-propagation precedent): the resolved boundary
     * ([ResolvedStyle.direction]) defaults `null` → [Direction.LTR] via
     * [SvgInitialValues.DIRECTION], so unset nodes preserve copy-on-write
     * identity.
     *
     * **Presentation attribute** (honoured as a bare `direction="..."` attribute
     * AND via `style=""`/CSS). Render-affecting: threaded onto the text run and
     * honored at draw time (the measure `layoutDirection` + the RTL `text-anchor`
     * reference flip).
     *
     * @see SvgInitialValues.DIRECTION
     * @see ResolvedStyle.direction
     */
    val direction: Direction? = null,
    /**
     * The block-flow direction of text layout (`writing-mode`, issue #205).
     * **Inherited.** `null` → [WritingMode.HORIZONTAL_TB] via [ResolvedStyle].
     */
    val writingMode: WritingMode? = null,
    /**
     * Which font baseline the pen anchors (`dominant-baseline`, issue #195).
     * **Inherited.** `null` → [DominantBaseline.AUTO] via [ResolvedStyle].
     */
    val dominantBaseline: DominantBaseline? = null,
    /**
     * Which of THIS run's baselines aligns to the parent's dominant baseline
     * (`alignment-baseline`, issue #195). **Not inherited.** `null` →
     * [AlignmentBaseline.BASELINE] via [ResolvedStyle].
     */
    val alignmentBaseline: AlignmentBaseline? = null,
    /**
     * Bidi participation relative to [direction] (`unicode-bidi`). NOT inherited
     * — only the element's own authored value is used; parent values never
     * propagate to children through the cascade. Initial: [UnicodeBidi.NORMAL].
     *
     * `null` means unset. The resolved default ([UnicodeBidi.NORMAL]) is applied
     * at the resolved boundary ([ResolvedStyle.unicodeBidi]), not here, matching
     * the [baselineShift] null-is-unset convention for non-inherited properties.
     * **NOT seeded in [INITIAL].**
     *
     * **Presentation attribute** (NOT CSS-only, unlike [mixBlendMode]/[isolation]):
     * honoured both as a bare `unicode-bidi="..."` attribute and via `style=""`/CSS.
     *
     * **Currently** only `normal`/`embed`/`bidi-override` are carried; the
     * deferred `isolate`/`isolate-override`/`plaintext` keywords parse to `null`
     * (unset). See [UnicodeBidi].
     *
     * @see SvgInitialValues.UNICODE_BIDI
     * @see ResolvedStyle.unicodeBidi
     */
    val unicodeBidi: UnicodeBidi? = null,
    /**
     * Vector effect (`vector-effect`, issue #226). NOT inherited — only the
     * element's own authored value is used; parent values never propagate to
     * children through the cascade. Initial: [VectorEffect.None].
     *
     * `null` means unset. The resolved default ([VectorEffect.None]) is applied
     * at the resolved boundary ([ResolvedStyle.vectorEffect]), not here, matching
     * the [baselineShift]/[mixBlendMode] null-is-unset convention for
     * non-inherited properties. **NOT seeded in [INITIAL].**
     *
     * **Currently** only `non-scaling-stroke` + `none` (see [VectorEffect]).
     *
     * @see SvgInitialValues.VECTOR_EFFECT
     * @see ResolvedStyle.vectorEffect
     */
    val vectorEffect: VectorEffect? = null,
    /**
     * Viewport background fill (`viewport-fill`, issue #227). A [Paint] painting
     * the viewport rectangle of a viewport-establishing element before its
     * content, or `null` for none/unset. NOT inherited — the cascade resolves it
     * own-only (like [filter]).
     *
     * Initial: `null` BY DESIGN (the `none` value) — "no viewport fill" has no
     * non-null encoding, following the [clipPath]/[filter] null-is-initial
     * convention. The resolved boundary ([ResolvedStyle.viewportFill]) stays
     * nullable; there is NO [SvgInitialValues] constant. **NOT seeded in [INITIAL].**
     *
     * @see ResolvedStyle.viewportFill
     */
    val viewportFill: Paint? = null,
    /**
     * Viewport background alpha multiplier (`viewport-fill-opacity`, issue #227),
     * applied to [viewportFill]. NOT inherited — the cascade resolves it own-only
     * (like [filter]). Initial: 1.
     *
     * `null` means unset. The resolved default (`1f`) is applied at the resolved
     * boundary ([ResolvedStyle.viewportFillOpacity]) via
     * [SvgInitialValues.VIEWPORT_FILL_OPACITY], matching the [fillOpacity]
     * non-null-initial convention. **NOT seeded in [INITIAL].**
     *
     * @see SvgInitialValues.VIEWPORT_FILL_OPACITY
     * @see ResolvedStyle.viewportFillOpacity
     */
    val viewportFillOpacity: Float? = null,
) {
    /** Holds [INITIAL], the SVG initial value for every presentation attribute. */
    public companion object {
        /**
         * The SVG initial values for every presentation attribute, with
         * every field non-null. Built from [SvgInitialValues] — fall back
         * to those non-null constants directly when the type system needs
         * a guaranteed value (this `Style`'s fields are typed nullable).
         *
         * Serves two roles: (1) it seeds the cascade root — the top-down
         * walk starts here so every field has a defined value before
         * descending into the document tree; (2) it supplies the fallback
         * for fields that are still `null` on a node after the cascade
         * (e.g. in stage-isolation tests that skip [CascadeStyle]).
         */
        public val INITIAL: Style =
            Style(
                fill = SvgInitialValues.FILL,
                stroke = SvgInitialValues.STROKE,
                strokeWidth = SvgInitialValues.STROKE_WIDTH,
                strokeLineCap = SvgInitialValues.STROKE_LINE_CAP,
                strokeLineJoin = SvgInitialValues.STROKE_LINE_JOIN,
                strokeMiterLimit = SvgInitialValues.STROKE_MITER_LIMIT,
                strokeDashArray = SvgInitialValues.STROKE_DASH_ARRAY,
                strokeDashOffset = SvgInitialValues.STROKE_DASH_OFFSET,
                fillOpacity = SvgInitialValues.FILL_OPACITY,
                strokeOpacity = SvgInitialValues.STROKE_OPACITY,
                opacity = SvgInitialValues.OPACITY,
                fillRule = SvgInitialValues.FILL_RULE,
                color = SvgInitialValues.COLOR,
                // clipPath stays null BY DESIGN: null IS the concrete initial
                // value ("none") — one exception to the all-non-null
                // convention, because "no clip" has no non-null encoding.
                // fontFamily is the second (UA default face); filter is the
                // third (null = "no filter", which has no non-null encoding).
                clipRule = SvgInitialValues.CLIP_RULE,
                fontSize = SvgInitialValues.FONT_SIZE,
                fontWeight = SvgInitialValues.FONT_WEIGHT,
                fontStyle = SvgInitialValues.FONT_STYLE,
                textAnchor = SvgInitialValues.TEXT_ANCHOR,
                // text-decoration is inherited but NOT seeded in INITIAL (the
                // visibility precedent): null propagates through the cascade so unset
                // nodes preserve CoW identity. ResolvedStyle.textDecoration defaults
                // null → NONE at the resolved boundary, so rendering is correct.
                // letter-spacing IS seeded here (the fontSize precedent, NOT the
                // text-decoration null-propagation one): it has a clean non-null 0f
                // initial, so the cascade root carries it directly.
                letterSpacing = SvgInitialValues.LETTER_SPACING,
                // word-spacing IS seeded here (the fontSize/letter-spacing precedent):
                // it has a clean non-null 0f initial, so the cascade root carries it
                // directly.
                wordSpacing = SvgInitialValues.WORD_SPACING,
                // baseline-shift is NOT inherited and NOT seeded here (the
                // transform-origin precedent): own-value-only travels through the
                // cascade, null = unset. ResolvedStyle.baselineShift defaults
                // null → BaselineShift.Baseline at the resolved boundary.
                display = SvgInitialValues.DISPLAY,
                // visibility is inherited but NOT seeded in INITIAL: null propagates
                // through ?:, so only explicit Hidden/Visible values travel through the
                // cascade.  ResolvedStyle.visibility still defaults null to Visible at
                // projection time, so the initial rendering behaviour is correct.
                // Not seeding here preserves CoW identity for nodes whose fullStyle
                // omits visibility (the most common case — no rebuild for "unset" nodes).
                // paint-order is inherited but NOT seeded in INITIAL either (the
                // visibility/text-decoration null-propagation precedent, chosen for this
                // list value to avoid CoW fixture churn): null propagates through ?:, so
                // only explicit orderings travel through the cascade. ResolvedStyle.paintOrder
                // defaults null → SvgInitialValues.PAINT_ORDER (FILL, STROKE, MARKERS) at the
                // resolved boundary, so the initial paint sequence is correct.
                // direction is inherited but NOT seeded in INITIAL (the
                // visibility/text-decoration null-propagation precedent): null propagates
                // through the cascade so unset nodes preserve CoW identity.
                // ResolvedStyle.direction defaults null → Direction.LTR at the resolved boundary.
                // unicode-bidi is NOT inherited and NOT seeded here (the baseline-shift
                // precedent): own-value-only travels through the cascade, null = unset.
                // ResolvedStyle.unicodeBidi defaults null → UnicodeBidi.NORMAL at the resolved boundary.
            )
    }
}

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
    val COLOR: Color.Resolved = Color.Resolved(0f, 0f, 0f, 1f)

    /** Initial `fill`: solid black. */
    val FILL: Paint = Paint.Solid(COLOR)

    /** Initial `stroke`: not stroked. */
    val STROKE: Paint = Paint.None

    /** Initial `stroke-width`: 1 user unit. */
    const val STROKE_WIDTH: Float = 1f

    /** Initial `stroke-linecap`. */
    val STROKE_LINE_CAP: StrokeLineCap = StrokeLineCap.Butt

    /** Initial `stroke-linejoin`. */
    val STROKE_LINE_JOIN: StrokeLineJoin = StrokeLineJoin.Miter

    /** Initial `stroke-miterlimit`. */
    const val STROKE_MITER_LIMIT: Float = 4f

    /** Initial `stroke-dasharray`: empty (solid stroke). */
    val STROKE_DASH_ARRAY: ImmutableList<Float> = persistentListOf()

    /** Initial `stroke-dashoffset`. */
    const val STROKE_DASH_OFFSET: Float = 0f

    /** Initial `fill-opacity`. */
    const val FILL_OPACITY: Float = 1f

    /** Initial `stroke-opacity`. */
    const val STROKE_OPACITY: Float = 1f

    /** Initial `opacity`. */
    const val OPACITY: Float = 1f

    /** Initial `fill-rule`. */
    val FILL_RULE: FillRule = FillRule.NonZero

    /** Initial `clip-rule`. */
    val CLIP_RULE: FillRule = FillRule.NonZero

    /** Initial `font-size`: 16 user units (the SVG/CSS `medium`). */
    const val FONT_SIZE: Float = 16f

    /** Initial `font-weight`: 400 (`normal`). */
    const val FONT_WEIGHT: Int = 400

    /** Initial `font-style`. */
    val FONT_STYLE: FontStyle = FontStyle.NORMAL

    /** Initial `font-stretch`: [FontStretch.Normal] — 100% width. */
    val FONT_STRETCH: FontStretch = FontStretch.Normal

    /** Initial `font-variant`: [FontVariant.NORMAL] — no small-caps. */
    val FONT_VARIANT: FontVariant = FontVariant.NORMAL

    /** Initial `font-kerning`: [FontKerning.AUTO]. */
    val FONT_KERNING: FontKerning = FontKerning.AUTO

    /** Initial `text-anchor`. */
    val TEXT_ANCHOR: TextAnchor = TextAnchor.START

    /** Initial `text-decoration`: no lines. */
    val TEXT_DECORATION: TextDecoration = TextDecoration.NONE

    /** Initial `letter-spacing`: `0f` user units — the resolved form of `normal`. */
    const val LETTER_SPACING: Float = 0f

    /** Initial `word-spacing`: `0f` user units — the resolved form of `normal`. */
    const val WORD_SPACING: Float = 0f

    /** Initial `baseline-shift`: [BaselineShift.Baseline] — no shift. */
    val BASELINE_SHIFT: BaselineShift = BaselineShift.Baseline

    /** Initial `mix-blend-mode`: [BlendMode.Normal] — plain source-over, no blending. */
    val MIX_BLEND_MODE: BlendMode = BlendMode.Normal

    /** Initial `isolation`: [Isolation.AUTO]. */
    val ISOLATION: Isolation = Isolation.AUTO

    /**
     * Initial `overflow`: [Overflow.HIDDEN] — the SVG user-agent viewport
     * default, which CLIPS. NOTE: this is the SVG UA default, NOT the CSS
     * property initial (`visible`); SVG's UA stylesheet sets `overflow:hidden`
     * on viewport-establishing elements, so unset viewports clip.
     */
    val OVERFLOW: Overflow = Overflow.HIDDEN

    /** Initial `display`. */
    val DISPLAY: Display = Display.Inline

    /** Initial `visibility`: [Visibility.Visible]. */
    val VISIBILITY: Visibility = Visibility.Visible

    /** Initial `paint-order`: the canonical `FILL, STROKE, MARKERS` sequence. */
    val PAINT_ORDER: ImmutableList<PaintOrderSlot> =
        persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS)

    /** Initial `image-rendering`: [ImageRendering.Smooth]. */
    val IMAGE_RENDERING: ImageRendering = ImageRendering.Smooth

    /** Initial `shape-rendering`: [ShapeRendering.GeometricPrecision]. */
    val SHAPE_RENDERING: ShapeRendering = ShapeRendering.GeometricPrecision

    /** Initial `direction`: [Direction.LTR] — left-to-right base writing direction. */
    val DIRECTION: Direction = Direction.LTR

    /** Initial `unicode-bidi`: [UnicodeBidi.NORMAL] — default bidi participation. */
    val UNICODE_BIDI: UnicodeBidi = UnicodeBidi.NORMAL

    /** Initial `vector-effect`: [VectorEffect.None] — no effect. */
    val VECTOR_EFFECT: VectorEffect = VectorEffect.None

    /**
     * Initial `viewport-fill-opacity`: 1 (fully opaque). Note there is NO
     * `VIEWPORT_FILL` constant — `viewport-fill`'s initial is `none`, encoded
     * as `null` (the [Style.viewportFill] / [ResolvedStyle.viewportFill]
     * nullable-by-design path), so it needs no non-null seed.
     */
    const val VIEWPORT_FILL_OPACITY: Float = 1f
}
