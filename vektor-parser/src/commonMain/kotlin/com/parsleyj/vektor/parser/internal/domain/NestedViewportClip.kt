package com.parsleyj.vektor.parser.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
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
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.replace
import kotlinx.collections.immutable.persistentListOf

private const val NESTED_VIEWPORT_CLIP_ID_PREFIX = "__vektor-nested-svg-viewport-"

/**
 * The only child of a lowered nested `<svg>`: its [inner] fit group, behind the
 * synthetic clip of [viewport] when [overflow] asks for one.
 */
internal fun clippedToViewport(
    inner: SvgNode,
    viewport: NestedSvgViewport?,
    overflow: Overflow?,
): SvgNode {
    if (viewport == null || !clipsContent(viewport, overflow)) {
        return inner
    }
    val clipRect = Build.rect(x = 0f, y = 0f, width = viewport.size.width, height = viewport.size.height)
    val clipId = "$NESTED_VIEWPORT_CLIP_ID_PREFIX${clipRect.nodeId}"
    val clipNode = Build.clipPath(children = persistentListOf(clipRect), id = clipId)
    return Build.g(persistentListOf(clipNode, inner), style = Style(clipPath = ClipPathValue.Ref(clipId)))
}

/**
 * This document with the viewport clip of the node [nodeId] brought in line with
 * its `overflow`, when that node is a lowered nested `<svg>`; otherwise unchanged.
 * For the cascade, which can change `overflow` after the clip was built.
 */
internal fun SvgDocument.withViewportClipUpdated(nodeId: NodeId): SvgDocument {
    val nested = findById(nodeId)?.let(::asGroup) ?: return this
    val viewport = nested.viewport ?: return this
    val content = asGroup(nested.children.single()) ?: return this
    val isClipped = content.style.clipPath != null
    if (isClipped == clipsContent(viewport, nested.style.overflow)) {
        return this
    }
    val inner =
        if (isClipped) {
            content.children.last()
        } else {
            content
        }
    return replace(content.nodeId, clippedToViewport(inner, viewport, nested.style.overflow))
}

/**
 * Whether the content is clipped to [viewport]. Not without an authored size
 * (matching resvg). `overflow:auto` behaves as `visible` on SVG viewport elements
 * (SVG 2 §14.3.3; resvg structure/svg/nested-svg-with-overflow-auto agrees), so
 * only the unset default, `hidden` and `scroll` clip.
 */
private fun clipsContent(
    viewport: NestedSvgViewport,
    overflow: Overflow?,
): Boolean = viewport.sizeAuthored && overflow != Overflow.VISIBLE && overflow != Overflow.AUTO

private fun asGroup(node: SvgNode): SvgG? =
    when (node) {
        is SvgG -> node

        is SvgSvg,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgGraphic,
        is SvgUse,
        is SvgFilter,
        is SvgGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> null
    }
