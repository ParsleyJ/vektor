package com.parsleyj.vektor.document.model.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.NodeId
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
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.ImmutableMap

/**
 * Return a copy of [this] node carrying [nodeId] in place of its own —
 * the polymorphic identity rewrite the `<use>` deep-clone builds on
 * (one definition used twice must not produce colliding identities).
 * Pairs with [withChildren][com.parsleyj.vektor.document.model.internal.domain.withChildren] for whole-subtree re-minting.
 * The exhaustive `when` flags every newly-added node subtype at compile
 * time.
 */
@InternalVektorApi
public fun SvgNode.withNodeId(nodeId: NodeId): SvgNode =
    when (this) {
        is SvgSvg -> copy(nodeId = nodeId)
        is SvgG -> copy(nodeId = nodeId)
        is SvgDefs -> copy(nodeId = nodeId)
        is SvgSymbol -> copy(nodeId = nodeId)
        is SvgClipPath -> copy(nodeId = nodeId)
        is SvgMask -> copy(nodeId = nodeId)
        is SvgMarker -> copy(nodeId = nodeId)
        is SvgFilter -> copy(nodeId = nodeId)
        is SvgUse -> copy(nodeId = nodeId)
        is SvgCircle -> copy(nodeId = nodeId)
        is SvgRect -> copy(nodeId = nodeId)
        is SvgEllipse -> copy(nodeId = nodeId)
        is SvgLine -> copy(nodeId = nodeId)
        is SvgPolygon -> copy(nodeId = nodeId)
        is SvgPolyline -> copy(nodeId = nodeId)
        is SvgPath -> copy(nodeId = nodeId)
        is SvgImage -> copy(nodeId = nodeId)
        is SvgText -> copy(nodeId = nodeId)
        is SvgTitle -> copy(nodeId = nodeId)
        is SvgDesc -> copy(nodeId = nodeId)
        is SvgMetadata -> copy(nodeId = nodeId)
        is SvgLinearGradient -> copy(nodeId = nodeId)
        is SvgRadialGradient -> copy(nodeId = nodeId)
        is SvgPattern -> copy(nodeId = nodeId)
        is SvgSolidColor -> copy(nodeId = nodeId)
        is SvgView -> copy(nodeId = nodeId)
    }

/**
 * Return a copy of [this] stylable node carrying [style] in place of its
 * own. The cross-cutting `style` rewriter — one member of the rewriter
 * family alongside [withNodeId], [withChildren][com.parsleyj.vektor.document.model.internal.domain.withChildren], and
 * [withTransform] — backing [Attributes.Style][com.parsleyj.vektor.document.model.Attributes.Style]'s set side. The exhaustive
 * `when` flags every newly-added stylable subtype at compile time.
 */
@InternalVektorApi
public fun SvgStylable.withStyle(style: Style): SvgStylable =
    when (this) {
        is SvgSvg -> copy(style = style)
        is SvgG -> copy(style = style)
        is SvgDefs -> copy(style = style)
        is SvgSymbol -> copy(style = style)
        is SvgClipPath -> copy(style = style)
        is SvgMask -> copy(style = style)
        is SvgMarker -> copy(style = style)
        is SvgPattern -> copy(style = style)
        is SvgUse -> copy(style = style)
        is SvgCircle -> copy(style = style)
        is SvgRect -> copy(style = style)
        is SvgEllipse -> copy(style = style)
        is SvgLine -> copy(style = style)
        is SvgPolygon -> copy(style = style)
        is SvgPolyline -> copy(style = style)
        is SvgPath -> copy(style = style)
        is SvgImage -> copy(style = style)
        is SvgText -> copy(style = style)
    }

/**
 * Return a copy of [this] stylable node carrying [effect] in place of its
 * own. The cross-cutting `effect` rewriter — one member of the rewriter
 * family alongside [withStyle] and
 * [withTransform] — backing
 * [Attributes.Effect][com.parsleyj.vektor.document.model.Attributes.Effect]'s set side. The exhaustive
 * `when` flags every newly-added stylable subtype at compile time.
 */
@InternalVektorApi
public fun SvgStylable.withEffect(effect: String?): SvgStylable =
    when (this) {
        is SvgContainer -> withContainerEffect(effect = effect)
        is SvgGraphic -> withGraphicEffect(effect = effect)
        is SvgPattern -> copy(effect = effect)
        is SvgUse -> copy(effect = effect)
    }

private fun SvgContainer.withContainerEffect(effect: String?): SvgContainer =
    when (this) {
        is SvgSvg -> copy(effect = effect)
        is SvgG -> copy(effect = effect)
        is SvgDefs -> copy(effect = effect)
        is SvgSymbol -> copy(effect = effect)
        is SvgClipPath -> copy(effect = effect)
        is SvgMask -> copy(effect = effect)
        is SvgMarker -> copy(effect = effect)
    }

private fun SvgGraphic.withGraphicEffect(effect: String?): SvgGraphic =
    when (this) {
        is SvgCircle -> copy(effect = effect)
        is SvgRect -> copy(effect = effect)
        is SvgEllipse -> copy(effect = effect)
        is SvgLine -> copy(effect = effect)
        is SvgPolygon -> copy(effect = effect)
        is SvgPolyline -> copy(effect = effect)
        is SvgPath -> copy(effect = effect)
        is SvgImage -> copy(effect = effect)
        is SvgText -> copy(effect = effect)
    }

/**
 * Return a copy of [this] node carrying [transform] in place of its own.
 * The cross-cutting `transform` rewriter — one member of the rewriter
 * family alongside [withNodeId], [withChildren][com.parsleyj.vektor.document.model.internal.domain.withChildren], and
 * [withStyle] — backing [Attributes.Transform][com.parsleyj.vektor.document.model.Attributes.Transform]'s set side. The exhaustive
 * `when` flags every newly-added node subtype at compile time — the same
 * set [withNodeId] lists, including the gradient and a11y nodes whose
 * `transform` is present but meaningless.
 */
@InternalVektorApi
public fun SvgNode.withTransform(transform: Affine): SvgNode =
    when (this) {
        is SvgSvg -> copy(transform = transform)
        is SvgG -> copy(transform = transform)
        is SvgDefs -> copy(transform = transform)
        is SvgSymbol -> copy(transform = transform)
        is SvgClipPath -> copy(transform = transform)
        is SvgMask -> copy(transform = transform)
        is SvgMarker -> copy(transform = transform)
        is SvgFilter -> copy(transform = transform)
        is SvgUse -> copy(transform = transform)
        is SvgCircle -> copy(transform = transform)
        is SvgRect -> copy(transform = transform)
        is SvgEllipse -> copy(transform = transform)
        is SvgLine -> copy(transform = transform)
        is SvgPolygon -> copy(transform = transform)
        is SvgPolyline -> copy(transform = transform)
        is SvgPath -> copy(transform = transform)
        is SvgImage -> copy(transform = transform)
        is SvgText -> copy(transform = transform)
        is SvgTitle -> copy(transform = transform)
        is SvgDesc -> copy(transform = transform)
        is SvgMetadata -> copy(transform = transform)
        is SvgLinearGradient -> copy(transform = transform)
        is SvgRadialGradient -> copy(transform = transform)
        is SvgPattern -> copy(transform = transform)
        is SvgSolidColor -> copy(transform = transform)
        is SvgView -> copy(transform = transform)
    }

/**
 * Return a copy of [this] node carrying [data] in place of its own. The
 * cross-cutting `data` rewriter, the same shape as [withTransform], backing
 * [Attributes.Data][com.parsleyj.vektor.document.model.Attributes.Data] and
 * [Attributes.data][com.parsleyj.vektor.document.model.Attributes.data].
 *
 * The 26 subtypes are split across the two sealed sub-hierarchies
 * ([SvgGraphic], [SvgContainer]) and the rest, so each exhaustive `when`
 * stays under the detekt complexity limit. None has an `else`, so a new
 * subtype still breaks the build at every site.
 */
@InternalVektorApi
public fun SvgNode.withData(data: ImmutableMap<String, String>): SvgNode =
    when (this) {
        is SvgGraphic -> withGraphicData(data = data)
        is SvgContainer -> withContainerData(data = data)
        is SvgUse -> copy(data = data)
        is SvgFilter -> copy(data = data)
        is SvgTitle -> copy(data = data)
        is SvgDesc -> copy(data = data)
        is SvgMetadata -> copy(data = data)
        is SvgLinearGradient -> copy(data = data)
        is SvgRadialGradient -> copy(data = data)
        is SvgPattern -> copy(data = data)
        is SvgSolidColor -> copy(data = data)
        is SvgView -> copy(data = data)
    }

/** [withData] for the drawable leaves: one branch per [SvgGraphic] subtype. */
private fun SvgGraphic.withGraphicData(data: ImmutableMap<String, String>): SvgNode =
    when (this) {
        is SvgCircle -> copy(data = data)
        is SvgRect -> copy(data = data)
        is SvgEllipse -> copy(data = data)
        is SvgLine -> copy(data = data)
        is SvgPolygon -> copy(data = data)
        is SvgPolyline -> copy(data = data)
        is SvgPath -> copy(data = data)
        is SvgImage -> copy(data = data)
        is SvgText -> copy(data = data)
    }

/** [withData] for the container nodes: one branch per [SvgContainer] subtype. */
private fun SvgContainer.withContainerData(data: ImmutableMap<String, String>): SvgNode =
    when (this) {
        is SvgSvg -> copy(data = data)
        is SvgG -> copy(data = data)
        is SvgDefs -> copy(data = data)
        is SvgSymbol -> copy(data = data)
        is SvgClipPath -> copy(data = data)
        is SvgMask -> copy(data = data)
        is SvgMarker -> copy(data = data)
    }
