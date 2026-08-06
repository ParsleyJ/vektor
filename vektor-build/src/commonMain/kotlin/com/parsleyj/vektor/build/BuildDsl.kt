// detekt 1.23.8's bundled Kotlin compiler predates context parameters and cannot
// associate a preceding KDoc with a `context(...)` declaration — false-positives
// on UndocumentedPublicFunction for every node builder below. Re-verified against
// the live gate in #307: with the suppression lifted detekt flags all 26 context
// builders, every one of which is documented.
//
// CAVEAT: the suppression is file-wide, so the KDoc gate cannot see this file at
// all — KDoc here is enforced by review, not by the build. Drop the suppression
// once detekt ships a Kotlin 2.2+ parser and let the gate take over.
@file:Suppress("UndocumentedPublicFunction")

package com.parsleyj.vektor.build

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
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
import com.parsleyj.vektor.core.model.SvgMarker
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
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * DSL-scope marker for the [Build] receivers — keeps inner scopes
 * from accidentally calling outer-scope receivers (e.g., calling
 * `svg(...)` from inside a `ContainerScope`).
 */
@DslMarker
public annotation class VektorDsl

/**
 * Receiver scope inside a [Build.document] block — the place where
 * the single root `<svg>` is declared via [svg].
 */
@VektorDsl
public class DocumentScope internal constructor() {
    internal var root: SvgSvg? = null
}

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
context(doc: DocumentScope)
public fun svg(
    viewBox: Rect?,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    id: String? = null,
    block: context(ContainerScope) () -> Unit = {},
) {
    check(doc.root == null) { "document supports a single root <svg>" }
    val inner = ContainerScope()
    with(inner) { block() }
    doc.root =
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
public class ContainerScope internal constructor() {
    internal val children: MutableList<SvgNode> = mutableListOf()
}

/** Append a freshly minted [SvgCircle] to this container. */
context(scope: ContainerScope)
public fun circle(
    cx: Float,
    cy: Float,
    r: Float,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgCircle = Build.circle(cx, cy, r, style, transform, id).also(scope.children::add)

/** Append a freshly minted [SvgRect] to this container. */
context(scope: ContainerScope)
public fun rect(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
    rx: Float? = null,
    ry: Float? = null,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgRect = Build.rect(x, y, width, height, rx, ry, style, transform, id).also(scope.children::add)

/** Append a freshly minted [SvgEllipse] to this container. */
context(scope: ContainerScope)
public fun ellipse(
    cx: Float,
    cy: Float,
    rx: Float? = null,
    ry: Float? = null,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgEllipse = Build.ellipse(cx, cy, rx, ry, style, transform, id).also(scope.children::add)

/** Append a freshly minted [SvgLine] to this container. */
context(scope: ContainerScope)
public fun line(
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgLine = Build.line(x1, y1, x2, y2, style, transform, id).also(scope.children::add)

/** Append a freshly minted [SvgPolygon] to this container. */
context(scope: ContainerScope)
public fun polygon(
    points: ImmutableList<Point>,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgPolygon = Build.polygon(points, style, transform, id).also(scope.children::add)

/** Append a freshly minted [SvgPolyline] to this container. */
context(scope: ContainerScope)
public fun polyline(
    points: ImmutableList<Point>,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgPolyline = Build.polyline(points, style, transform, id).also(scope.children::add)

/**
 * Append a freshly minted [SvgPath] built via the [PathScope]
 * command DSL. Top-level context-parameter helpers (and any
 * user-defined `context(_: PathScope)` functions) resolve against
 * the block's receiver.
 */
context(scope: ContainerScope)
public fun path(
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
    block: context(PathScope) () -> Unit = {},
): SvgPath = Build.path(style, transform, id, block).also(scope.children::add)

/**
 * Append a freshly minted [SvgG] to this container. The [block]
 * populates the group's children via a nested [ContainerScope] —
 * groups nest arbitrarily.
 */
context(scope: ContainerScope)
public fun g(
    transform: Affine = Affine.identity(),
    style: Style = Style(),
    id: String? = null,
    block: context(ContainerScope) () -> Unit = {},
): SvgG {
    val inner = ContainerScope()
    with(inner) { block() }
    return Build.g(inner.children.toPersistentList(), style, transform, id).also(scope.children::add)
}

/**
 * Append a freshly minted [SvgClipPath] — a definitional clip
 * container whose children are never rendered directly. Reference
 * it from any element via `Style(clipPath = id)`.
 */
context(scope: ContainerScope)
public fun clipPath(
    id: String? = null,
    units: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
    transform: Affine = Affine.identity(),
    style: Style = Style(),
    block: context(ContainerScope) () -> Unit = {},
): SvgClipPath {
    val inner = ContainerScope()
    with(inner) { block() }
    return Build
        .clipPath(inner.children.toPersistentList(), id, units, style, transform)
        .also(scope.children::add)
}

/**
 * Append a freshly minted [SvgFilter] to this container — the DSL
 * form of [Build.filter].
 *
 * The node is definitional and projects to nothing; reference it from
 * elements via `Style(filter = id)`. Typically placed inside a
 * `defs { ... }` block. See [Build.filter] for parameter semantics.
 */
context(scope: ContainerScope)
public fun filter(
    id: String? = null,
    primitives: ImmutableList<FilterPrimitive> = persistentListOf(),
    transform: Affine = Affine.identity(),
    colorInterpolationLinear: Boolean = true,
): SvgFilter =
    Build
        .filter(id, primitives, transform, colorInterpolationLinear = colorInterpolationLinear)
        .also(scope.children::add)

/**
 * Append a freshly minted [SvgLinearGradient] whose stops come from
 * the [block]: `linearGradient(id = "g") { stop(0f, red); stop(1f, blue) }`.
 */
context(scope: ContainerScope)
public fun linearGradient(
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
        ).also(scope.children::add)
}

/** Append a freshly minted [SvgRadialGradient] — see [linearGradient]. */
context(scope: ContainerScope)
public fun radialGradient(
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
        ).also(scope.children::add)
}

/**
 * Append a freshly minted [SvgText]: literal content via unary
 * plus, nested tspans via [tspan] —
 * `text(x = 10f, y = 20f) { +"Hello "; tspan(style = italic) { +"world" } }`.
 */
context(scope: ContainerScope)
public fun text(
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
        ).also(scope.children::add)
}

/** Append a freshly minted [SvgImage] holding an already-built [ImageRef]. */
context(scope: ContainerScope)
public fun image(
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
        .also(scope.children::add)

/** Append a freshly minted [SvgImage] with an [ImageRef.Unresolved] href. */
context(scope: ContainerScope)
public fun image(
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
context(scope: ContainerScope)
public fun use(
    href: String,
    x: Float = 0f,
    y: Float = 0f,
    width: Float? = null,
    height: Float? = null,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgUse = Build.use(href, x, y, width, height, style, transform, id).also(scope.children::add)

/**
 * Append a freshly minted [SvgSymbol] — a definitional container
 * rendered only when referenced via `use(href = ...)`.
 */
context(scope: ContainerScope)
public fun symbol(
    id: String? = null,
    viewBox: Rect? = null,
    preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    transform: Affine = Affine.identity(),
    style: Style = Style(),
    block: context(ContainerScope) () -> Unit = {},
): SvgSymbol {
    val inner = ContainerScope()
    with(inner) { block() }
    return Build
        .symbol(
            inner.children.toPersistentList(),
            viewBox,
            preserveAspectRatio,
            style,
            transform,
            id,
        ).also(scope.children::add)
}

/**
 * Append a freshly minted [SvgMarker] to the enclosing [ContainerScope] — a
 * definitional container whose children describe a symbol painted at the
 * vertices of a referencing shape, never rendered directly.
 *
 * Reference the node from a shape via `Style(markerStart = id)` /
 * `marker-start="url(#id)"` (and the mid/end counterparts). See [Build.marker]
 * for the full parameter contract.
 */
context(scope: ContainerScope)
@Suppress("LongParameterList")
public fun marker(
    id: String? = null,
    refX: Length = Length(0f, LengthUnit.USER),
    refY: Length = Length(0f, LengthUnit.USER),
    markerWidth: Length = Length(3f, LengthUnit.USER),
    markerHeight: Length = Length(3f, LengthUnit.USER),
    markerUnits: MarkerUnits = MarkerUnits.STROKE_WIDTH,
    orient: MarkerOrient = MarkerOrient.Angle(0f),
    viewBox: Rect? = null,
    preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    transform: Affine = Affine.identity(),
    style: Style = Style(),
    block: context(ContainerScope) () -> Unit = {},
): SvgMarker {
    val inner = ContainerScope()
    with(inner) { block() }
    return Build
        .marker(
            children = inner.children.toPersistentList(),
            id = id,
            refX = refX,
            refY = refY,
            markerWidth = markerWidth,
            markerHeight = markerHeight,
            markerUnits = markerUnits,
            orient = orient,
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
            style = style,
            transform = transform,
        ).also(scope.children::add)
}

/**
 * Append a freshly minted [SvgDefs] — a definitional container
 * whose children are never rendered directly; referenced content
 * resolves out of it by SVG `id`.
 */
context(scope: ContainerScope)
public fun defs(
    id: String? = null,
    transform: Affine = Affine.identity(),
    style: Style = Style(),
    block: context(ContainerScope) () -> Unit = {},
): SvgDefs {
    val inner = ContainerScope()
    with(inner) { block() }
    return Build
        .defs(inner.children.toPersistentList(), style, transform, id)
        .also(scope.children::add)
}

/** Append a freshly minted [SvgTitle] to this container. */
context(scope: ContainerScope)
public fun title(
    text: String,
    id: String? = null,
): SvgTitle = Build.title(text, id).also(scope.children::add)

/** Append a freshly minted [SvgDesc] to this container. */
context(scope: ContainerScope)
public fun desc(
    text: String,
    id: String? = null,
): SvgDesc = Build.desc(text, id).also(scope.children::add)

/** Append a freshly minted [SvgMetadata] to this container. */
context(scope: ContainerScope)
public fun metadata(
    rawXml: String,
    id: String? = null,
): SvgMetadata = Build.metadata(rawXml, id).also(scope.children::add)

/**
 * Builder scope for [SvgText] runs: literal strings append via unary
 * plus; [tspan] nests a styled/positioned sub-scope.
 */
@VektorDsl
public class TextScope internal constructor() {
    internal val runs: MutableList<SvgTextRun> = mutableListOf()
}

/** Append literal character data to a [TextScope]. */
context(scope: TextScope)
public operator fun String.unaryPlus() {
    scope.runs += SvgTextRun.Text(this)
}

/** Append a `<tspan>` run with its own pen controls and style layer. */
context(scope: TextScope)
public fun tspan(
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
public class GradientScope internal constructor() {
    internal val stops: MutableList<SvgStop> = mutableListOf()
}

/** Append one gradient stop to a [GradientScope]. */
context(scope: GradientScope)
public fun stop(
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
