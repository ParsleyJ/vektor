// Friend-path seam: this module calls `internal` vektor-core symbols (e.g. the
// node constructors and `NodeId.mint`) because vektor-build/build.gradle.kts
// passes vektor-core's outputs as friend modules to every compilation. Nothing
// in the Kotlin sources declares this; see CONTEXT.md and that build file.
//
// The `@DslTwin` factories below are the source of truth for the scope-appending
// DSL builders: :vektor-build-ksp generates their `context(ContainerScope)` twins
// (BuildDslTwins.kt) from these parameter lists, one parameter per line.
package com.parsleyj.vektor

import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.DocumentScope
import com.parsleyj.vektor.build.DslTwin
import com.parsleyj.vektor.build.GradientScope
import com.parsleyj.vektor.build.PathScope
import com.parsleyj.vektor.build.TextScope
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
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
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
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

// One flat factory namespace by design (the DSL twins are generated from it);
// splitting it would move public API. It crossed detekt LargeClass (600) when
// the detached g gained `href` for parity with its DSL twin (issue #279).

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
 *
 * Every block-taking DSL builder (`context(ContainerScope)` overload, generated
 * from the `@DslTwin` factories here) has a detached `Build.*` twin that returns the constructed
 * node instead of appending it to a surrounding scope.
 */
@Suppress("LargeClass")
public object Build {
    /**
     * Mint a fresh [SvgCircle] with a new [NodeId].
     *
     * The imperative form — also reachable as
     * `ContainerScope.circle(...)` inside a DSL block.
     */
    @DslTwin public fun circle(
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
    @DslTwin public fun rect(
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

    /**
     * Mint a fresh [SvgEllipse] with a new [NodeId]. A `null` radius means
     * `auto` (SVG2 §10.4): it mirrors the other axis at projection time.
     */
    @DslTwin public fun ellipse(
        cx: Float,
        cy: Float,
        rx: Float? = null,
        ry: Float? = null,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgEllipse = SvgEllipse(NodeId.mint(), cx, cy, rx, ry, style, transform, id)

    /** Mint a fresh [SvgLine] with a new [NodeId]. */
    @DslTwin public fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgLine = SvgLine(NodeId.mint(), x1, y1, x2, y2, style, transform, id)

    /** Mint a fresh [SvgPolygon] with a new [NodeId]. */
    @DslTwin public fun polygon(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgPolygon = SvgPolygon(NodeId.mint(), points, style, transform, id)

    /** Mint a fresh [SvgPolyline] with a new [NodeId]. */
    @DslTwin public fun polyline(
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
    public fun path(
        d: PathData,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgPath = SvgPath(NodeId.mint(), d, style, transform, id)

    /**
     * Mint a fresh [SvgPath] via the [PathScope] command DSL:
     * `Build.path { moveTo(0f, 0f); lineTo(10f, 0f); close() }`.
     */
    @DslTwin public fun path(
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        block: context(PathScope) () -> Unit,
    ): SvgPath {
        val scope = PathScope()
        with(scope) { block() }
        return path(
            d = PathData(scope.commands.toPersistentList()),
            style = style,
            transform = transform,
            id = id,
        )
    }

    /**
     * Mint a fresh [SvgImage] with a new [NodeId]. [href] is the
     * as-authored reference; `null` [width]/[height] mean `auto`
     * (the resolved image's intrinsic size).
     */
    @DslTwin public fun image(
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
    public fun text(
        x: Float = 0f,
        y: Float = 0f,
        runs: ImmutableList<SvgTextRun> = persistentListOf(),
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        xList: ImmutableList<Float> = persistentListOf(),
        yList: ImmutableList<Float> = persistentListOf(),
        dxList: ImmutableList<Float> = persistentListOf(),
        dyList: ImmutableList<Float> = persistentListOf(),
        rotate: ImmutableList<Float> = persistentListOf(),
        textLength: Length? = null,
        lengthAdjust: LengthAdjust = LengthAdjust.SPACING,
    ): SvgText = SvgText(NodeId.mint(), x, y, runs, style, transform, id, xList, yList, dxList, dyList, rotate, textLength, lengthAdjust)

    /**
     * Mint a fresh [SvgG] with a new [NodeId] wrapping the given
     * [children].
     *
     * The imperative form — used by the parser. DSL consumers use
     * `ContainerScope.g { ... }` instead.
     */
    public fun g(
        children: ImmutableList<SvgNode>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        /** The `<a>` hyperlink target this group carries (issue #237), or `null`. */
        href: String? = null,
    ): SvgG = SvgG(NodeId.mint(), children, style, transform, id, href)

    /**
     * Mint a fresh [SvgClipPath] with a new [NodeId] wrapping the given
     * [children]. The imperative form — used by the parser.
     */
    public fun clipPath(
        children: ImmutableList<SvgNode>,
        id: String? = null,
        units: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgClipPath = SvgClipPath(NodeId.mint(), id, children, units, style, transform)

    /**
     * Mint a fresh [SvgMask] with a new [NodeId] wrapping the given
     * [children]. The imperative form — used by the parser.
     *
     * The produced node is definitional — it projects to nothing and is
     * resolved only when an element references it via `mask="url(#id)"`.
     * [maskUnits] selects the region's coordinate system (default
     * OBJECT_BOUNDING_BOX); [maskContentUnits] selects the child geometry's
     * (default USER_SPACE_ON_USE); [x]/[y]/[width]/[height] are the optional
     * mask region (`null` = the SVG default region).
     */
    public fun mask(
        children: ImmutableList<SvgNode>,
        id: String? = null,
        maskUnits: MaskUnits = MaskUnits.OBJECT_BOUNDING_BOX,
        maskContentUnits: MaskContentUnits = MaskContentUnits.USER_SPACE_ON_USE,
        x: Length? = null,
        y: Length? = null,
        width: Length? = null,
        height: Length? = null,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgMask =
        SvgMask(
            NodeId.mint(),
            id,
            children,
            maskUnits,
            maskContentUnits,
            x,
            y,
            width,
            height,
            style,
            transform,
        )

    /**
     * Mint a fresh [SvgMarker] with a new [NodeId] wrapping the given [children].
     *
     * The produced node is definitional — it projects to nothing and is resolved
     * only when a shape references it via `marker-start`/`marker-mid`/`marker-end`.
     * [refX]/[refY] is the marker-content point aligned onto the vertex;
     * [markerWidth]/[markerHeight] size the viewport box; [markerUnits] selects
     * stroke-width scaling (default) vs user space; [orient] selects rotation;
     * [viewBox]/[preserveAspectRatio] establish the content fit.
     */
    public fun marker(
        children: ImmutableList<SvgNode>,
        id: String? = null,
        refX: Length = Length(0f, LengthUnit.USER),
        refY: Length = Length(0f, LengthUnit.USER),
        markerWidth: Length = Length(3f, LengthUnit.USER),
        markerHeight: Length = Length(3f, LengthUnit.USER),
        markerUnits: MarkerUnits = MarkerUnits.STROKE_WIDTH,
        orient: MarkerOrient = MarkerOrient.Angle(0f),
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
    ): SvgMarker =
        SvgMarker(
            NodeId.mint(),
            id,
            children,
            refX,
            refY,
            markerWidth,
            markerHeight,
            markerUnits,
            orient,
            viewBox,
            preserveAspectRatio,
            style,
            transform,
        )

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
    @DslTwin public fun filter(
        id: String? = null,
        primitives: ImmutableList<FilterPrimitive> = persistentListOf(),
        transform: Affine = Affine.identity(),
        x: Length? = null,
        y: Length? = null,
        width: Length? = null,
        height: Length? = null,
        filterUnits: FilterUnits = FilterUnits.OBJECT_BOUNDING_BOX,
        primitiveUnits: FilterUnits = FilterUnits.USER_SPACE_ON_USE,
        colorInterpolationLinear: Boolean = true,
    ): SvgFilter =
        SvgFilter(
            NodeId.mint(),
            id,
            primitives,
            transform,
            x,
            y,
            width,
            height,
            filterUnits,
            primitiveUnits,
            colorInterpolationLinear,
        )

    /**
     * Mint a fresh [SvgSolidColor] with a new [NodeId] (issue #225).
     *
     * The produced node is a definitional paint server — it projects to
     * nothing and is resolved only when an element references it via
     * `fill="url(#id)"` / `stroke="url(#id)"`. Typical usage: place the node
     * inside a `<defs>` block and reference its [id] from element paints. The
     * imperative form, used by the parser and test fixtures. Mirrors [filter].
     *
     * @param id The SVG `id=` string by which paints reference this solid
     *   colour (`url(#id)`). `null` means it is unreachable by reference.
     * @param solidColor The `solid-color` paint colour.
     * @param solidOpacity The `solid-opacity` alpha multiplier (0..1).
     */
    public fun solidColor(
        id: String? = null,
        solidColor: Color,
        solidOpacity: Float = 1f,
        transform: Affine = Affine.identity(),
    ): SvgSolidColor = SvgSolidColor(NodeId.mint(), id, solidColor, solidOpacity, transform)

    /**
     * Mint a fresh [SvgUse] with a new [NodeId]. [href] accepts both
     * the authored `"#star"` form and the bare id; the model stores
     * the bare id.
     */
    @DslTwin public fun use(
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
    public fun symbol(
        children: ImmutableList<SvgNode>,
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgSymbol = SvgSymbol(NodeId.mint(), children, viewBox, preserveAspectRatio, style, transform, id)

    /**
     * Mint a fresh [SvgView] with a new [NodeId] (issue #224).
     *
     * The produced node is a definitional named viewport — it projects to
     * nothing and is consulted only when the document is rendered by a
     * referenced view id (`file.svg#viewId`), where its [viewBox] /
     * [preserveAspectRatio] replace the root's for the canvas fit. The
     * imperative form, used by the parser and test fixtures. Mirrors [symbol].
     *
     * @param id The SVG `id=` string by which a fragment selects this view.
     * @param viewBox The named viewport's `viewBox`, or `null` when none.
     * @param preserveAspectRatio The named viewport's fit policy.
     */
    public fun view(
        id: String? = null,
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        transform: Affine = Affine.identity(),
    ): SvgView = SvgView(NodeId.mint(), id, viewBox, preserveAspectRatio, transform)

    /**
     * Mint a fresh [SvgLinearGradient] with a new [NodeId]. Unset
     * attributes stay `null` (the `href` template chain and the spec
     * defaults resolve them at projection). [href] accepts both
     * `"#base"` and the bare id.
     */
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
    public fun pattern(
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
    public fun defs(
        children: ImmutableList<SvgNode>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
    ): SvgDefs = SvgDefs(NodeId.mint(), children, style, transform, id)

    /** Mint a fresh [SvgTitle] with a new [NodeId]. */
    @DslTwin public fun title(
        text: String,
        id: String? = null,
    ): SvgTitle = SvgTitle(NodeId.mint(), text, id = id)

    /** Mint a fresh [SvgDesc] with a new [NodeId]. */
    @DslTwin public fun desc(
        text: String,
        id: String? = null,
    ): SvgDesc = SvgDesc(NodeId.mint(), text, id = id)

    /** Mint a fresh [SvgMetadata] with a new [NodeId]. */
    @DslTwin public fun metadata(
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
    public fun svg(
        viewBox: Rect?,
        children: ImmutableList<SvgNode>,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        width: Length? = null,
        height: Length? = null,
    ): SvgSvg =
        SvgSvg(
            nodeId = NodeId.mint(),
            viewBox = viewBox,
            children = children,
            preserveAspectRatio = preserveAspectRatio,
            style = style,
            transform = transform,
            id = id,
            width = width,
            height = height,
        )

    /**
     * Wrap [root] in a fully-indexed [SvgDocument]. Equivalent to
     * `SvgDocument.wrap(root)`, kept on [Build] for namespace
     * consistency.
     */
    public fun document(root: SvgSvg): SvgDocument = SvgDocument.wrap(root)

    /**
     * Build a document via a DSL block. The block must call exactly
     * one [svg] to declare the root.
     *
     * ```
     * Build.document {
     *     svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
     *         circle(cx = 50f, cy = 50f, r = 25f, style = Style(fill = Paint.Solid(...)))
     *     }
     * }
     * ```
     */
    public fun document(block: context(DocumentScope) () -> Unit): SvgDocument {
        val ds = DocumentScope()
        with(ds) { block() }
        val root =
            requireNotNull(ds.root) {
                "Build.document { ... } block must declare a root <svg>"
            }
        return SvgDocument.wrap(root)
    }

    /**
     * Mint a fresh, detached [SvgG] by running [block] in a new
     * [ContainerScope] and wrapping the collected children. Returns
     * the node — it is NOT appended to any surrounding scope. Use
     * the result as an [SvgDocument.append] or [SvgDocument.replace]
     * payload. For scope-appending use the
     * `context(ContainerScope) fun g(...)` builder in `BuildDsl.kt`.
     */
    @DslTwin public fun g(
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        id: String? = null,
        href: String? = null,
        block: context(ContainerScope) () -> Unit,
    ): SvgG {
        val inner = ContainerScope()
        with(inner) { block() }
        return g(inner.children.toPersistentList(), style, transform, id, href)
    }

    /**
     * Mint a fresh, detached [SvgDefs] by running [block] in a new
     * [ContainerScope] and wrapping the collected children. Returns
     * the node — it is NOT appended to any surrounding scope. Use
     * the result as an [SvgDocument.append] or [SvgDocument.replace]
     * payload. For scope-appending use the
     * `context(ContainerScope) fun defs(...)` builder in `BuildDsl.kt`.
     */
    @DslTwin public fun defs(
        id: String? = null,
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        block: context(ContainerScope) () -> Unit,
    ): SvgDefs {
        val inner = ContainerScope()
        with(inner) { block() }
        return defs(inner.children.toPersistentList(), style, transform, id)
    }

    /**
     * Mint a fresh, detached [SvgSymbol] by running [block] in a new
     * [ContainerScope] and wrapping the collected children. Returns
     * the node — it is NOT appended to any surrounding scope. Use
     * the result as an [SvgDocument.append] or [SvgDocument.replace]
     * payload. For scope-appending use the
     * `context(ContainerScope) fun symbol(...)` builder in `BuildDsl.kt`.
     */
    @DslTwin public fun symbol(
        id: String? = null,
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        block: context(ContainerScope) () -> Unit,
    ): SvgSymbol {
        val inner = ContainerScope()
        with(inner) { block() }
        return symbol(inner.children.toPersistentList(), viewBox, preserveAspectRatio, style, transform, id)
    }

    /**
     * Mint a fresh, detached [SvgMarker] by running [block] in a new
     * [ContainerScope] and wrapping the collected children.
     *
     * Returns the node detached — it is NOT appended to any surrounding scope.
     * Use the result as an [SvgDocument.append] or [SvgDocument.replace] payload.
     * For in-scope appending use the DSL-context `marker(...)` builder.
     * See [Build.marker] (the `ImmutableList` overload) for parameter semantics.
     */
    @DslTwin public fun marker(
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
        block: context(ContainerScope) () -> Unit,
    ): SvgMarker {
        val inner = ContainerScope()
        with(inner) { block() }
        return marker(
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
        )
    }

    /**
     * Mint a fresh, detached [SvgClipPath] by running [block] in a new
     * [ContainerScope] and wrapping the collected children. Returns
     * the node — it is NOT appended to any surrounding scope. Use
     * the result as an [SvgDocument.append] or [SvgDocument.replace]
     * payload. For scope-appending use the
     * `context(ContainerScope) fun clipPath(...)` builder in `BuildDsl.kt`.
     */
    @DslTwin public fun clipPath(
        id: String? = null,
        units: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
        transform: Affine = Affine.identity(),
        style: Style = Style(),
        block: context(ContainerScope) () -> Unit,
    ): SvgClipPath {
        val inner = ContainerScope()
        with(inner) { block() }
        return clipPath(inner.children.toPersistentList(), id, units, style, transform)
    }

    /**
     * Mint a fresh, detached [SvgText] by running [block] in a new
     * [TextScope] and assembling the collected runs. Returns the node —
     * it is NOT appended to any surrounding scope. Use the result as
     * an [SvgDocument.append] or [SvgDocument.replace] payload. For
     * scope-appending use the
     * `context(ContainerScope) fun text(...)` builder in `BuildDsl.kt`.
     */
    @DslTwin public fun text(
        x: Float = 0f,
        y: Float = 0f,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        block: context(TextScope) () -> Unit,
    ): SvgText {
        val ts = TextScope()
        with(ts) { block() }
        return text(x, y, ts.runs.toPersistentList(), style, transform, id)
    }

    /**
     * Mint a fresh, detached [SvgLinearGradient] by running [block] in a
     * new [GradientScope] and assembling the collected stops. Returns the
     * node — it is NOT appended to any surrounding scope. Use the result
     * as an [SvgDocument.append] or [SvgDocument.replace] payload. For
     * scope-appending use the
     * `context(ContainerScope) fun linearGradient(...)` builder in `BuildDsl.kt`.
     */
    @DslTwin public fun linearGradient(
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
        block: context(GradientScope) () -> Unit,
    ): SvgLinearGradient {
        val gs = GradientScope()
        with(gs) { block() }
        return linearGradient(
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
        )
    }

    /**
     * Mint a fresh, detached [SvgRadialGradient] by running [block] in a
     * new [GradientScope] and assembling the collected stops. Returns the
     * node — it is NOT appended to any surrounding scope. Use the result
     * as an [SvgDocument.append] or [SvgDocument.replace] payload. For
     * scope-appending use the
     * `context(ContainerScope) fun radialGradient(...)` builder in `BuildDsl.kt`.
     */
    @DslTwin public fun radialGradient(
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
        block: context(GradientScope) () -> Unit,
    ): SvgRadialGradient {
        val gs = GradientScope()
        with(gs) { block() }
        return radialGradient(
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
        )
    }

    /**
     * Mint a fresh, detached [SvgSvg] by running [block] in a new
     * [ContainerScope] and wrapping the collected children. Returns
     * the node — it is NOT appended to any surrounding scope. Use
     * the result as an [SvgDocument.append] or [SvgDocument.replace]
     * payload. For scope-appending, declare the root inside
     * `Build.document { svg(viewBox) { ... } }` instead.
     */
    public fun svg(
        viewBox: Rect?,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        id: String? = null,
        block: context(ContainerScope) () -> Unit,
    ): SvgSvg {
        val inner = ContainerScope()
        with(inner) { block() }
        return svg(viewBox, inner.children.toPersistentList(), preserveAspectRatio, style, transform, id)
    }
}
