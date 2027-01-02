package com.parsleyj.vektor.parser.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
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
import com.parsleyj.vektor.document.set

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
