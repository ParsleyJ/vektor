package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.internal.domain.attribute
import com.parsleyj.vektor.document.style.LengthAdjust
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

/**
 * One piece of a `<text>` element's content: either literal character
 * data or a nested `<tspan>` carrying pen adjustments and style
 * overrides. Runs are NOT [SvgNode]s — they live inside [SvgText]
 * and never participate in the document walk or id index.
 */
public sealed interface SvgTextRun {
    /**
     * Literal character data (whitespace already collapsed by the parser).
     *
     * @property content the literal text of this run.
     */
    public data class Text(
        val content: String,
    ) : SvgTextRun

    /**
     * A `<tspan>`: optional ABSOLUTE pen reset ([x]/[y]), relative pen
     * shift ([dx]/[dy], applied before the tspan's first character),
     * nested [runs], and a [style] layer folded over the parent's
     * effective style during projection (replacement per field, like
     * the inheritance cascade).
     *
     * **Per-character lists:** SVG allows `x`/`y`/`dx`/`dy` to
     * carry a LIST of values — one per addressed character — plus a `rotate`
     * list. The scalar fields keep the FIRST value (the parser maintains the
     * invariant `x == xList.firstOrNull()` etc.) so single-value content and
     * every scalar-only consumer behave unchanged; the full lists engage the
     * flattener's per-character mode only when a list has ≥ 2 entries or
     * [rotate] is non-empty.
     *
     * [href] carries an inline `<a>` hyperlink's target when this [Tspan]
     * models an inline anchor: inline `<a>` parses as a
     * transparent, pen-control-free [Tspan] (see
     * `parseInlineAnchor`) rather than a dedicated run type, so the
     * hyperlink target rides as an optional field instead of a new
     * [SvgTextRun] variant. `null` for an ordinary `<tspan>`, or for an
     * inline `<a>` with no `href`/`xlink:href` attribute.
     *
     * One `<tspan>` in a file is one [Tspan], whatever it contains, so it
     * keeps its own [id] and [data]. Being a run, it is found by neither
     * [SvgDocument.getElementById] nor a `#id` reference; to edit it,
     * replace [SvgText.runs] of the `<text>` around it.
     */
    public data class Tspan(
        val x: Float? = null,
        val y: Float? = null,
        val dx: Float = 0f,
        val dy: Float = 0f,
        val runs: ImmutableList<SvgTextRun> = persistentListOf(),
        val style: Style = Style(),
        /** Full authored `x` list; index 0 equals [x] when non-empty. */
        val xList: ImmutableList<Float> = persistentListOf(),
        /** Full authored `y` list; index 0 equals [y] when non-empty. */
        val yList: ImmutableList<Float> = persistentListOf(),
        /** Full authored `dx` list; index 0 equals [dx] when non-empty. */
        val dxList: ImmutableList<Float> = persistentListOf(),
        /** Full authored `dy` list; index 0 equals [dy] when non-empty. */
        val dyList: ImmutableList<Float> = persistentListOf(),
        /**
         * Authored `rotate` list, degrees clockwise per character. Unlike the
         * coordinate lists, the LAST value persists for all characters beyond
         * the list's length (SVG 1.1 §10.5).
         */
        val rotate: ImmutableList<Float> = persistentListOf(),
        /**
         * The exact advance this tspan's text must occupy (`textLength`);
         * `null` = natural advance. Resolved at flatten time.
         */
        val textLength: Length? = null,
        /** How the [textLength] delta is absorbed; [LengthAdjust.SPACING] lacuna. */
        val lengthAdjust: LengthAdjust = LengthAdjust.SPACING,
        /** The inline `<a>` hyperlink target (`href`, after `xlink:href` fallback), or `null`. */
        val href: String? = null,
        /** The `id=` string attribute, or `null`; see [SvgNode.id]. */
        val id: String? = null,
        /** The `data-*` attributes without the `data-` prefix; see [SvgNode.data]. */
        val data: ImmutableMap<String, String> = persistentMapOf(),
    ) : SvgTextRun

    /**
     * A `<tref xlink:href="#id">`: the deprecated SVG-1.1 inline
     * cross-reference run. Carries the [href] (the raw `#id` reference
     * string) through to projection but holds NO character data of its
     * own — its content is the TEXT CONTENT of the referenced target
     * element, pulled and inlined at flatten time once the document
     * id-map is available.
     *
     * The tref renders with its OWN [style] and OWN pen controls
     * (absolute reset [x]/[y]; relative shift [dx]/[dy], applied before
     * its first resolved character, like [Tspan]); the referenced target
     * contributes ONLY the characters, never style or pen geometry.
     *
     * @property href the raw reference string (e.g. `#label`); resolved
     *   against the document id-map by the flattening stage.
     */
    public data class Tref(
        val href: String,
        val x: Float? = null,
        val y: Float? = null,
        val dx: Float = 0f,
        val dy: Float = 0f,
        val style: Style = Style(),
    ) : SvgTextRun

    /**
     * A `<textPath xlink:href="#id" startOffset="...">`: lays its child
     * [runs] along the geometry of the referenced `<path>` element rather
     * than along the straight `<text>` baseline.
     *
     * [href] is the BARE id of the referenced path (the leading `#` already
     * stripped by the parser, mirroring [Tref.href]); the path's geometry is
     * resolved during PROJECTION — where the document id-map is available —
     * because the renderer walks a projected tree with no document access.
     * [startOffset] is the distance ALONG the path at which the first glyph
     * is placed; it is a [Length] so a `%` value resolves against the path's
     * total length (a `startOffset="50%"` starts halfway along the path).
     * [runs] are the nested content runs (literal text and `<tspan>`s); they
     * INHERIT the on-path placement — their `x` is a distance along the path
     * from [startOffset], their `y` means nothing there, and `dx` and `dy` move
     * the glyphs along the path and away from it.
     *
     * @property href the bare id of the referenced `<path>` (no leading `#`).
     * @property startOffset distance along the path to the first glyph;
     *   `%` resolves against the referenced path's total length.
     * @property runs the nested content laid along the path, in document order.
     * @property style the run's own style layer, folded over the parent's
     *   effective style during projection (per-field replacement, like [Tspan]).
     */
    public data class TextPath(
        val href: String,
        val startOffset: Length = Length(value = 0f, unit = LengthUnit.USER),
        val runs: ImmutableList<SvgTextRun> = persistentListOf(),
        val style: Style = Style(),
    ) : SvgTextRun
}

/**
 * The `<text>` element: [x]/[y] is the pen origin (the BASELINE
 * anchor point), [runs] the ordered content. A stylable LEAF — tspans
 * are runs, not child nodes; the cascade styles the element and the
 * projection folds tspan layers per run.
 *
 * The primary constructor is `internal`; mint via `Build.text(...)`
 * or the `text(x, y) { +"content"; tspan(...) }` DSL block.
 */
@ConsistentCopyVisibility
public data class SvgText internal constructor(
    override val nodeId: NodeId,
    val x: Float = 0f,
    val y: Float = 0f,
    val runs: ImmutableList<SvgTextRun> = persistentListOf(),
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    /**
     * Full authored `x` list; index 0 equals [x] when non-empty.
     * A ≥ 2-entry list engages per-character flattening — see
     * [SvgTextRun.Tspan]'s per-character-lists note.
     */
    val xList: ImmutableList<Float> = persistentListOf(),
    /** Full authored `y` list; index 0 equals [y] when non-empty. */
    val yList: ImmutableList<Float> = persistentListOf(),
    /** Full authored `dx` list. */
    val dxList: ImmutableList<Float> = persistentListOf(),
    /** Full authored `dy` list. */
    val dyList: ImmutableList<Float> = persistentListOf(),
    /** Authored `rotate` list, degrees clockwise; last value persists (SVG 1.1 §10.5). */
    val rotate: ImmutableList<Float> = persistentListOf(),
    /**
     * The exact advance the element's text must occupy (`textLength`);
     * `null` = natural advance.
     */
    val textLength: Length? = null,
    /** How the [textLength] delta is absorbed; [LengthAdjust.SPACING] lacuna. */
    val lengthAdjust: LengthAdjust = LengthAdjust.SPACING,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** Pen origin X (`x`). */
        public val X: Attribute<SvgText, Float> =
            attribute(
                get = { it.x },
                set = { node, value -> node.copy(x = value) },
            )

        /** Pen origin Y (`y`, the baseline). */
        public val Y: Attribute<SvgText, Float> =
            attribute(
                get = { it.y },
                set = { node, value -> node.copy(y = value) },
            )

        /** The ordered content runs. */
        public val Runs: Attribute<SvgText, ImmutableList<SvgTextRun>> =
            attribute(
                get = { it.runs },
                set = { node, value -> node.copy(runs = value) },
            )
    }
}
