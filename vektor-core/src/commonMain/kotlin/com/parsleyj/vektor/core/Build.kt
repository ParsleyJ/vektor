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
 * * The **imperative factories** ([circle], [rect], [svg], [document],
 *   ...) mint nodes and documents with freshly allocated `NodeId`s —
 *   used by the parser, which discovers tree shape event-by-event and
 *   so cannot use the block form.
 *
 * * The **DSL** ([document] block overload) layers a typesafe builder
 *   on top: `Build.document { svg(viewBox) { circle(...) } }`. Each
 *   nested call mints a `NodeId` and appends to the surrounding scope.
 *
 * Either way, the internal data-class constructors stay out of public
 * reach so consumers cannot fabricate nodes with hand-picked `NodeId`s.
 *
 * Shape factories take their presentation attributes as a single
 * `style: Style = Style()` parameter — unset fields inherit through
 * the cascade (issue 09) or fall back to SVG initial values.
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
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgCircle = SvgCircle(NodeId.mint(), cx, cy, r, style, transform)

    /**
     * Mint a fresh [SvgRect] with a new [NodeId]. `null` corner radii
     * follow the SVG `auto` semantics (mirror the other; both null =
     * sharp corners).
     */
    fun rect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        rx: Float? = null,
        ry: Float? = null,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgRect = SvgRect(NodeId.mint(), x, y, width, height, rx, ry, style, transform)

    /** Mint a fresh [SvgEllipse] with a new [NodeId]. */
    fun ellipse(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgEllipse = SvgEllipse(NodeId.mint(), cx, cy, rx, ry, style, transform)

    /** Mint a fresh [SvgLine] with a new [NodeId]. */
    fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgLine = SvgLine(NodeId.mint(), x1, y1, x2, y2, style, transform)

    /** Mint a fresh [SvgPolygon] with a new [NodeId]. */
    fun polygon(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgPolygon = SvgPolygon(NodeId.mint(), points, style, transform)

    /** Mint a fresh [SvgPolyline] with a new [NodeId]. */
    fun polyline(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgPolyline = SvgPolyline(NodeId.mint(), points, style, transform)

    /**
     * Mint a fresh [SvgPath] with a new [NodeId] from already-built
     * [PathData] — the imperative form used by the parser. DSL
     * consumers use the `path { moveTo(...) }` block instead.
     */
    fun path(
        d: PathData,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgPath = SvgPath(NodeId.mint(), d, style, transform)

    /**
     * Mint a fresh [SvgPath] via the [PathScope] command DSL:
     * `Build.path { moveTo(0f, 0f); lineTo(10f, 0f); close() }`.
     */
    fun path(
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        block: PathScope.() -> Unit,
    ): SvgPath = path(
        d = PathData(PathScope().apply(block).commands.toPersistentList()),
        style = style,
        transform = transform,
    )

    /**
     * Mint a fresh [SvgG] with a new [NodeId] wrapping the given
     * [children].
     *
     * The imperative form — used by the parser. DSL consumers use
     * `ContainerScope.g { ... }` instead.
     */
    fun g(
        children: ImmutableList<SvgNode>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgG = SvgG(NodeId.mint(), children, style, transform)

    /**
     * Mint a fresh [SvgClipPath] with a new [NodeId] wrapping the given
     * [children]. The imperative form — used by the parser.
     */
    fun clipPath(
        children: ImmutableList<SvgNode>,
        id: String? = null,
        units: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgClipPath = SvgClipPath(NodeId.mint(), id, children, units, style, transform)

    /** Mint a fresh [SvgTitle] with a new [NodeId]. */
    fun title(text: String): SvgTitle = SvgTitle(NodeId.mint(), text)

    /** Mint a fresh [SvgDesc] with a new [NodeId]. */
    fun desc(text: String): SvgDesc = SvgDesc(NodeId.mint(), text)

    /** Mint a fresh [SvgMetadata] with a new [NodeId]. */
    fun metadata(rawXml: String): SvgMetadata = SvgMetadata(NodeId.mint(), rawXml)

    /**
     * Mint a fresh [SvgSvg] with a new [NodeId] wrapping the given [children].
     *
     * @param viewBox The `viewBox` attribute value; `null` means no viewBox is
     *   declared and [List.toCanvas] should receive [Affine.identity].
     * @param children The direct child nodes, in document order.
     * @param preserveAspectRatio Fit policy applied by [viewBoxFit] when [viewBox]
     *   is non-null. Defaults to [PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
     * @param style Presentation attributes for the `<svg>` element.
     * @param transform Node-local affine applied before the canvas-fit transform.
     */
    fun svg(
        viewBox: Rect?,
        children: ImmutableList<SvgNode>,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgSvg = SvgSvg(
        nodeId = NodeId.mint(),
        viewBox = viewBox,
        children = children,
        preserveAspectRatio = preserveAspectRatio,
        style = style,
        transform = transform,
    )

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
     *         circle(cx = 50f, cy = 50f, r = 25f, style = Style(fill = Paint.Solid(...)))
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
     * Declare the document's root `<svg>` with the given [viewBox], [style],
     * and node-local [transform]. The [block] populates the root's children
     * via a [ContainerScope].
     *
     * @param viewBox The `viewBox` attribute; `null` means no viewBox is declared.
     * @param style Presentation attributes for the `<svg>` element.
     * @param transform Node-local affine applied before the canvas-fit transform.
     * @param preserveAspectRatio Fit policy applied by [viewBoxFit] when [viewBox]
     *   is non-null. Defaults to [PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
     * @param block DSL block that appends child nodes to this `<svg>`.
     *
     * @throws IllegalStateException if called more than once within the same
     *   [DocumentScope] — SVG documents have a single root element.
     */
    fun svg(
        viewBox: Rect?,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        block: ContainerScope.() -> Unit = {},
    ) {
        check(root == null) { "document supports a single root <svg>" }
        val inner = ContainerScope().apply(block)
        root = SvgSvg(
            nodeId = NodeId.mint(),
            viewBox = viewBox,
            children = inner.children.toPersistentList(),
            preserveAspectRatio = preserveAspectRatio,
            style = style,
            transform = transform,
        )
    }
}

/**
 * Receiver scope inside an `svg { ... }` (or, in later phases, a
 * `g { ... }`) block. Each node builder ([circle], [rect], ...) mints
 * a fresh `NodeId`, returns the constructed node, and appends it to
 * this scope's accumulating children list.
 *
 * Every builder returns the constructed node so the caller can grab
 * its `NodeId` for downstream [SvgDocument.set] / `findById` use.
 */
@VektorDsl
class ContainerScope internal constructor() {
    internal val children: MutableList<SvgNode> = mutableListOf()

    /** Append a freshly minted [SvgCircle] to this container. */
    fun circle(
        cx: Float,
        cy: Float,
        r: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgCircle = Build.circle(cx, cy, r, style, transform).also(children::add)

    /** Append a freshly minted [SvgRect] to this container. */
    fun rect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        rx: Float? = null,
        ry: Float? = null,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgRect = Build.rect(x, y, width, height, rx, ry, style, transform).also(children::add)

    /** Append a freshly minted [SvgEllipse] to this container. */
    fun ellipse(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgEllipse = Build.ellipse(cx, cy, rx, ry, style, transform).also(children::add)

    /** Append a freshly minted [SvgLine] to this container. */
    fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgLine = Build.line(x1, y1, x2, y2, style, transform).also(children::add)

    /** Append a freshly minted [SvgPolygon] to this container. */
    fun polygon(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgPolygon = Build.polygon(points, style, transform).also(children::add)

    /** Append a freshly minted [SvgPolyline] to this container. */
    fun polyline(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgPolyline = Build.polyline(points, style, transform).also(children::add)

    /**
     * Append a freshly minted [SvgPath] built via the [PathScope]
     * command DSL. Top-level context-parameter helpers (and any
     * user-defined `context(_: PathScope)` functions) resolve against
     * the block's receiver.
     */
    fun path(
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        block: PathScope.() -> Unit = {},
    ): SvgPath = Build.path(style, transform, block).also(children::add)

    /**
     * Append a freshly minted [SvgG] to this container. The [block]
     * populates the group's children via a nested [ContainerScope] —
     * groups nest arbitrarily.
     */
    fun g(
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        block: ContainerScope.() -> Unit = {},
    ): SvgG {
        val inner = ContainerScope().apply(block)
        return Build.g(inner.children.toPersistentList(), style, transform).also(children::add)
    }

    /**
     * Append a freshly minted [SvgClipPath] — a definitional clip
     * container whose children are never rendered directly. Reference
     * it from any element via `Style(clipPath = id)`.
     */
    fun clipPath(
        id: String? = null,
        units: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        block: ContainerScope.() -> Unit = {},
    ): SvgClipPath {
        val inner = ContainerScope().apply(block)
        return Build.clipPath(inner.children.toPersistentList(), id, units, style, transform)
            .also(children::add)
    }

    /** Append a freshly minted [SvgTitle] to this container. */
    fun title(text: String): SvgTitle = Build.title(text).also(children::add)

    /** Append a freshly minted [SvgDesc] to this container. */
    fun desc(text: String): SvgDesc = Build.desc(text).also(children::add)

    /** Append a freshly minted [SvgMetadata] to this container. */
    fun metadata(rawXml: String): SvgMetadata = Build.metadata(rawXml).also(children::add)
}
