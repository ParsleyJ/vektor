package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * The sealed root of the in-memory SVG node hierarchy.
 *
 * Every node carries an opaque [nodeId] (distinct from SVG's optional
 * `id=` string attribute) and a node-local [transform] that composes
 * with ancestors' CTM during projection. Both are required so the
 * projection pipeline and the mutation API can iterate the tree
 * uniformly without per-subtype branching.
 */
sealed interface SvgNode {
    /** Stable, process-unique identity used by the mutation API. */
    val nodeId: NodeId

    /** The node-local affine transform applied before the parent's CTM. */
    val transform: Affine
}

/**
 * A node that holds zero or more child nodes — `<svg>` today, `<g>`
 * and other grouping shapes in later phases.
 *
 * The [children] type is the read-only [ImmutableList] interface;
 * the runtime instance is always a `PersistentList` so the mutation
 * API can apply structural-sharing edits. Consumers see only read
 * operations.
 *
 * Named `SvgContainer` (not the plain `Container` from the issue
 * spec) so it does not collide with [Renderable.Container] in the
 * projection hierarchy.
 */
sealed interface SvgContainer : SvgNode {
    /** Direct children, in document order. */
    val children: ImmutableList<SvgNode>
}

/**
 * The root `<svg>` element. Holds an optional [viewBox] (resolved by
 * `toCanvas` in a later phase), an immutable [children] list, and a
 * node-local [transform].
 *
 * The primary constructor is `internal`; consumers mint instances via
 * `Build.svg(...)` or the `Build.document { svg { ... } }` DSL so
 * [nodeId] is always freshly allocated.
 */
@ConsistentCopyVisibility
data class SvgSvg internal constructor(
    override val nodeId: NodeId,
    val viewBox: Rect?,
    override val children: ImmutableList<SvgNode>,
    override val transform: Affine = Affine.identity(),
) : SvgContainer {
    companion object {
        /** The `viewBox` attribute — `null` means "no viewBox declared". */
        val ViewBox: Attribute<SvgSvg, Rect?> = attribute(
            get = { it.viewBox },
            set = { node, value -> node.copy(viewBox = value) },
        )

        /** The node-local `transform` attribute. */
        val Transform: Attribute<SvgSvg, Affine> = attribute(
            get = { it.transform },
            set = { node, value -> node.copy(transform = value) },
        )
    }
}

/**
 * A `<circle>` shape with center ([cx], [cy]), radius [r], a solid
 * [fill], and a node-local [transform].
 *
 * The primary constructor is `internal`; consumers mint instances via
 * `Build.circle(...)` (which mints a fresh [nodeId]) or via
 * `SvgDocument.set(id, SvgCircle.X, v)` which preserves [nodeId]
 * across the rebuild.
 */
@ConsistentCopyVisibility
data class SvgCircle internal constructor(
    override val nodeId: NodeId,
    val cx: Float,
    val cy: Float,
    val r: Float,
    val fill: Paint.Solid,
    override val transform: Affine = Affine.identity(),
) : SvgNode {
    companion object {
        /** Center X (`cx`). */
        val Cx: Attribute<SvgCircle, Float> = attribute(
            get = { it.cx },
            set = { node, value -> node.copy(cx = value) },
        )

        /** Center Y (`cy`). */
        val Cy: Attribute<SvgCircle, Float> = attribute(
            get = { it.cy },
            set = { node, value -> node.copy(cy = value) },
        )

        /** Radius (`r`). */
        val R: Attribute<SvgCircle, Float> = attribute(
            get = { it.r },
            set = { node, value -> node.copy(r = value) },
        )

        /** Solid fill paint (`fill`). */
        val Fill: Attribute<SvgCircle, Paint.Solid> = attribute(
            get = { it.fill },
            set = { node, value -> node.copy(fill = value) },
        )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgCircle, Affine> = attribute(
            get = { it.transform },
            set = { node, value -> node.copy(transform = value) },
        )
    }
}

/**
 * Convenience: an empty children list as an [ImmutableList] of
 * [SvgNode]. Useful for `SvgSvg(viewBox = ..., children = emptyChildren())`
 * test fixtures.
 */
internal fun emptyChildren(): ImmutableList<SvgNode> = persistentListOf()
