package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.NestedSvgViewport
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
import com.parsleyj.vektor.core.model.SvgNode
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
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf

private const val NESTED_SVG_CLIP_PREFIX = "__vektor-nested-svg-viewport-"

/**
 * A lowered nested `<svg>` ([g] carrying [viewport]) written back as
 * `<svg>` (ADR-0028 §1 and amendment): the synthetic viewport clip group skipped, and
 * the inner fit group's children written directly. A translation becomes
 * `x` and `y`. Any other transform goes on a `<g>` around the `<svg>`,
 * because SVG 1.1 has no `transform` there; it stays on an `<svg>` that a
 * `<use>` names, whose copy would leave the `<g>` behind, and next to a
 * `transform-origin` that is not in the matrix. Returns null
 * after a warning when [g] no longer has the shape the parser builds, so
 * the caller writes it as `<g>`.
 */
internal fun nestedSvgElement(
    g: SvgG,
    viewport: NestedSvgViewport,
    scope: WriteScope,
): XmlNode.Element? {
    val inner = nestedSvgContent(g, viewport)
    if (inner == null) {
        scope.unsupported(SVG_ELEMENT, g.id, "no longer matches its nested <svg> lowering; written as <g>")
        return null
    }
    val placement = g.transform
    val isTranslation = isTranslation(placement)
    val keepsTransform = !isTranslation && (g.nodeId in scope.useTargets || g.style.transformOrigin != null)
    val svg =
        element(
            SVG_ELEMENT,
            if (keepsTransform) {
                g
            } else {
                g.copy(transform = Affine.identity())
            },
            scope,
            buildList {
                if (isTranslation) {
                    attr("x", offset(placement.e))
                    attr("y", offset(placement.f))
                }
                if (viewport.sizeAuthored) {
                    attr("width", num(viewport.size.width))
                    attr("height", num(viewport.size.height))
                }
                attr("viewBox", viewport.viewBox?.let(::viewBox))
                attr("preserveAspectRatio", preserveAspectRatio(viewport.preserveAspectRatio))
            },
            g.style,
            children(inner.children, scope.inside(g)),
        )
    return if (isTranslation || keepsTransform) {
        svg
    } else {
        XmlNode.Element(GROUP_ELEMENT, listOf(XmlAttribute("transform", matrix(placement))), listOf(svg))
    }
}

internal fun isTranslation(a: Affine): Boolean = a.a == 1f && a.b == 0f && a.c == 0f && a.d == 1f

/** [v] as a coordinate, or null for the default 0, which is then omitted. */
private fun offset(v: Float): String? =
    if (v == 0f) {
        null
    } else {
        num(v)
    }

/** The inner fit group of [g], or null when [g]'s shape does not match [viewport]. */
private fun nestedSvgContent(
    g: SvgG,
    viewport: NestedSvgViewport,
): SvgG? {
    val single = g.children.singleOrNull()?.let(::asGroup) ?: return null
    val clipped = single.style.clipPath != null
    val inner =
        if (clipped) {
            clippedInner(single, viewport.size)
        } else {
            single
        }
    val overflowClips = g.style.overflow != Overflow.VISIBLE && g.style.overflow != Overflow.AUTO
    val fit = viewport.viewBox?.let { viewBoxFit(it, viewport.size, viewport.preserveAspectRatio) } ?: Affine.identity()
    val shapeMatches = clipped == (viewport.sizeAuthored && overflowClips)
    return inner?.let {
        if (shapeMatches && it.transform == fit && it.style == Style() && it.id == null && it.data.isEmpty()) {
            it
        } else {
            null
        }
    }
}

/**
 * The inner group under the synthetic viewport clip group [clipGroup], or
 * null unless the group holds exactly the parser's clip — a default
 * `<clipPath>` with one default `rect(0, 0, w, h)` sized to [size] — then
 * the inner group.
 */
private fun clippedInner(
    clipGroup: SvgG,
    size: Size,
): SvgG? {
    if (clipGroup.children.size != 2) {
        return null
    }
    val clip = asClipPath(clipGroup.children[0]) ?: return null
    val id = clip.id ?: return null
    val rect = clip.children.singleOrNull()?.let(::asRect) ?: return null
    val expectedRect = SvgRect(rect.nodeId, 0f, 0f, size.width, size.height)
    val expectedClip = SvgClipPath(clip.nodeId, id, persistentListOf(expectedRect))
    val synthetic =
        id.startsWith(NESTED_SVG_CLIP_PREFIX) &&
            clipGroup.style == Style(clipPath = ClipPathValue.Ref(id)) &&
            rect == expectedRect &&
            clip == expectedClip
    return if (synthetic) {
        asGroup(clipGroup.children[1])
    } else {
        null
    }
}

private fun asGroup(node: SvgNode): SvgG? =
    when (node) {
        is SvgG -> node

        is SvgSvg, is SvgDefs, is SvgSymbol, is SvgClipPath, is SvgMask, is SvgUse, is SvgText,
        is SvgLinearGradient, is SvgRadialGradient, is SvgCircle, is SvgRect, is SvgEllipse, is SvgLine,
        is SvgPolygon, is SvgPolyline, is SvgPath, is SvgImage, is SvgTitle, is SvgDesc, is SvgMetadata,
        is SvgMarker, is SvgFilter, is SvgPattern, is SvgSolidColor, is SvgView,
        -> null
    }

private fun asClipPath(node: SvgNode): SvgClipPath? =
    when (node) {
        is SvgClipPath -> node

        is SvgSvg, is SvgDefs, is SvgSymbol, is SvgG, is SvgMask, is SvgUse, is SvgText,
        is SvgLinearGradient, is SvgRadialGradient, is SvgCircle, is SvgRect, is SvgEllipse, is SvgLine,
        is SvgPolygon, is SvgPolyline, is SvgPath, is SvgImage, is SvgTitle, is SvgDesc, is SvgMetadata,
        is SvgMarker, is SvgFilter, is SvgPattern, is SvgSolidColor, is SvgView,
        -> null
    }

private fun asRect(node: SvgNode): SvgRect? =
    when (node) {
        is SvgRect -> node

        is SvgSvg, is SvgDefs, is SvgSymbol, is SvgG, is SvgClipPath, is SvgMask, is SvgUse, is SvgText,
        is SvgLinearGradient, is SvgRadialGradient, is SvgCircle, is SvgEllipse, is SvgLine,
        is SvgPolygon, is SvgPolyline, is SvgPath, is SvgImage, is SvgTitle, is SvgDesc, is SvgMetadata,
        is SvgMarker, is SvgFilter, is SvgPattern, is SvgSolidColor, is SvgView,
        -> null
    }
