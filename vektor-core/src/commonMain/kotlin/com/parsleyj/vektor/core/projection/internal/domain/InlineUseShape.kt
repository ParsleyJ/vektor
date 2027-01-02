package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.internal.domain.isCollapsed
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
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
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.withChildren
import com.parsleyj.vektor.document.model.internal.domain.withInlineValues
import com.parsleyj.vektor.document.model.internal.domain.withNodeId
import com.parsleyj.vektor.document.model.internal.domain.withStyle
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.internal.domain.StyleAccumulator
import com.parsleyj.vektor.document.style.internal.domain.StyleProp
import com.parsleyj.vektor.document.style.internal.domain.displayProp
import com.parsleyj.vektor.document.style.internal.domain.fillProp
import com.parsleyj.vektor.document.style.internal.domain.mapPainters
import com.parsleyj.vektor.document.style.internal.domain.opacityProp
import com.parsleyj.vektor.document.style.internal.domain.presentationProps
import com.parsleyj.vektor.document.style.internal.domain.strokeProp
import com.parsleyj.vektor.document.style.internal.domain.within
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
    return target.withInlineValues(
        nodeId = use.nodeId,
        id = use.id,
        data = use.data,
        transform = transform,
        style = style,
        effect = effect,
    )
}

/** Whether folding would change the ordering of a shader and its surrounding effects. */
internal fun needsShapeEffectWrapper(
    use: SvgUse,
    target: SvgGraphic,
): Boolean =
    (use.effect != null && (target.effect != null || target.style.hasLayerEffects())) ||
        (target.effect != null && use.style.hasLayerEffects())

private fun Style.hasLayerEffects(): Boolean = opacity != null || filter != null || clipPath != null || mask != null
