package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList

/**
 * DSL-scope marker for the [Build] receivers — keeps inner scopes
 * from accidentally calling outer-scope receivers (e.g., calling
 * `svg(...)` from inside a `ContainerScope`).
 */
@DslMarker
annotation class VektorDsl

/**
 * The single public mint point for SVG model values.
 *
 * Two complementary surfaces share this object:
 *
 * * The **imperative factories** ([circle], [svg], [document]) mint
 *   nodes and documents with freshly allocated `NodeId`s — used by
 *   the parser, which discovers tree shape event-by-event and so
 *   cannot use the block form.
 *
 * * The **DSL** ([document] block overload) layers a typesafe builder
 *   on top: `Build.document { svg(viewBox) { circle(...) } }`. Each
 *   nested call mints a `NodeId` and appends to the surrounding scope.
 *
 * Either way, the internal data-class constructors stay out of public
 * reach so consumers cannot fabricate nodes with hand-picked `NodeId`s.
 */
object Build {

    /**
     * Mint a fresh [SvgCircle] with a new [NodeId].
     *
     * The imperative form — also reachable as
     * `ContainerScope.circle(...)` inside a DSL block.
     */
    fun circle(
        cx: Float,
        cy: Float,
        r: Float,
        fill: Paint.Solid = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
        transform: Affine = Affine.identity(),
    ): SvgCircle = SvgCircle(NodeId.mint(), cx, cy, r, fill, transform)

    /**
     * Mint a fresh [SvgSvg] with a new [NodeId] wrapping the given
     * [children]. The [transform] applies before the document is
     * fitted into the canvas in `toCanvas`.
     */
    fun svg(
        viewBox: Rect?,
        children: ImmutableList<SvgNode>,
        transform: Affine = Affine.identity(),
    ): SvgSvg = SvgSvg(NodeId.mint(), viewBox, children, transform)

    /**
     * Wrap [root] in a fully-indexed [SvgDocument]. Equivalent to
     * `SvgDocument.wrap(root)`, kept on [Build] for namespace
     * consistency.
     */
    fun document(root: SvgSvg): SvgDocument = SvgDocument.wrap(root)

    /**
     * Build a document via a DSL block. The block must call exactly
     * one [DocumentScope.svg] to declare the root.
     *
     * ```
     * Build.document {
     *     svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
     *         circle(cx = 50f, cy = 50f, r = 25f, fill = Paint.Solid(...))
     *     }
     * }
     * ```
     */
    fun document(block: DocumentScope.() -> Unit): SvgDocument {
        val scope = DocumentScope().apply(block)
        val root = requireNotNull(scope.root) {
            "Build.document { ... } block must declare a root <svg>"
        }
        return SvgDocument.wrap(root)
    }
}

/**
 * Receiver scope inside a [Build.document] block — the place where
 * the single root `<svg>` is declared via [svg].
 */
@VektorDsl
class DocumentScope internal constructor() {
    internal var root: SvgSvg? = null

    /**
     * Declare the document's root `<svg>` with the given [viewBox]
     * and node-local [transform]. The [block] populates the root's
     * children via a [ContainerScope].
     *
     * Calling [svg] more than once in the same [DocumentScope]
     * throws [IllegalStateException] — SVG documents have a single
     * root element.
     */
    fun svg(
        viewBox: Rect?,
        transform: Affine = Affine.identity(),
        block: ContainerScope.() -> Unit = {},
    ) {
        check(root == null) { "document supports a single root <svg>" }
        val inner = ContainerScope().apply(block)
        root = SvgSvg(NodeId.mint(), viewBox, inner.children.toPersistentList(), transform)
    }
}

/**
 * Receiver scope inside an `svg { ... }` (or, in later phases, a
 * `g { ... }`) block. Each shape builder ([circle], ...) mints a
 * fresh `NodeId`, returns the constructed node, and appends it to
 * this scope's accumulating children list.
 */
@VektorDsl
class ContainerScope internal constructor() {
    internal val children: MutableList<SvgNode> = mutableListOf()

    /**
     * Append a freshly minted [SvgCircle] to this container.
     *
     * The constructed circle is returned so the caller can grab its
     * `NodeId` for downstream [SvgDocument.set] / `findById` use.
     */
    fun circle(
        cx: Float,
        cy: Float,
        r: Float,
        fill: Paint.Solid = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f)),
        transform: Affine = Affine.identity(),
    ): SvgCircle {
        val node = Build.circle(cx, cy, r, fill, transform)
        children.add(node)
        return node
    }
}
