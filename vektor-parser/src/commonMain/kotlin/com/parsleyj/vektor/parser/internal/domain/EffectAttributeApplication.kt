package com.parsleyj.vektor.parser.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.set

/**
 * Write the captured `vk:effect` names onto the stylable nodes of the freshly
 * built [root], one [Attributes.Effect] set per recorded [NodeId]. Returns
 * [root] unchanged when nothing was recorded, so documents without
 * `vk:effect` are not rebuilt.
 *
 * Only the graphic and container elements can carry the attribute — the a11y
 * nodes and the paint servers never render, so a name recorded on one of
 * them is skipped, the same unknown-attribute handling any unread attribute
 * gets. The exhaustive `when` (no `else`) flags a new node subtype at
 * compile time instead of silently dropping its effect name.
 */
internal fun applyEffectAttributes(
    effectAttrs: Map<NodeId, String>,
    root: SvgSvg,
): SvgSvg {
    if (effectAttrs.isEmpty()) {
        return root
    }
    val original = Build.document(root = root)
    var doc = original
    original.walk { node ->
        when (node) {
            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
            is SvgMask,
            is SvgMarker,
            is SvgPattern,
            is SvgUse,
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgPath,
            is SvgImage,
            is SvgText,
            -> {
                effectAttrs[node.nodeId]?.let { effect ->
                    doc =
                        doc.set(id = node.nodeId, attr = Attributes.Effect, value = effect)
                }
            }

            is SvgFilter,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgSolidColor,
            is SvgView,
            -> {
                Unit
            }
        }
    }
    return doc.root
}
