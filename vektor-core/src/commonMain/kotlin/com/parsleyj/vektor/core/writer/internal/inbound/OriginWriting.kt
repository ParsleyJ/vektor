package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.projection.internal.domain.withFoldedOrigin
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.TransformOrigin

/**
 * [node] with its `transform-origin` worked into its transform, since SVG 1.1 has no such property
 * (ADR-0027, amendment). It stays a property where the projection does not use it or where the point
 * is not known here: without a root [viewBox], and in `em` or `ex`, which can depend on an inherited font size.
 */
internal fun originInMatrix(
    node: SvgNode,
    viewBox: Rect?,
): SvgNode =
    when (node) {
        is SvgSvg, is SvgG, is SvgUse, is SvgGraphic -> {
            if (viewBox != null && originActsAlone(node)) {
                node.withFoldedOrigin(viewBox)
            } else {
                node
            }
        }

        is SvgDefs, is SvgSymbol, is SvgClipPath, is SvgMask, is SvgMarker, is SvgPattern, is SvgGradient,
        is SvgSolidColor, is SvgFilter, is SvgView, is SvgTitle, is SvgDesc, is SvgMetadata,
        -> {
            node
        }
    }

/** Whether the origin of [node] moves its drawing by an amount that only the root `viewBox` decides. */
private fun originActsAlone(node: SvgStylable): Boolean =
    node.style.transformOrigin?.let { !isTranslation(node.transform) && !isFontRelative(it.x) && !isFontRelative(it.y) } ?: false

private fun isFontRelative(component: OriginComponent): Boolean =
    when (component) {
        is OriginComponent.Percent -> false
        is OriginComponent.Len -> component.length.unit == LengthUnit.EM || component.length.unit == LengthUnit.EX
    }

internal fun transformOrigin(o: TransformOrigin): String = "${originComponent(o.x)} ${originComponent(o.y)}"

private fun originComponent(component: OriginComponent): String =
    when (component) {
        is OriginComponent.Percent -> percent(component.fraction)
        is OriginComponent.Len -> length(component.length)
    }
