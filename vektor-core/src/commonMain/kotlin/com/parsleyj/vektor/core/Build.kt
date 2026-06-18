package com.parsleyj.vektor.core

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
 *   so cannot use the block form. These factories live in `BuildNodes.kt`
 *   as top-level extension functions on [Build].
 *
 * * The **DSL** ([document] block overload) layers a typesafe builder
 *   on top: `Build.document { svg(viewBox) { add(Build.circle(...)) } }`.
 *   Each nested call mints a `NodeId` and appends to the surrounding scope
 *   via [ContainerScope.add].
 *
 * Either way, the internal data-class constructors stay out of public
 * reach so consumers cannot fabricate nodes with hand-picked `NodeId`s.
 *
 * Shape factories take their presentation attributes as a single
 * `style: Style = Style()` parameter — unset fields inherit through
 * the cascade or fall back to SVG initial values.
 */
object Build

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
 * Receiver scope inside an `svg { ... }` (or `g { ... }`, `defs { ... }`,
 * `clipPath { ... }`, `symbol { ... }`) block. [add] is the single
 * append primitive: mint a node with any `Build.<factory>(...)` call and
 * hand it here — `add(Build.circle(cx = 50f, cy = 50f, r = 25f))`.
 *
 * Nested container builders ([g], [defs], [clipPath], [symbol]) open
 * an inner [ContainerScope] via their block argument and assemble the
 * children before the enclosing node is constructed.
 *
 * Every builder returns the constructed node so the caller can grab
 * its `NodeId` for downstream [SvgDocument.set] / `findById` use.
 */
@VektorDsl
class ContainerScope internal constructor() {
    internal val children: MutableList<SvgNode> = mutableListOf()

    /**
     * The single generic append primitive for the DSL — replaces the
     * per-node forwarder methods that previously existed on this scope.
     *
     * Appends [node] to this container's child list in declaration order
     * and returns it at its exact subtype [N], so the caller can capture
     * the node (and its [NodeId]) without an additional cast —
     * `val c = add(Build.circle(cx = 0f, cy = 0f, r = 1f))`.
     * Use `c.nodeId` to reference the node later via [SvgDocument.set]
     * or [SvgDocument.findById].
     */
    fun <N : SvgNode> add(node: N): N = node.also(children::add)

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
        return add(Build.g(inner.children.toPersistentList(), style, transform, id))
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
        return add(Build.clipPath(inner.children.toPersistentList(), id, units, style, transform))
    }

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
        add(
            Build.linearGradient(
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
            ),
        )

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
        add(
            Build.radialGradient(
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
            ),
        )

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
        add(
            Build.text(
                x = x,
                y = y,
                runs = TextScope().apply(block).runs.toPersistentList(),
                style = style,
                transform = transform,
                id = id,
            ),
        )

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
        return add(
            Build.symbol(
                inner.children.toPersistentList(),
                viewBox,
                preserveAspectRatio,
                overflowVisible,
                style,
                transform,
                id,
            ),
        )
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
        return add(Build.defs(inner.children.toPersistentList(), style, transform, id))
    }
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
