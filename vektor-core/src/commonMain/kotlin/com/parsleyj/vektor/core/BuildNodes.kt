package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

// -------------------------------------------------------------------------------------------------
// Shape leaf nodes
// -------------------------------------------------------------------------------------------------

/**
 * Mint a fresh [SvgCircle] with a new [NodeId].
 *
 * The imperative form — also reachable as
 * `add(Build.circle(...))` inside a DSL block.
 */
fun Build.circle(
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
fun Build.rect(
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
fun Build.ellipse(
    cx: Float,
    cy: Float,
    rx: Float,
    ry: Float,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgEllipse = SvgEllipse(NodeId.mint(), cx, cy, rx, ry, style, transform, id)

/** Mint a fresh [SvgLine] with a new [NodeId]. */
fun Build.line(
    x1: Float,
    y1: Float,
    x2: Float,
    y2: Float,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgLine = SvgLine(NodeId.mint(), x1, y1, x2, y2, style, transform, id)

/** Mint a fresh [SvgPolygon] with a new [NodeId]. */
fun Build.polygon(
    points: ImmutableList<Point>,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgPolygon = SvgPolygon(NodeId.mint(), points, style, transform, id)

/** Mint a fresh [SvgPolyline] with a new [NodeId]. */
fun Build.polyline(
    points: ImmutableList<Point>,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgPolyline = SvgPolyline(NodeId.mint(), points, style, transform, id)

/**
 * Mint a fresh [SvgPath] with a new [NodeId] from already-built
 * [PathData] — the imperative form used by the parser. DSL
 * consumers use the `add(Build.path { moveTo(...) })` block instead.
 */
fun Build.path(
    d: PathData,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgPath = SvgPath(NodeId.mint(), d, style, transform, id)

/**
 * Mint a fresh [SvgPath] via the [PathScope] command DSL:
 * `Build.path { moveTo(0f, 0f); lineTo(10f, 0f); close() }`.
 */
fun Build.path(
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

// -------------------------------------------------------------------------------------------------
// Image
// -------------------------------------------------------------------------------------------------

/**
 * Mint a fresh [SvgImage] with a new [NodeId]. [href] is the
 * as-authored reference; `null` [width]/[height] mean `auto`
 * (the resolved image's intrinsic size).
 */
fun Build.image(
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
 * Convenience overload that accepts a raw `href` string and wraps it
 * in [ImageRef.Unresolved] automatically. Use this form when the href
 * is a URL or `data:` URI — the [ImageRef] overload is for when the
 * reference has already been resolved by `loadAssets`.
 *
 * The resulting [SvgImage] starts in the [ImageRef.Unresolved] state:
 * renderers reserve the element's bounds but paint nothing until
 * `loadAssets(...)` resolves the href. Call `loadAssets` before
 * passing the document to a renderer if the image must be visible.
 */
fun Build.image(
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
        href = ImageRef.Unresolved(href),
        x = x,
        y = y,
        width = width,
        height = height,
        preserveAspectRatio = preserveAspectRatio,
        style = style,
        transform = transform,
        id = id,
    )

// -------------------------------------------------------------------------------------------------
// Text
// -------------------------------------------------------------------------------------------------

/**
 * Mint a fresh [SvgText] with a new [NodeId] from already-built
 * [runs] — the imperative form used by the parser. DSL consumers
 * use the `text(x, y) { +"content" }` block instead.
 */
fun Build.text(
    x: Float = 0f,
    y: Float = 0f,
    runs: ImmutableList<SvgTextRun> = persistentListOf(),
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgText = SvgText(NodeId.mint(), x, y, runs, style, transform, id)

// -------------------------------------------------------------------------------------------------
// Container nodes
// -------------------------------------------------------------------------------------------------

/**
 * Mint a fresh [SvgG] with a new [NodeId] wrapping the given
 * [children].
 *
 * The imperative form — used by the parser. DSL consumers use
 * `g { ... }` inside a container block instead.
 */
fun Build.g(
    children: ImmutableList<SvgNode>,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgG = SvgG(NodeId.mint(), children, style, transform, id)

/**
 * Mint a fresh [SvgClipPath] with a new [NodeId] wrapping the given
 * [children]. The imperative form — used by the parser.
 */
fun Build.clipPath(
    children: ImmutableList<SvgNode>,
    id: String? = null,
    units: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
): SvgClipPath = SvgClipPath(NodeId.mint(), id, children, units, style, transform)

/**
 * Mint a fresh [SvgUse] with a new [NodeId]. [href] accepts both
 * the authored `"#star"` form and the bare id; the model stores
 * the bare id.
 */
fun Build.use(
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
fun Build.symbol(
    children: ImmutableList<SvgNode>,
    viewBox: Rect? = null,
    preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    overflowVisible: Boolean = false,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgSymbol = SvgSymbol(NodeId.mint(), children, viewBox, preserveAspectRatio, overflowVisible, style, transform, id)

/**
 * Mint a fresh [SvgDefs] with a new [NodeId] wrapping the given
 * [children]. The imperative form — used by the parser.
 */
fun Build.defs(
    children: ImmutableList<SvgNode>,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
): SvgDefs = SvgDefs(NodeId.mint(), children, style, transform, id)

// -------------------------------------------------------------------------------------------------
// Gradients
// -------------------------------------------------------------------------------------------------

/**
 * Mint a fresh [SvgLinearGradient] with a new [NodeId]. Unset
 * attributes stay `null` (the `href` template chain and the spec
 * defaults resolve them at projection). [href] accepts both
 * `"#base"` and the bare id.
 */
fun Build.linearGradient(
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
fun Build.radialGradient(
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

// -------------------------------------------------------------------------------------------------
// Metadata nodes
// -------------------------------------------------------------------------------------------------

/** Mint a fresh [SvgTitle] with a new [NodeId]. */
fun Build.title(
    text: String,
    id: String? = null,
): SvgTitle = SvgTitle(NodeId.mint(), text, id = id)

/** Mint a fresh [SvgDesc] with a new [NodeId]. */
fun Build.desc(
    text: String,
    id: String? = null,
): SvgDesc = SvgDesc(NodeId.mint(), text, id = id)

/** Mint a fresh [SvgMetadata] with a new [NodeId]. */
fun Build.metadata(
    rawXml: String,
    id: String? = null,
): SvgMetadata = SvgMetadata(NodeId.mint(), rawXml, id = id)

// -------------------------------------------------------------------------------------------------
// Document
// -------------------------------------------------------------------------------------------------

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
fun Build.svg(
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
fun Build.document(root: SvgSvg): SvgDocument = SvgDocument.wrap(root)

/**
 * Build a document via a DSL block. The block must call exactly
 * one [DocumentScope.svg] to declare the root.
 *
 * ```
 * Build.document {
 *     svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
 *         add(Build.circle(cx = 50f, cy = 50f, r = 25f, style = Style(fill = Paint.Solid(...))))
 *     }
 * }
 * ```
 */
fun Build.document(block: DocumentScope.() -> Unit): SvgDocument {
    val scope = DocumentScope().apply(block)
    val root =
        requireNotNull(scope.root) {
            "Build.document { ... } block must declare a root <svg>"
        }
    return SvgDocument.wrap(root)
}
