package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.PatternContentUnits
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf

/** Builds a [SvgG] for modules that share the document model. */
@InternalVektorApi
public fun svgG(
    nodeId: NodeId,
    children: ImmutableList<SvgNode>,
    style: Style = Style(),
    transform: Affine = Affine.identity(),
    id: String? = null,
    href: String? = null,
    data: ImmutableMap<String, String> = persistentMapOf(),
    effect: String? = null,
    viewport: NestedSvgViewport? = null,
): SvgG =
    SvgG(
        nodeId = nodeId,
        children = children,
        style = style,
        transform = transform,
        id = id,
        href = href,
        data = data,
        effect = effect,
        viewport = viewport,
    )

/** Builds a [SvgPattern] for modules that share the document model. */
@InternalVektorApi
public fun svgPattern(
    nodeId: NodeId,
    id: String?,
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
    data: ImmutableMap<String, String> = persistentMapOf(),
    style: Style = Style(),
    viewBox: Rect? = null,
    preserveAspectRatio: PreserveAspectRatio? = null,
    effect: String? = null,
): SvgPattern =
    SvgPattern(
        nodeId = nodeId,
        id = id,
        tile = tile,
        x = x,
        y = y,
        width = width,
        height = height,
        patternUnits = patternUnits,
        patternContentUnits = patternContentUnits,
        patternTransform = patternTransform,
        href = href,
        transform = transform,
        data = data,
        style = style,
        viewBox = viewBox,
        preserveAspectRatio = preserveAspectRatio,
        effect = effect,
    )

/** Replaces the SVG `id` of any node and keeps its concrete type when the call is narrowed by [when]. */
@InternalVektorApi
public fun SvgNode.withId(id: String?): SvgNode =
    when (this) {
        is SvgSvg -> copy(id = id)
        is SvgG -> copy(id = id)
        is SvgDefs -> copy(id = id)
        is SvgSymbol -> copy(id = id)
        is SvgClipPath -> copy(id = id)
        is SvgMask -> copy(id = id)
        is SvgMarker -> copy(id = id)
        is SvgFilter -> copy(id = id)
        is SvgUse -> copy(id = id)
        is SvgCircle -> copy(id = id)
        is SvgRect -> copy(id = id)
        is SvgEllipse -> copy(id = id)
        is SvgLine -> copy(id = id)
        is SvgPolygon -> copy(id = id)
        is SvgPolyline -> copy(id = id)
        is SvgPath -> copy(id = id)
        is SvgImage -> copy(id = id)
        is SvgText -> copy(id = id)
        is SvgTitle -> copy(id = id)
        is SvgDesc -> copy(id = id)
        is SvgMetadata -> copy(id = id)
        is SvgLinearGradient -> copy(id = id)
        is SvgRadialGradient -> copy(id = id)
        is SvgPattern -> copy(id = id)
        is SvgSolidColor -> copy(id = id)
        is SvgView -> copy(id = id)
    }

/** Replaces the style of any stylable node when the receiver is only known as [SvgNode]. */
@InternalVektorApi
public fun SvgNode.withStyleOf(style: Style): SvgNode =
    when (this) {
        is SvgContainer -> withStyle(style = style)
        is SvgGraphic -> withStyle(style = style)
        is SvgPattern -> copy(style = style)
        is SvgUse -> copy(style = style)
        is SvgFilter,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgSolidColor,
        is SvgView,
        -> this
    }

/** Replaces the style of any stylable node when the receiver is only known as [SvgStylable]. */
@InternalVektorApi
public fun SvgNode.withEffectOf(effect: String?): SvgNode =
    when (this) {
        is SvgContainer -> withEffect(effect = effect)
        is SvgGraphic -> withEffect(effect = effect)
        is SvgPattern -> copy(effect = effect)
        is SvgUse -> copy(effect = effect)
        is SvgFilter,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgSolidColor,
        is SvgView,
        -> this
    }

/** Replaces the children of a node when the receiver is only known as [SvgNode]. */
@InternalVektorApi
public fun SvgNode.withChildrenOf(newChildren: ImmutableList<SvgNode>): SvgNode =
    when (this) {
        is SvgContainer -> withChildren(newChildren = newChildren)
        is SvgGraphic,
        is SvgUse,
        is SvgFilter,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        -> this
    }

/** Replaces the style of a container and keeps its container type. */
@InternalVektorApi
public fun SvgContainer.withStyleOf(style: Style): SvgContainer =
    when (this) {
        is SvgSvg -> copy(style = style)
        is SvgG -> copy(style = style)
        is SvgClipPath -> copy(style = style)
        is SvgMask -> copy(style = style)
        is SvgMarker -> copy(style = style)
        is SvgDefs -> copy(style = style)
        is SvgSymbol -> copy(style = style)
    }

@InternalVektorApi
public fun SvgContainer.withTransformOf(transform: Affine): SvgContainer =
    when (this) {
        is SvgSvg -> copy(transform = transform)
        is SvgG -> copy(transform = transform)
        is SvgClipPath -> copy(transform = transform)
        is SvgMask -> copy(transform = transform)
        is SvgMarker -> copy(transform = transform)
        is SvgDefs -> copy(transform = transform)
        is SvgSymbol -> copy(transform = transform)
    }

@InternalVektorApi
public fun SvgContainer.withEffectOf(effect: String?): SvgContainer =
    when (this) {
        is SvgSvg -> copy(effect = effect)
        is SvgG -> copy(effect = effect)
        is SvgClipPath -> copy(effect = effect)
        is SvgMask -> copy(effect = effect)
        is SvgMarker -> copy(effect = effect)
        is SvgDefs -> copy(effect = effect)
        is SvgSymbol -> copy(effect = effect)
    }

@InternalVektorApi
public fun SvgSvg.withStyleOf(style: Style): SvgSvg = copy(style = style)

@InternalVektorApi
public fun SvgSvg.withChildrenOf(newChildren: ImmutableList<SvgNode>): SvgSvg = copy(children = newChildren)

@InternalVektorApi
public fun SvgG.withChildrenOf(newChildren: ImmutableList<SvgNode>): SvgG = copy(children = newChildren)

@InternalVektorApi
public fun SvgPattern.withTile(tile: ImmutableList<SvgNode>): SvgPattern = copy(tile = tile)

@InternalVektorApi
public fun SvgPattern.withPatternTransform(patternTransform: Affine?): SvgPattern =
    copy(patternTransform = patternTransform)

@InternalVektorApi
public fun SvgMarker.withChildrenOf(newChildren: ImmutableList<SvgNode>): SvgMarker = copy(children = newChildren)

@InternalVektorApi
public fun SvgText.withRuns(runs: ImmutableList<com.parsleyj.vektor.document.model.SvgTextRun>): SvgText =
    copy(runs = runs)

@InternalVektorApi
public fun SvgImage.withHref(href: ImageRef): SvgImage = copy(href = href)

@InternalVektorApi
public fun SvgG.withViewport(viewport: NestedSvgViewport?): SvgG = copy(viewport = viewport)

@InternalVektorApi
public fun SvgFilter.withPrimitivesAndColorInterpolation(
    primitives: ImmutableList<FilterPrimitive>,
    colorInterpolationOverride: Boolean?,
): SvgFilter = copy(primitives = primitives, colorInterpolationOverride = colorInterpolationOverride)

@InternalVektorApi
public fun SvgFilter.colorInterpolationOverrideOrNull(): Boolean? = colorInterpolationOverride

@InternalVektorApi
public fun SvgLinearGradient.withStopsAndColorInterpolation(
    stops: ImmutableList<com.parsleyj.vektor.document.model.SvgStop>,
    colorInterpolation: ColorInterpolation?,
): SvgLinearGradient = copy(stops = stops, colorInterpolation = colorInterpolation)

@InternalVektorApi
public fun SvgRadialGradient.withStopsAndColorInterpolation(
    stops: ImmutableList<com.parsleyj.vektor.document.model.SvgStop>,
    colorInterpolation: ColorInterpolation?,
): SvgRadialGradient = copy(stops = stops, colorInterpolation = colorInterpolation)

/** Edits the fields a `<use>` expansion rewrites without exposing its constructor. */
@InternalVektorApi
public fun SvgUse.withEdits(
    nodeId: NodeId = this.nodeId,
    id: String? = this.id,
    data: ImmutableMap<String, String> = this.data,
    effect: String? = this.effect,
    style: Style = this.style,
): SvgUse =
    copy(
        nodeId = nodeId,
        id = id,
        data = data,
        effect = effect,
        style = style,
    )

/** Rewrites the common fields of a graphic when a `<use>` is inlined over it. */
@InternalVektorApi
public fun SvgGraphic.withInlineValues(
    nodeId: NodeId,
    id: String?,
    data: ImmutableMap<String, String>,
    transform: Affine,
    style: Style,
    effect: String?,
): SvgGraphic =
    when (this) {
        is SvgCircle -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
        is SvgRect -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
        is SvgEllipse -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
        is SvgLine -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
        is SvgPolygon -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
        is SvgPolyline -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
        is SvgPath -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
        is SvgImage -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
        is SvgText -> copy(nodeId = nodeId, id = id, data = data, transform = transform, style = style, effect = effect)
    }
