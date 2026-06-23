// detekt 1.23.8's bundled Kotlin compiler predates context parameters and cannot
// associate a preceding KDoc with a `context(...)` declaration — false-positives
// on UndocumentedPublicFunction for `stop`, `tspan`, and `unaryPlus` below.
@file:Suppress("UndocumentedPublicFunction")

package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.append
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.path.PathScope
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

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
        block: context(PathScope) () -> Unit = {},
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
        block: context(GradientScope) () -> Unit = {},
    ): SvgLinearGradient {
        val gs = GradientScope()
        with(gs) { block() }
        return Build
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
                stops = gs.stops.toPersistentList(),
                color = color,
            ).also(children::add)
    }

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
        block: context(GradientScope) () -> Unit = {},
    ): SvgRadialGradient {
        val gs = GradientScope()
        with(gs) { block() }
        return Build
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
                stops = gs.stops.toPersistentList(),
                color = color,
            ).also(children::add)
    }

    /**
     * Append a freshly minted [SvgText]: literal content via unary
     * plus, nested tspans via [tspan] —
     * `text(x = 10f, y = 20f) { +"Hello "; tspan(style = italic) { +"world" } }`.
     */
    fun text(
        x: Float = 0f,
        y: Float = 0f,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        block: context(TextScope) () -> Unit = {},
    ): SvgText {
        val ts = TextScope()
        with(ts) { block() }
        return Build
            .text(
                x = x,
                y = y,
                runs = ts.runs.toPersistentList(),
                style = style,
                transform = transform,
                id = id,
            ).also(children::add)
    }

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
}

/** Append literal character data to a [TextScope]. */
context(scope: TextScope)
operator fun String.unaryPlus() {
    scope.runs += SvgTextRun.Text(this)
}

/** Append a `<tspan>` run with its own pen controls and style layer. */
context(scope: TextScope)
fun tspan(
    x: Float? = null,
    y: Float? = null,
    dx: Float = 0f,
    dy: Float = 0f,
    style: Style = Style(),
    block: context(TextScope) () -> Unit = {},
) {
    val inner = TextScope()
    with(inner) { block() }
    scope.runs +=
        SvgTextRun.Tspan(
            x = x,
            y = y,
            dx = dx,
            dy = dy,
            runs = inner.runs.toPersistentList(),
            style = style,
        )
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
}

/** Append one gradient stop to a [GradientScope]. */
context(scope: GradientScope)
fun stop(
    offset: Float,
    color: Color,
    opacity: Float = 1f,
) {
    val floor = scope.stops.lastOrNull()?.offset ?: 0f
    scope.stops +=
        SvgStop(
            offset = offset.coerceIn(0f, 1f).coerceAtLeast(floor),
            stopColor = color,
            stopOpacity = opacity,
        )
}
