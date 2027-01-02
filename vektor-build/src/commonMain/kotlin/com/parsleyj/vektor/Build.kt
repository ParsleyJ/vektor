// Friend-path seam: this module calls `internal` vektor-core symbols (e.g. the
// node constructors and `NodeId.mint`) because vektor-build/build.gradle.kts
// passes vektor-core's outputs as friend modules to every compilation. Nothing
// in the Kotlin sources declares this; see CONTEXT.md and that build file.
//
// The factories below are the source of truth for the generated builders, read
// by the build-twins-ksp processor in build-logic from these parameter lists,
// one parameter per line:
// - `@DetachedBlock` list overloads get their detached-block form
//   `Build.name(..., block)` as an extension on `Build` (BuildDetached.kt);
// - `@DslTwin` factories, and those detached forms unless `twin = false`, get
//   their scope-appending `context(ContainerScope)` twins (BuildDslTwins.kt).
package com.parsleyj.vektor

import com.parsleyj.vektor.build.DocumentScope
import com.parsleyj.vektor.build.PathScope
import com.parsleyj.vektor.build.internal.inbound.DetachedBlock
import com.parsleyj.vektor.build.internal.inbound.DslTwin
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
import com.parsleyj.vektor.core.paint.ColorInterpolation
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.EnableBackground
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/** Prefix that turns an element id into a local IRI reference. */
private const val LOCAL_REF_PREFIX: String = "#"

/**
 * The single public mint point for SVG model values.
 *
 * Two complementary surfaces share this object:
 *
 * * The **imperative factories** ([circle], [rect], [svg], [document],
 *   ...) mint nodes and documents with freshly allocated `NodeId`s —
 *   for callers holding already-built children or values, who cannot
 *   use the block form.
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
 * The `@DetachedBlock` list factories here get a generated detached `Build.name(..., block)`
 * form, an extension on [Build] in `BuildDetachedKt`, that returns the constructed node instead
 * of appending it to a surrounding scope. The `context(ContainerScope)` DSL twins are generated
 * from the `@DslTwin` factories and from those detached forms.
 */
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
        effect: String? = null,
    ): SvgCircle =
        SvgCircle(
            nodeId = NodeId.mint(),
            cx = cx,
            cy = cy,
            r = r,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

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
        effect: String? = null,
    ): SvgRect =
        SvgRect(
            nodeId = NodeId.mint(),
            x = x,
            y = y,
            width = width,
            height = height,
            rx = rx,
            ry = ry,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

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
        effect: String? = null,
    ): SvgEllipse =
        SvgEllipse(
            nodeId = NodeId.mint(),
            cx = cx,
            cy = cy,
            rx = rx,
            ry = ry,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

    /** Mint a fresh [SvgLine] with a new [NodeId]. */
    @DslTwin public fun line(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        effect: String? = null,
    ): SvgLine =
        SvgLine(
            nodeId = NodeId.mint(),
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

    /** Mint a fresh [SvgPolygon] with a new [NodeId]. */
    @DslTwin public fun polygon(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        effect: String? = null,
    ): SvgPolygon =
        SvgPolygon(
            nodeId = NodeId.mint(),
            points = points,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

    /** Mint a fresh [SvgPolyline] with a new [NodeId]. */
    @DslTwin public fun polyline(
        points: ImmutableList<Point>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        effect: String? = null,
    ): SvgPolyline =
        SvgPolyline(
            nodeId = NodeId.mint(),
            points = points,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

    /**
     * Mint a fresh [SvgPath] with a new [NodeId] from already-built
     * [PathData], for callers who already hold built path data. DSL
     * consumers use the `path { moveTo(...) }` block instead.
     */
    public fun path(
        d: PathData,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        effect: String? = null,
    ): SvgPath = SvgPath(nodeId = NodeId.mint(), d = d, style = style, transform = transform, id = id, effect = effect)

    /**
     * Mint a fresh [SvgPath] via the [PathScope] command DSL:
     * `Build.path { moveTo(0f, 0f); lineTo(10f, 0f); close() }`.
     */
    @DslTwin public fun path(
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        effect: String? = null,
        block: context(PathScope) () -> Unit,
    ): SvgPath {
        val scope = PathScope()
        with(receiver = scope) { block() }
        return path(
            d = scope.toPathData(),
            style = style,
            transform = transform,
            id = id,
            effect = effect,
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
        effect: String? = null,
    ): SvgImage =
        SvgImage(
            nodeId = NodeId.mint(),
            href = href,
            x = x,
            y = y,
            width = width,
            height = height,
            preserveAspectRatio = preserveAspectRatio,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

    /**
     * Mint a fresh [SvgText] with a new [NodeId] from already-built
     * [runs], for callers who already hold built text runs. DSL consumers
     * use the `text(x, y) { +"content" }` block instead.
     */
    @DetachedBlock(param = "runs", scope = "TextScope")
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
        effect: String? = null,
    ): SvgText =
        SvgText(
            nodeId = NodeId.mint(),
            x = x,
            y = y,
            runs = runs,
            style = style,
            transform = transform,
            id = id,
            xList = xList,
            yList = yList,
            dxList = dxList,
            dyList = dyList,
            rotate = rotate,
            textLength = textLength,
            lengthAdjust = lengthAdjust,
            effect = effect,
        )

    /**
     * Mint a fresh [SvgG] with a new [NodeId] wrapping the given
     * [children].
     *
     * Callers holding an already-built [children] list use this form
     * directly; DSL consumers use `ContainerScope.g { ... }` instead.
     */
    @DetachedBlock(param = "children", scope = "ContainerScope")
    public fun g(
        children: ImmutableList<SvgNode>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        /** The `<a>` hyperlink target this group carries, or `null`. */
        href: String? = null,
        effect: String? = null,
        enableBackground: EnableBackground? = null,
    ): SvgG =
        SvgG(
            nodeId = NodeId.mint(),
            children = children,
            style = style.withEnableBackground(enableBackground = enableBackground),
            transform = transform,
            id = id,
            href = href,
            effect = effect,
        )

    /**
     * Mint a fresh [SvgClipPath] with a new [NodeId] wrapping the given
     * [children].
     */
    @DetachedBlock(param = "children", scope = "ContainerScope")
    public fun clipPath(
        children: ImmutableList<SvgNode>,
        id: String? = null,
        units: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        effect: String? = null,
    ): SvgClipPath =
        SvgClipPath(
            nodeId = NodeId.mint(),
            id = id,
            children = children,
            clipPathUnits = units,
            style = style,
            transform = transform,
            effect = effect,
        )

    /**
     * Mint a fresh [SvgMask] with a new [NodeId] wrapping the given
     * [children].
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
        effect: String? = null,
    ): SvgMask =
        SvgMask(
            nodeId = NodeId.mint(),
            id = id,
            children = children,
            maskUnits = maskUnits,
            maskContentUnits = maskContentUnits,
            x = x,
            y = y,
            width = width,
            height = height,
            style = style,
            transform = transform,
            effect = effect,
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
    @DetachedBlock(param = "children", scope = "ContainerScope")
    public fun marker(
        children: ImmutableList<SvgNode>,
        id: String? = null,
        refX: Length = Length(value = 0f, unit = LengthUnit.USER),
        refY: Length = Length(value = 0f, unit = LengthUnit.USER),
        markerWidth: Length = Length(value = 3f, unit = LengthUnit.USER),
        markerHeight: Length = Length(value = 3f, unit = LengthUnit.USER),
        markerUnits: MarkerUnits = MarkerUnits.STROKE_WIDTH,
        orient: MarkerOrient = MarkerOrient.Angle(degrees = 0f),
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        effect: String? = null,
    ): SvgMarker =
        SvgMarker(
            nodeId = NodeId.mint(),
            id = id,
            children = children,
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
            effect = effect,
        )

    /**
     * Mint a fresh [SvgFilter] with a new [NodeId].
     *
     * The produced node is definitional — it projects to nothing and is
     * resolved only when an element references it via
     * `Style(filter = FilterValue.Ref(id))`. DSL consumers use the generated
     * `filter(...)` twin, typically inside a `<defs>` block.
     *
     * @param id The SVG `id=` string by which elements reference this
     *   filter (`url(#id)`). `null` means the filter is unreachable by
     *   reference — valid but useless.
     * @param primitives The filter primitives in execution order. An empty
     *   list produces a no-op filter.
     * @param colorInterpolationLinear Filter working space: `true` for linearRGB,
     *   `false` for sRGB, or `null` to inherit from the definition's parent.
     *   A primitive can override this via [FilterPrimitive.colorInterpolationLinear].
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
        colorInterpolationLinear: Boolean? = null,
    ): SvgFilter =
        SvgFilter(
            nodeId = NodeId.mint(),
            id = id,
            primitives = primitives,
            transform = transform,
            x = x,
            y = y,
            width = width,
            height = height,
            filterUnits = filterUnits,
            primitiveUnits = primitiveUnits,
            colorInterpolationOverride = colorInterpolationLinear,
        )

    /**
     * Mint a fresh [SvgSolidColor] with a new [NodeId].
     *
     * The produced node is a definitional paint server — it projects to
     * nothing and is resolved only when an element references it via
     * `fill="url(#id)"` / `stroke="url(#id)"`. Typical usage: place the node
     * inside a `<defs>` block and reference its [id] from element paints.
     * Mirrors [filter].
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
    ): SvgSolidColor =
        SvgSolidColor(
            nodeId = NodeId.mint(),
            id = id,
            solidColor = solidColor,
            solidOpacity = solidOpacity,
            transform = transform,
        )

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
        effect: String? = null,
    ): SvgUse =
        SvgUse(
            nodeId = NodeId.mint(),
            href = href.removePrefix(prefix = LOCAL_REF_PREFIX),
            x = x,
            y = y,
            width = width,
            height = height,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

    /**
     * Mint a fresh [SvgSymbol] with a new [NodeId] wrapping the given
     * [children].
     */
    @DetachedBlock(param = "children", scope = "ContainerScope")
    public fun symbol(
        children: ImmutableList<SvgNode>,
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        effect: String? = null,
        enableBackground: EnableBackground? = null,
    ): SvgSymbol =
        SvgSymbol(
            nodeId = NodeId.mint(),
            children = children,
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
            style = style.withEnableBackground(enableBackground = enableBackground),
            transform = transform,
            id = id,
            effect = effect,
        )

    /**
     * Mint a fresh [SvgView] with a new [NodeId].
     *
     * The produced node is a definitional named viewport — it projects to
     * nothing and is consulted only when the document is rendered by a
     * referenced view id (`file.svg#viewId`), where its [viewBox] /
     * [preserveAspectRatio] replace the root's for the canvas fit.
     * Mirrors [symbol].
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
    ): SvgView =
        SvgView(
            nodeId = NodeId.mint(),
            id = id,
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
            transform = transform,
        )

    /**
     * Mint a fresh [SvgLinearGradient] with a new [NodeId]. Unset
     * attributes stay `null` (the `href` template chain and the spec
     * defaults resolve them at projection). [href] accepts both
     * `"#base"` and the bare id.
     */
    @DetachedBlock(param = "stops", scope = "GradientScope")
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
        colorInterpolation: ColorInterpolation? = null,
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
            href = href?.removePrefix(prefix = LOCAL_REF_PREFIX),
            stops = stops,
            color = color,
            colorInterpolation = colorInterpolation,
        )

    /** Mint a fresh [SvgRadialGradient] — see [linearGradient] for the contract. */
    @DetachedBlock(param = "stops", scope = "GradientScope")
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
        colorInterpolation: ColorInterpolation? = null,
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
            href = href?.removePrefix(prefix = LOCAL_REF_PREFIX),
            stops = stops,
            color = color,
            colorInterpolation = colorInterpolation,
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
        style: Style = Style(),
        viewBox: Rect? = null,
        preserveAspectRatio: PreserveAspectRatio? = null,
        effect: String? = null,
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
            href = href?.removePrefix(prefix = LOCAL_REF_PREFIX),
            transform = transform,
            style = style,
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
            effect = effect,
        )

    /**
     * Mint a fresh [SvgDefs] with a new [NodeId] wrapping the given
     * [children].
     */
    @DetachedBlock(param = "children", scope = "ContainerScope")
    public fun defs(
        children: ImmutableList<SvgNode>,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        effect: String? = null,
    ): SvgDefs =
        SvgDefs(
            nodeId = NodeId.mint(),
            children = children,
            style = style,
            transform = transform,
            id = id,
            effect = effect,
        )

    /** Mint a fresh [SvgTitle] with a new [NodeId]. */
    @DslTwin public fun title(
        text: String,
        id: String? = null,
    ): SvgTitle = SvgTitle(nodeId = NodeId.mint(), text = text, id = id)

    /** Mint a fresh [SvgDesc] with a new [NodeId]. */
    @DslTwin public fun desc(
        text: String,
        id: String? = null,
    ): SvgDesc = SvgDesc(nodeId = NodeId.mint(), text = text, id = id)

    /** Mint a fresh [SvgMetadata] with a new [NodeId]. */
    @DslTwin public fun metadata(
        rawXml: String,
        id: String? = null,
    ): SvgMetadata = SvgMetadata(nodeId = NodeId.mint(), rawXml = rawXml, id = id)

    /**
     * Mint a fresh [SvgSvg] with a new [NodeId] wrapping the given [children].
     *
     * @param viewBox The `viewBox` attribute value; `null` means no viewBox is
     *   declared and [VektorPipeline.toCanvas] should receive [Affine.identity].
     * @param children The direct child nodes, in document order.
     * @param preserveAspectRatio Fit policy applied by [viewBoxFit] when [viewBox]
     *   is non-null. Defaults to [PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
     * @param style Presentation attributes for the `<svg>` element.
     * @param transform Node-local affine applied before the canvas-fit transform.
     * @param effect The app-registered shader effect name (`vk:effect`), or `null`.
     * @param enableBackground The `enable-background` attribute — [EnableBackground.New]
     *   marks a candidate backdrop root for shader effects (ADR-0037, Decision 4),
     *   [EnableBackground.Accumulate] or `null` leaves none. Folded into [style];
     *   the parameter wins when both are given.
     */
    @DetachedBlock(param = "children", scope = "ContainerScope", twin = false)
    public fun svg(
        viewBox: Rect?,
        children: ImmutableList<SvgNode>,
        preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
        style: Style = Style(),
        transform: Affine = Affine.identity(),
        id: String? = null,
        width: Length? = null,
        height: Length? = null,
        effect: String? = null,
        enableBackground: EnableBackground? = null,
    ): SvgSvg =
        SvgSvg(
            nodeId = NodeId.mint(),
            viewBox = viewBox,
            children = children,
            preserveAspectRatio = preserveAspectRatio,
            style = style.withEnableBackground(enableBackground = enableBackground),
            transform = transform,
            id = id,
            width = width,
            height = height,
            effect = effect,
        )

    /**
     * Wrap [root] in a fully-indexed [SvgDocument]. Equivalent to
     * `SvgDocument.fromRoot(root)`, kept on [Build] for namespace
     * consistency.
     */
    public fun document(root: SvgSvg): SvgDocument = SvgDocument.fromRoot(root = root)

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
        with(receiver = ds) { block() }
        val root =
            requireNotNull(value = ds.root) {
                "Build.document { ... } block must declare a root <svg>"
            }
        return SvgDocument.fromRoot(root = root)
    }
}

/**
 * [this] style with a factory's dedicated `enableBackground` attribute
 * folded in. The parameter wins when given; `null` leaves the style's own
 * field untouched, so a caller that built the style with
 * `Style(enableBackground = …)` keeps it.
 */
private fun Style.withEnableBackground(enableBackground: EnableBackground?): Style =
    if (enableBackground == null) {
        this
    } else {
        copy(enableBackground = enableBackground)
    }
