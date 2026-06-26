package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * One piece of a `<text>` element's content: either literal character
 * data or a nested `<tspan>` carrying pen adjustments and style
 * overrides. Runs are NOT [SvgNode]s — they live inside [SvgText]
 * and never participate in the document walk or id index.
 */
sealed interface SvgTextRun {
    /**
     * Literal character data (whitespace already collapsed by the parser).
     *
     * @property content the literal text of this run.
     */
    data class Text(
        val content: String,
    ) : SvgTextRun

    /**
     * A `<tspan>`: optional ABSOLUTE pen reset ([x]/[y]), relative pen
     * shift ([dx]/[dy], applied before the tspan's first character),
     * nested [runs], and a [style] layer folded over the parent's
     * effective style during projection (replacement per field, like
     * the inheritance cascade).
     */
    data class Tspan(
        val x: Float? = null,
        val y: Float? = null,
        val dx: Float = 0f,
        val dy: Float = 0f,
        val runs: ImmutableList<SvgTextRun> = persistentListOf(),
        val style: Style = Style(),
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
    data class Tref(
        val href: String,
        val x: Float? = null,
        val y: Float? = null,
        val dx: Float = 0f,
        val dy: Float = 0f,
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
data class SvgText internal constructor(
    override val nodeId: NodeId,
    val x: Float = 0f,
    val y: Float = 0f,
    val runs: ImmutableList<SvgTextRun> = persistentListOf(),
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** Pen origin X (`x`). */
        val X: Attribute<SvgText, Float> =
            attribute(
                get = { it.x },
                set = { node, value -> node.copy(x = value) },
            )

        /** Pen origin Y (`y`, the baseline). */
        val Y: Attribute<SvgText, Float> =
            attribute(
                get = { it.y },
                set = { node, value -> node.copy(y = value) },
            )

        /** The ordered content runs. */
        val Runs: Attribute<SvgText, ImmutableList<SvgTextRun>> =
            attribute(
                get = { it.runs },
                set = { node, value -> node.copy(runs = value) },
            )
    }
}
