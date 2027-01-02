package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.internal.domain.isCollapsed
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.internal.domain.issueValue
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGraphic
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
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.internal.domain.withChildren
import com.parsleyj.vektor.core.model.internal.domain.withNodeId
import com.parsleyj.vektor.core.model.internal.domain.withStyle
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.StyleAccumulator
import com.parsleyj.vektor.core.style.internal.domain.StyleProp
import com.parsleyj.vektor.core.style.internal.domain.displayProp
import com.parsleyj.vektor.core.style.internal.domain.fillProp
import com.parsleyj.vektor.core.style.internal.domain.mapPainters
import com.parsleyj.vektor.core.style.internal.domain.opacityProp
import com.parsleyj.vektor.core.style.internal.domain.presentationProps
import com.parsleyj.vektor.core.style.internal.domain.strokeProp
import com.parsleyj.vektor.core.style.internal.domain.within
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentList

/**
 * Inline a graphics-leaf target: the clone carries the use's
 * NodeId, the composed [transform] and the folded [style]. Total over
 * [SvgGraphic] — no unreachable arms.
 */
internal fun inlineShape(
    use: SvgUse,
    target: SvgGraphic,
    transform: Affine,
    style: Style,
): SvgGraphic {
    val effect = target.effect ?: use.effect
    return when (target) {
        is SvgCircle -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }

        is SvgRect -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }

        is SvgEllipse -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }

        is SvgLine -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }

        is SvgPolygon -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }

        is SvgPolyline -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }

        is SvgPath -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }

        is SvgImage -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }

        is SvgText -> {
            target.copy(
                nodeId = use.nodeId,
                id = use.id,
                data = use.data,
                transform = transform,
                style = style,
                effect = effect,
            )
        }
    }
}

/** Whether folding would change the ordering of a shader and its surrounding effects. */
internal fun needsShapeEffectWrapper(
    use: SvgUse,
    target: SvgGraphic,
): Boolean =
    (use.effect != null && (target.effect != null || target.style.hasLayerEffects())) ||
        (target.effect != null && use.style.hasLayerEffects())

private fun Style.hasLayerEffects(): Boolean = opacity != null || filter != null || clipPath != null || mask != null
