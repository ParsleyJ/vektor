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
public abstract class Attribute<N : SvgNode, V> internal constructor() {
    /** Read [V] from [node]. */
    public abstract fun get(node: N): V

    /**
     * Return a copy of [node] with this attribute set to [value],
     * preserving [SvgNode.nodeId].
     */
    internal abstract fun set(
        node: N,
        value: V,
    ): N

    /**
     * Narrow an untyped [node] to this attribute's receiver type [N],
     * or `null` when the node is of a different type.
     *
     * This is the runtime proof behind `SvgDocument.set`/`get`'s
     * documented "wrong type → IllegalArgumentException" contract
     * (#298): [N] is erased inside the generic accessor kernels, so
     * they cannot check it themselves — the [attribute] factory's
     * `reified` type argument can, and this hook carries that proof to
     * the kernels. Implemented once, in [attribute].
     */
    internal abstract fun narrow(node: SvgNode): N?
}

/**
 * Build an [Attribute] from a pair of lambdas — one read, one
 * copy-with-value. Used by per-shape companion objects to declare
 * their attribute surface in one line per attribute.
 *
 * [N] is `reified` so the built attribute's [Attribute.narrow] is a
 * real runtime type check — the accessor kernels in `SvgDocument`
 * rely on it instead of an erased (vacuous) cast.
 */
internal inline fun <reified N : SvgNode, V> attribute(
    crossinline get: (N) -> V,
    crossinline set: (N, V) -> N,
): Attribute<N, V> =
    object : Attribute<N, V>() {
        override fun get(node: N): V = get(node)

        override fun set(
            node: N,
            value: V,
        ): N = set(node, value)

        // The one generic narrowing in the model: N is reified here, so
        // this is a real runtime check (not an erased no-op), and no
        // exhaustive-when alternative exists for a type parameter. The
        // kernels turn a null into IllegalArgumentException.
        override fun narrow(node: SvgNode): N? = node as? N
    }
