package com.parsleyj.vektor.core.model

/**
 * A typed handle to one mutable attribute of one SVG-node shape.
 *
 * Conceptually a partial function: pair an [Attribute] with a node
 * instance and you have a focused getter; pair it with a [SvgDocument]
 * and a node id (via `SvgDocument.set`) and you have a structurally
 * shared update.
 *
 * The set side is module-internal: external code cannot subclass
 * (the primary constructor is `internal`) and cannot call [set]
 * (it's also `internal`). The only path to a mutation is through
 * `SvgDocument.set(id, attribute, value)`, which routes through the
 * document's NodeId index so structural sharing and the immutability
 * contract are preserved.
 */
abstract class Attribute<N : SvgNode, V> internal constructor() {
    /** Read [V] from [node]. */
    abstract fun get(node: N): V

    /**
     * Return a copy of [node] with this attribute set to [value],
     * preserving [SvgNode.nodeId].
     */
    internal abstract fun set(
        node: N,
        value: V,
    ): N
}

/**
 * Build an [Attribute] from a pair of lambdas — one read, one
 * copy-with-value. Used by per-shape companion objects to declare
 * their attribute surface in one line per attribute.
 */
internal inline fun <N : SvgNode, V> attribute(
    crossinline get: (N) -> V,
    crossinline set: (N, V) -> N,
): Attribute<N, V> =
    object : Attribute<N, V>() {
        override fun get(node: N): V = get(node)

        override fun set(
            node: N,
            value: V,
        ): N = set(node, value)
    }
