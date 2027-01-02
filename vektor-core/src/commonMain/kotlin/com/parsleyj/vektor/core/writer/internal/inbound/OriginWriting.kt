package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Size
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
 * (ADR-0027, amendments). It stays a property where the projection does not use it or where the point
 * is not known here: in percent without a known [viewport], and in `em` or `ex`, which can depend on an
 * inherited font size.
 */
internal fun originInMatrix(
    node: SvgNode,
    viewport: Size?,
): SvgNode =
    when (node) {
        is SvgG, is SvgUse, is SvgGraphic -> {
            if (originIsKnown(node = node, viewport = viewport)) {
                node.withFoldedOrigin(viewport = viewport)
            } else {
                node
            }
        }

        is SvgSvg, is SvgDefs, is SvgSymbol, is SvgClipPath, is SvgMask, is SvgMarker, is SvgPattern, is SvgGradient,
        is SvgSolidColor, is SvgFilter, is SvgView, is SvgTitle, is SvgDesc, is SvgMetadata,
        -> {
            node
        }
    }

/**
 * [root] with its `transform-origin` as a property: without one, browsers turn the outermost `<svg>` around
 * the middle of its box. An origin counts from the corner of that box, where the `viewBox` starts, but the
 * transform of a root without one acts around the point 0,0.
 */
internal fun withStatedOrigin(root: SvgSvg): SvgSvg =
    if (root.style.transformOrigin != null || isTranslation(a = root.transform)) {
        root
    } else {
        val x = OriginComponent.Len(length = Length(value = 0f - (root.viewBox?.x ?: 0f), unit = LengthUnit.USER))
        val y = OriginComponent.Len(length = Length(value = 0f - (root.viewBox?.y ?: 0f), unit = LengthUnit.USER))
        root.copy(style = root.style.copy(transformOrigin = TransformOrigin(x = x, y = y)))
    }

/** Whether the origin of [node] moves its drawing by an amount that is known for an element in [viewport]. */
private fun originIsKnown(
    node: SvgStylable,
    viewport: Size?,
): Boolean =
    node.style.transformOrigin?.let {
        !isTranslation(a = node.transform) &&
            isKnown(component = it.x, viewport = viewport) &&
            isKnown(component = it.y, viewport = viewport)
    }
        ?: false

private fun isKnown(
    component: OriginComponent,
    viewport: Size?,
): Boolean =
    when (component) {
        is OriginComponent.Percent -> {
            viewport != null
        }

        is OriginComponent.Len -> {
            when (component.length.unit) {
                LengthUnit.EM, LengthUnit.EX -> false

                LengthUnit.PERCENT -> viewport != null

                LengthUnit.USER, LengthUnit.PX, LengthUnit.PT, LengthUnit.PC, LengthUnit.MM, LengthUnit.CM, LengthUnit.IN,
                -> true
            }
        }
    }

internal fun transformOrigin(o: TransformOrigin): String =
    "${originComponent(component = o.x)} ${originComponent(component = o.y)}"

private fun originComponent(component: OriginComponent): String =
    when (component) {
        is OriginComponent.Percent -> percent(fraction = component.fraction)
        is OriginComponent.Len -> length(l = component.length)
    }
