package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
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
 * the cascade or fall back to SVG initial values.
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
        id: String? = null,
    ): SvgCircle = SvgCircle(NodeId.mint(), cx, cy, r, style, transform, id)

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
        id: String? = null,
    ): SvgRect = SvgRect(NodeId.mint(), x, y, width, height, rx, ry, style, transform, id)

    /** Mint a fresh [SvgEllipse] with a new [NodeId]. */
    fun ellipse(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgEllipse = SvgEllipse(NodeId.mint(), cx, cy, rx, ry, style, transform, id)

    /** Mint a fresh [SvgLine] with a new [NodeId]. */
    fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgLine = SvgLine(NodeId.mint(), x1, y1, x2, y2, style, transform, id)

    /** Mint a fresh [SvgPolygon] with a new [NodeId]. */
    fun polygon(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgPolygon = SvgPolygon(NodeId.mint(), points, style, transform, id)

    /** Mint a fresh [SvgPolyline] with a new [NodeId]. */
    fun polyline(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgPolyline = SvgPolyline(NodeId.mint(), points, style, transform, id)

    /**
     * Mint a fresh [SvgPath] with a new [NodeId] from already-built
     * [PathData] — the imperative form used by the parser. DSL
     * consumers use the `path { moveTo(...) }` block instead.
     */
    fun path(
        d: PathData,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgPath = SvgPath(NodeId.mint(), d, style, transform, id)

    /**
     * Mint a fresh [SvgPath] via the [PathScope] command DSL:
     * `Build.path { moveTo(0f, 0f); lineTo(10f, 0f); close() }`.
     */
    fun path(
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        block: PathScope.() -> Unit,
    ): SvgPath =
        path(
            d = PathData(PathScope().apply(block).commands.toPersistentList()),
            style = style,
            transform = transform,
            id = id,
        )

    /**
     * Mint a fresh [SvgImage] with a new [NodeId]. [href] is the
     * as-authored reference; `null` [width]/[height] mean `auto`
     * (the resolved image's intrinsic size).
     */
    fun image(
        href: ImageRef,
        x: Float = 0f,
        y: Float = 0f,
        width: Float? = null,
        height: Float? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgImage =
        SvgImage(
            NodeId.mint(),
            href,
            x,
            y,
            width,
            height,
            preserveAspectRatio,
            style,
            transform,
            id,
        )

    /**
     * Mint a fresh [SvgText] with a new [NodeId] from already-built
     * [runs] — the imperative form used by the parser. DSL consumers
     * use the `text(x, y) { +"content" }` block instead.
     */
    fun text(
        x: Float = 0f,
        y: Float = 0f,
        runs: ImmutableList<SvgTextRun> = persistentListOf(),
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgText = SvgText(NodeId.mint(), x, y, runs, style, transform, id)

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
        id: String? = null,
    ): SvgG = SvgG(NodeId.mint(), children, style, transform, id)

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

    /**
     * Mint a fresh [SvgFilter] with a new [NodeId].
     *
     * The produced node is definitional — it projects to nothing and is
     * resolved only when an element references it via
     * `Style(filter = id)`. Typical usage: place the node inside a
     * `<defs>` block and reference its [id] from one or more element
     * styles. The imperative form — used by the parser and by test
     * fixtures; DSL consumers use [ContainerScope.filter] instead.
     *
     * @param id The SVG `id=` string by which elements reference this
     *   filter (`url(#id)`). `null` means the filter is unreachable by
     *   reference — valid but useless.
     * @param primitives The issue #70 filter primitives ([FilterPrimitive.GaussianBlur]
     *   or [FilterPrimitive.DropShadow]). An empty list produces a
     *   no-op filter (no effect applied).
     */
    fun filter(
        id: String? = null,
        primitives: ImmutableList<FilterPrimitive> = persistentListOf(),
        transform: Affine = Affine.identity(),
    ): SvgFilter = SvgFilter(NodeId.mint(), id, primitives, transform)

    /**
     * Mint a fresh [SvgUse] with a new [NodeId]. [href] accepts both
     * the authored `"#star"` form and the bare id; the model stores
     * the bare id.
     */
    fun use(
        href: String,
        x: Float = 0f,
        y: Float = 0f,
        width: Float? = null,
        height: Float? = null,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgUse = SvgUse(NodeId.mint(), href.removePrefix("#"), x, y, width, height, style, transform, id)

    /**
     * Mint a fresh [SvgSymbol] with a new [NodeId] wrapping the given
     * [children]. The imperative form — used by the parser.
     */
    fun symbol(
        children: ImmutableList<SvgNode>,
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        overflowVisible: Boolean = false,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgSymbol = SvgSymbol(NodeId.mint(), children, viewBox, preserveAspectRatio, overflowVisible, style, transform, id)

    /**
     * Mint a fresh [SvgLinearGradient] with a new [NodeId]. Unset
     * attributes stay `null` (the `href` template chain and the spec
     * defaults resolve them at projection). [href] accepts both
     * `"#base"` and the bare id.
     */
    fun linearGradient(
        id: String? = null,
        x1: Length? = null,
        y1: Length? = null,
        x2: Length? = null,
        y2: Length? = null,
        gradientUnits: GradientUnits? = null,
        gradientTransform: Affine? = null,
        spreadMethod: SpreadMethod? = null,
        href: String? = null,
        stops: ImmutableList<SvgStop> = persistentListOf(),
        color: Color? = null,
    ): SvgLinearGradient =
        SvgLinearGradient(
            nodeId = NodeId.mint(),
            id = id,
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
            gradientUnits = gradientUnits,
            gradientTransform = gradientTransform,
            spreadMethod = spreadMethod,
            href = href?.removePrefix("#"),
            stops = stops,
            color = color,
        )

    /** Mint a fresh [SvgRadialGradient] — see [linearGradient] for the contract. */
    fun radialGradient(
        id: String? = null,
        cx: Length? = null,
        cy: Length? = null,
        r: Length? = null,
        fx: Length? = null,
        fy: Length? = null,
        fr: Length? = null,
        gradientUnits: GradientUnits? = null,
        gradientTransform: Affine? = null,
        spreadMethod: SpreadMethod? = null,
        href: String? = null,
        stops: ImmutableList<SvgStop> = persistentListOf(),
        color: Color? = null,
    ): SvgRadialGradient =
        SvgRadialGradient(
            nodeId = NodeId.mint(),
            id = id,
            cx = cx,
            cy = cy,
            r = r,
            fx = fx,
            fy = fy,
            fr = fr,
            gradientUnits = gradientUnits,
            gradientTransform = gradientTransform,
            spreadMethod = spreadMethod,
            href = href?.removePrefix("#"),
            stops = stops,
            color = color,
        )

    /**
     * Mint a fresh [SvgPattern] with a new [NodeId]. Unset attributes stay
     * `null` (the `href` template chain and the spec defaults resolve them
     * at projection, mirroring [linearGradient]). [href] accepts both
     * `"#base"` and the bare id.
     */
    fun pattern(
        id: String? = null,
        tile: ImmutableList<SvgNode> = persistentListOf(),
        x: Length? = null,
        y: Length? = null,
        width: Length? = null,
        height: Length? = null,
        patternUnits: PatternUnits? = null,
        patternContentUnits: PatternContentUnits? = null,
        patternTransform: Affine? = null,
        href: String? = null,
        transform: Affine = Affine.identity(),
    ): SvgPattern =
        SvgPattern(
            nodeId = NodeId.mint(),
            id = id,
            tile = tile,
            x = x,
            y = y,
            width = width,
            height = height,
            patternUnits = patternUnits,
            patternContentUnits = patternContentUnits,
            patternTransform = patternTransform,
            href = href?.removePrefix("#"),
            transform = transform,
        )

    /**
     * Mint a fresh [SvgDefs] with a new [NodeId] wrapping the given
     * [children]. The imperative form — used by the parser.
     */
    fun defs(
        children: ImmutableList<SvgNode>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgDefs = SvgDefs(NodeId.mint(), children, style, transform, id)

    /** Mint a fresh [SvgTitle] with a new [NodeId]. */
    fun title(
        text: String,
        id: String? = null,
    ): SvgTitle = SvgTitle(NodeId.mint(), text, id = id)

    /** Mint a fresh [SvgDesc] with a new [NodeId]. */
    fun desc(
        text: String,
        id: String? = null,
    ): SvgDesc = SvgDesc(NodeId.mint(), text, id = id)

    /** Mint a fresh [SvgMetadata] with a new [NodeId]. */
    fun metadata(
        rawXml: String,
        id: String? = null,
    ): SvgMetadata = SvgMetadata(NodeId.mint(), rawXml, id = id)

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
        id: String? = null,
    ): SvgSvg =
        SvgSvg(
            nodeId = NodeId.mint(),
            viewBox = viewBox,
            children = children,
            preserveAspectRatio = preserveAspectRatio,
            style = style,
            transform = transform,
            id = id,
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
        val root =
            requireNotNull(scope.root) {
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
        id: String? = null,
        block: ContainerScope.() -> Unit = {},
    ) {
        check(root == null) { "document supports a single root <svg>" }
        val inner = ContainerScope().apply(block)
        root =
            SvgSvg(
                nodeId = NodeId.mint(),
                viewBox = viewBox,
                children = inner.children.toPersistentList(),
                preserveAspectRatio = preserveAspectRatio,
                style = style,
                transform = transform,
                id = id,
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
        id: String? = null,
    ): SvgCircle = Build.circle(cx, cy, r, style, transform, id).also(children::add)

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
        id: String? = null,
    ): SvgRect = Build.rect(x, y, width, height, rx, ry, style, transform, id).also(children::add)

    /** Append a freshly minted [SvgEllipse] to this container. */
    fun ellipse(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgEllipse = Build.ellipse(cx, cy, rx, ry, style, transform, id).also(children::add)

    /** Append a freshly minted [SvgLine] to this container. */
    fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgLine = Build.line(x1, y1, x2, y2, style, transform, id).also(children::add)

    /** Append a freshly minted [SvgPolygon] to this container. */
    fun polygon(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgPolygon = Build.polygon(points, style, transform, id).also(children::add)

    /** Append a freshly minted [SvgPolyline] to this container. */
    fun polyline(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgPolyline = Build.polyline(points, style, transform, id).also(children::add)

    /**
     * Append a freshly minted [SvgPath] built via the [PathScope]
     * command DSL. Top-level context-parameter helpers (and any
     * user-defined `context(_: PathScope)` functions) resolve against
     * the block's receiver.
     */
    fun path(
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        block: PathScope.() -> Unit = {},
    ): SvgPath = Build.path(style, transform, id, block).also(children::add)

    /**
     * Append a freshly minted [SvgG] to this container. The [block]
     * populates the group's children via a nested [ContainerScope] —
     * groups nest arbitrarily.
     */
    fun g(
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        id: String? = null,
        block: ContainerScope.() -> Unit = {},
    ): SvgG {
        val inner = ContainerScope().apply(block)
        return Build.g(inner.children.toPersistentList(), style, transform, id).also(children::add)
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
        return Build
            .clipPath(inner.children.toPersistentList(), id, units, style, transform)
            .also(children::add)
    }

    /**
     * Append a freshly minted [SvgFilter] to this container — the DSL
     * form of [Build.filter].
     *
     * The node is definitional and projects to nothing; reference it from
     * elements via `Style(filter = id)`. Typically placed inside a
     * `defs { ... }` block. See [Build.filter] for parameter semantics.
     */
    fun filter(
        id: String? = null,
        primitives: ImmutableList<FilterPrimitive> = persistentListOf(),
        transform: Affine = Affine.identity(),
    ): SvgFilter = Build.filter(id, primitives, transform).also(children::add)

    /**
     * Append a freshly minted [SvgLinearGradient] whose stops come from
     * the [block]: `linearGradient(id = "g") { stop(0f, red); stop(1f, blue) }`.
     */
    fun linearGradient(
        id: String? = null,
        x1: Length? = null,
        y1: Length? = null,
        x2: Length? = null,
        y2: Length? = null,
        gradientUnits: GradientUnits? = null,
        gradientTransform: Affine? = null,
        spreadMethod: SpreadMethod? = null,
        href: String? = null,
        color: Color? = null,
        block: GradientScope.() -> Unit = {},
    ): SvgLinearGradient =
        Build
            .linearGradient(
                id = id,
                x1 = x1,
                y1 = y1,
                x2 = x2,
                y2 = y2,
                gradientUnits = gradientUnits,
                gradientTransform = gradientTransform,
                spreadMethod = spreadMethod,
                href = href,
                stops = GradientScope().apply(block).stops.toPersistentList(),
                color = color,
            ).also(children::add)

    /** Append a freshly minted [SvgRadialGradient] — see [linearGradient]. */
    fun radialGradient(
        id: String? = null,
        cx: Length? = null,
        cy: Length? = null,
        r: Length? = null,
        fx: Length? = null,
        fy: Length? = null,
        fr: Length? = null,
        gradientUnits: GradientUnits? = null,
        gradientTransform: Affine? = null,
        spreadMethod: SpreadMethod? = null,
        href: String? = null,
        color: Color? = null,
        block: GradientScope.() -> Unit = {},
    ): SvgRadialGradient =
        Build
            .radialGradient(
                id = id,
                cx = cx,
                cy = cy,
                r = r,
                fx = fx,
                fy = fy,
                fr = fr,
                gradientUnits = gradientUnits,
                gradientTransform = gradientTransform,
                spreadMethod = spreadMethod,
                href = href,
                stops = GradientScope().apply(block).stops.toPersistentList(),
                color = color,
            ).also(children::add)

    /**
     * Append a freshly minted [SvgText]: literal content via unary
     * plus, nested tspans via [TextScope.tspan] —
     * `text(x = 10f, y = 20f) { +"Hello "; tspan(style = italic) { +"world" } }`.
     */
    fun text(
        x: Float = 0f,
        y: Float = 0f,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        block: TextScope.() -> Unit = {},
    ): SvgText =
        Build
            .text(
                x = x,
                y = y,
                runs = TextScope().apply(block).runs.toPersistentList(),
                style = style,
                transform = transform,
                id = id,
            ).also(children::add)

    /** Append a freshly minted [SvgImage] holding an already-built [ImageRef]. */
    fun image(
        href: ImageRef,
        x: Float = 0f,
        y: Float = 0f,
        width: Float? = null,
        height: Float? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgImage =
        Build
            .image(href, x, y, width, height, preserveAspectRatio, style, transform, id)
            .also(children::add)

    /** Append a freshly minted [SvgImage] with an [ImageRef.Unresolved] href. */
    fun image(
        href: String,
        x: Float = 0f,
        y: Float = 0f,
        width: Float? = null,
        height: Float? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgImage =
        image(
            ImageRef.Unresolved(href),
            x,
            y,
            width,
            height,
            preserveAspectRatio,
            style,
            transform,
            id,
        )

    /**
     * Append a freshly minted [SvgUse] referencing the node whose SVG
     * id is [href] (no leading `#`).
     */
    fun use(
        href: String,
        x: Float = 0f,
        y: Float = 0f,
        width: Float? = null,
        height: Float? = null,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgUse = Build.use(href, x, y, width, height, style, transform, id).also(children::add)

    /**
     * Append a freshly minted [SvgSymbol] — a definitional container
     * rendered only when referenced via `use(href = ...)`.
     */
    fun symbol(
        id: String? = null,
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        overflowVisible: Boolean = false,
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        block: ContainerScope.() -> Unit = {},
    ): SvgSymbol {
        val inner = ContainerScope().apply(block)
        return Build
            .symbol(
                inner.children.toPersistentList(),
                viewBox,
                preserveAspectRatio,
                overflowVisible,
                style,
                transform,
                id,
            ).also(children::add)
    }

    /**
     * Append a freshly minted [SvgDefs] — a definitional container
     * whose children are never rendered directly; referenced content
     * resolves out of it by SVG `id`.
     */
    fun defs(
        id: String? = null,
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        block: ContainerScope.() -> Unit = {},
    ): SvgDefs {
        val inner = ContainerScope().apply(block)
        return Build
            .defs(inner.children.toPersistentList(), style, transform, id)
            .also(children::add)
    }

    /** Append a freshly minted [SvgTitle] to this container. */
    fun title(
        text: String,
        id: String? = null,
    ): SvgTitle = Build.title(text, id).also(children::add)

    /** Append a freshly minted [SvgDesc] to this container. */
    fun desc(
        text: String,
        id: String? = null,
    ): SvgDesc = Build.desc(text, id).also(children::add)

    /** Append a freshly minted [SvgMetadata] to this container. */
    fun metadata(
        rawXml: String,
        id: String? = null,
    ): SvgMetadata = Build.metadata(rawXml, id).also(children::add)
}

/**
 * Builder scope for [SvgText] runs: literal strings append via unary
 * plus; [tspan] nests a styled/positioned sub-scope.
 */
@VektorDsl
class TextScope internal constructor() {
    internal val runs: MutableList<SvgTextRun> = mutableListOf()

    /** Append literal character data. */
    operator fun String.unaryPlus() {
        runs += SvgTextRun.Text(this)
    }

    /** Append a `<tspan>` run with its own pen controls and style layer. */
    fun tspan(
        x: Float? = null,
        y: Float? = null,
        dx: Float = 0f,
        dy: Float = 0f,
        style: Style = Style(),
        block: TextScope.() -> Unit = {},
    ) {
        runs +=
            SvgTextRun.Tspan(
                x = x,
                y = y,
                dx = dx,
                dy = dy,
                runs = TextScope().apply(block).runs.toPersistentList(),
                style = style,
            )
    }
}

/**
 * Receiver scope of the `linearGradient { ... }` / `radialGradient
 * { ... }` DSL blocks: collects `<stop>`s in declaration order.
 * Offsets are clamped to `0..1` and made non-decreasing (the SVG
 * stop-list normalization the parser applies too).
 */
@VektorDsl
class GradientScope internal constructor() {
    internal val stops: MutableList<SvgStop> = mutableListOf()

    /** Append one gradient stop. */
    fun stop(
        offset: Float,
        color: Color,
        opacity: Float = 1f,
    ) {
        val floor = stops.lastOrNull()?.offset ?: 0f
        stops +=
            SvgStop(
                offset = offset.coerceIn(0f, 1f).coerceAtLeast(floor),
                stopColor = color,
                stopOpacity = opacity,
            )
    }
}
