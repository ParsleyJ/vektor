package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.model.Attribute
import com.parsleyj.vektor.document.model.SvgNode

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
