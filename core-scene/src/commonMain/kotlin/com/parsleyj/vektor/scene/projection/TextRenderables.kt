package com.parsleyj.vektor.scene.projection

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.paint.ResolvedStroke
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.internal.domain.TextBounds
import com.parsleyj.vektor.scene.projection.internal.domain.estimatedTextBounds
import com.parsleyj.vektor.document.style.AlignmentBaseline
import com.parsleyj.vektor.document.style.Direction
import com.parsleyj.vektor.document.style.DominantBaseline
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.LengthAdjust
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.TextAnchor
import com.parsleyj.vektor.document.style.UnicodeBidi
import com.parsleyj.vektor.document.style.WritingMode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

// Text renderables (split from Renderable.kt): the TextLike variant
// and the flattened run/style model the renderer lays out glyphs from.

/**
 * One `textLength` group: the exact advance the group's runs
 * must occupy and how the delta vs the natural advance is absorbed.
 */
public data class TextLengthGroup(
    /** Target advance in user units (resolved `textLength`). */
    val targetLength: Float,
    /** Spacing-only vs spacing-and-glyph-scaling absorption. */
    val adjust: LengthAdjust,
)

/**
 * Text content projected from a `<text>` source node.
 *
 * [localBounds] is the generous, GLYPH-LESS core estimate for layers
 * and culling, computed ONCE by the projector at construction (core
 * cannot measure glyphs — the rendering adapter may re-measure at draw
 * time). It is not the text's bounding box: bounding-box units, slots
 * and hit tests use a closer estimate of the letters. [anchor]
 * is the pen origin ([SvgText.x]/[SvgText.y], a BASELINE point); [runs]
 * flatten the tspan tree in document order with per-run pen controls
 * and fully-resolved styles. [textAnchor] anchors the first text chunk;
 * runs that reset the pen absolutely start new chunks anchored by
 * their own style's anchor.
 *
 * @property opacity composed element alpha multiplier (default `1`).
 */
public data class TextLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    /**
     * The `textLength` adjustment groups of this element, indexed
     * by [ResolvedTextRun.lengthGroup]. Empty for text without `textLength`.
     */
    val lengthGroups: ImmutableList<TextLengthGroup> = persistentListOf(),
    val anchor: Point,
    val runs: ImmutableList<ResolvedTextRun>,
    val textAnchor: TextAnchor,
    /**
     * Resolved `writing-mode` of the `<text>` element:
     * vertical modes stack glyphs down the block axis at draw time.
     */
    val writingMode: WritingMode = WritingMode.HORIZONTAL_TB,
    /**
     * Generous glyph-less estimate, computed once at projection (core
     * cannot measure glyphs; the rendering adapter may re-measure
     * at draw time). It is meant to hold everything the text paints and
     * is often much larger, to both sides of the start of each line. It includes
     * the outlines of the letters.
     */
    override val localBounds: Rect,
    val opacity: Float = 1f,
    /** Resolved `clip-path` region in node-local space; `null` = unclipped. */
    val clip: ClipDefinition? = null,
) : Renderable {
    /** [TextBounds.geometry] of this text: what bounding-box units, slots and hit tests measure. */
    @InternalVektorApi
    public val geometryBox: Rect? by lazy(mode = LazyThreadSafetyMode.PUBLICATION) {
        estimatedTextBounds(
            anchor = anchor,
            runs = runs,
            lengthGroups = lengthGroups,
            writingMode = writingMode,
        ).geometry
    }
}

/**
 * The resolved geometry a `<textPath>` run is laid along: the referenced
 * path's geometry baked into the projected text model so the renderer can
 * place glyphs without document access.
 *
 * The text-flattening stage resolves `<textPath href="#id">` against the
 * document during projection (where the id-map lives), pulls the referenced
 * `<path>`'s [PathData], and captures the transform that maps that path's
 * local coordinates into the `<text>` element's local space as
 * [pathTransform] (the referenced path's own `transform`, about its
 * `transform-origin`). [startOffset] is the along-path distance to
 * the first glyph, carried unresolved as a [Length] so a `%` value resolves
 * against the path's total length at layout time.
 *
 * @property path the referenced path's geometry, in the path element's
 *   local coordinate space.
 * @property pathTransform maps [path]-local coordinates into the `<text>`
 *   element's local space (referenced-path transform composed in).
 * @property startOffset along-path distance to the first glyph, measured
 *   after [pathTransform]; `%` resolves against the total length there.
 */
public data class TextPathPlacement(
    val path: PathData,
    val pathTransform: Affine,
    val startOffset: Length,
)

/**
 * One flattened text run: [content] plus the pen controls inherited
 * from its tspan chain — an optional ABSOLUTE reset ([x]/[y], starts
 * a new anchor chunk) and the relative [dx]/[dy] shift applied before
 * the run — and the [style] the renderer draws it with.
 */
public data class ResolvedTextRun(
    val content: String,
    val x: Float? = null,
    val y: Float? = null,
    val dx: Float = 0f,
    val dy: Float = 0f,
    /**
     * Cumulative `baseline-shift` for this run in user units, upward-positive.
     * Zero means no shift. This is the SUM of all ancestor tspan shifts resolved
     * against each tspan's own font-size — the renderer places the run at
     * `penY − baselineShift` (SVG Y grows downward; upward-positive subtracts).
     *
     * This is a pen geometry offset, NOT a glyph-style attribute: it shifts
     * where the run is placed on the canvas but does not alter font metrics,
     * horizontal advance, or any field in [ResolvedTextStyle]. The running
     * pen-Y after this run is also unaffected — the shift applies only to
     * the placed run, not to subsequent runs.
     */
    val baselineShift: Float = 0f,
    val style: ResolvedTextStyle,
    /**
     * Resolved `<textPath>` placement for this run; `null` (the default) =
     * the run is laid along the straight `<text>` baseline (the existing
     * behaviour for every non-textPath run). When non-null, the renderer
     * lays the run's glyphs along [TextPathPlacement.path] instead of along
     * the pen baseline. The runs of one `<textPath>` hold the same instance.
     *
     * Defaulted so all pre-existing `ResolvedTextRun(...)` / `copy` call sites
     * remain source-compatible (mirrors the defaulted [direction]/[unicodeBidi]
     * fields on [ResolvedTextStyle]).
     */
    val textPath: TextPathPlacement? = null,
    /**
     * Per-character rotation in degrees clockwise (SVG `rotate`),
     * applied by the renderer about the run's pen point. `null` (the default)
     * = no rotation. Non-null only on runs emitted by the flattener's
     * per-character mode, where each run is a single grapheme; rotation does
     * not affect the pen advance (SVG 1.1 §10.5).
     */
    val rotate: Float? = null,
    /**
     * Index into [TextLike.lengthGroups] when this run participates in a
     * `textLength` adjustment; `null` = natural advance. Only
     * set on runs emitted by the flattener's per-character mode.
     */
    val lengthGroup: Int? = null,
    /**
     * The inline `<a>` hyperlink target this run's source
     * [com.parsleyj.vektor.document.model.SvgTextRun.Tspan.href] carries,
     * or `null` for a run that is not (or does not yet
     * retain) an inline anchor target. The Compose adapter's
     * link-activation collector (`collectLinks` in `vektor-compose`)
     * reads this field; the activation REGION for a linked run is the
     * enclosing [TextLike.localBounds], of which only the estimated box
     * of the text's letters takes taps (core cannot measure glyphs,
     * so per-run/per-glyph precision is not resolved here; see
     * `collectLinks`'s KDoc for the known coarse-granularity
     * limitation).
     */
    val href: String? = null,
)

/**
 * A run's fully-cascaded text style: no nulls except [fontFamily]
 * (`null` = the platform default face) and [stroke] (`null` = no outline).
 *
 * @property fontFamily declared `font-family` list as written; resolved at draw time (ADR-0026).
 * @property fontSize resolved font size in user units.
 * @property fontWeight resolved numeric font weight (100–900).
 * @property fontStyle resolved slant.
 * @property textAnchor resolved text-chunk anchoring.
 */
public data class ResolvedTextStyle(
    val fontFamily: String?,
    val fontSize: Float,
    val fontWeight: Int,
    val fontStyle: FontStyle,
    val textAnchor: TextAnchor,
    /**
     * The lines along this run (`text-decoration`), each with the paints of the
     * element that declares it. Defaults to no lines.
     */
    val textDecoration: ResolvedTextDecoration = ResolvedTextDecoration.NONE,
    /**
     * Resolved `dominant-baseline` for this run: which font
     * baseline the pen's `y` anchors. The renderer approximates the named
     * baselines from measured ascent/descent (no full baseline table on
     * Compose — documented approximation). Defaulted for source compatibility.
     */
    val dominantBaseline: DominantBaseline = DominantBaseline.AUTO,
    /**
     * Resolved `alignment-baseline` for this run: which of THIS
     * run's baselines aligns to the pen. [AlignmentBaseline.BASELINE] defers
     * to [dominantBaseline]. Defaulted for source compatibility.
     */
    val alignmentBaseline: AlignmentBaseline = AlignmentBaseline.BASELINE,
    /**
     * Resolved inter-character spacing in user units for this run (`letter-spacing`).
     * Defaults to `0f` (the `normal` initial). Negative values tighten gaps.
     *
     * The renderer maps this onto Compose `TextStyle.letterSpacing` as `.sp` at
     * `Density(1f)`, so 1 user unit == 1 sp == 1 layout pixel at the measure density.
     * The spacing is absorbed into the run's total measured advance.
     *
     * **Gotcha:** Compose adds the spacing after EVERY glyph, including the LAST one
     * in the run (trailing-space inclusion). This inflates the measured run width by
     * one `letterSpacing` unit beyond the final glyph's ink, which shifts
     * MIDDLE/END-anchored chunks leftward (known limitation).
     */
    val letterSpacing: Float = 0f,
    /**
     * Resolved inter-word spacing in user units for this run (`word-spacing`).
     * Defaults to `0f` (the `normal` initial). Negative values tighten the gaps
     * at space characters.
     *
     * The renderer applies this as a per-space `SpanStyle` letter-spacing bump
     * over each ` ` (U+0020) code point in the run, so only the gaps at spaces
     * widen — unlike `letter-spacing`, which widens every inter-glyph gap.
     *
     * **Gotcha:** the per-space `SpanStyle` covers the space glyph itself, so a
     * TRAILING space in a run carries the bump too (trailing-inclusion), which
     * inflates the measured run width by one `wordSpacing` unit beyond the final
     * visible ink — the same anchor/bbox skew the `letterSpacing` trailing
     * gotcha describes.
     */
    val wordSpacing: Float = 0f,
    /**
     * Resolved base writing [Direction] for this run (`direction`).
     * Defaults to [Direction.LTR] (the `ltr` initial) so pre-existing
     * `ResolvedTextStyle(...)` / `copy` call sites remain source-compatible.
     *
     * Carried from the cascaded/inherited `direction`. Render-affecting: the
     * renderer flips the measure `layoutDirection` to RTL and mirrors the
     * `text-anchor` reference edge when this is [Direction.RTL].
     */
    val direction: Direction = Direction.LTR,
    /**
     * Resolved [UnicodeBidi] participation for this run (`unicode-bidi`).
     * Defaults to [UnicodeBidi.NORMAL] (the `normal` initial) so pre-existing
     * `ResolvedTextStyle(...)` / `copy` call sites remain source-compatible.
     *
     * Carried from the OWN-only cascaded `unicode-bidi`. Currently honors only the
     * `normal`/`embed`/`bidi-override` subset (best-effort given Compose's
     * paragraph-level bidi); see [UnicodeBidi].
     */
    val unicodeBidi: UnicodeBidi = UnicodeBidi.NORMAL,
    /**
     * What the inside of the letters is painted with. A gradient or pattern in bounding-box
     * units spans the estimated box of the whole `<text>`, not that of the run
     * ([ResolvedPaint.Gradient.boundingBox]).
     */
    val fill: ResolvedPaint,
    /**
     * Per-run paint suppression from `visibility:hidden`; `false` = this
     * run is not drawn. The run's contribution to [TextLike.localBounds]
     * is computed regardless — geometry is retained even when not painted.
     * Default `true` (painted).
     */
    val visible: Boolean = true,
    /** The outline of the letters; `null` = none. */
    val stroke: ResolvedStroke? = null,
    /** Whether [fill] or [stroke] is painted first; text has no markers. */
    val paintOrder: ImmutableList<PaintOrderSlot> =
        persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS),
)

/**
 * The lines along a run of text and what paints each of them; `null` for a line that is not drawn.
 *
 * @property underline the line under the text.
 * @property overline the line over the text.
 * @property lineThrough the line through the text.
 */
public data class ResolvedTextDecoration(
    val underline: TextLinePaint?,
    val overline: TextLinePaint?,
    val lineThrough: TextLinePaint?,
) {
    /** The paints of all lines that are drawn. */
    public val paints: List<TextLinePaint> get() = listOfNotNull(underline, overline, lineThrough)

    /** The value of a run without lines. */
    public companion object {
        /** No lines. */
        public val NONE: ResolvedTextDecoration =
            ResolvedTextDecoration(underline = null, overline = null, lineThrough = null)
    }
}

/**
 * What fills and outlines the letters of a run of text or a line along them.
 *
 * @property fill the paint inside.
 * @property stroke the outline, or `null` for none.
 */
public data class TextLinePaint(
    val fill: ResolvedPaint,
    val stroke: ResolvedStroke?,
)
