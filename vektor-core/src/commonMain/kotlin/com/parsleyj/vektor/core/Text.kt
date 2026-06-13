package com.parsleyj.vektor.core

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

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgText, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgText, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}
