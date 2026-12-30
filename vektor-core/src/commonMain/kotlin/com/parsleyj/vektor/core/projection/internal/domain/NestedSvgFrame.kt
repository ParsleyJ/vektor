package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.internal.domain.inverseOrNull
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.EnableBackground
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/** The content transform and optional viewport clip of a nested SVG. */
internal class NestedSvgFrame(
    internal val fit: Affine,
    internal val clip: Rect?,
)

/** The frame to apply to [node]'s children, or null when it establishes no viewport. */
internal fun nestedSvgFrame(node: SvgG): NestedSvgFrame? {
    val viewport = node.viewport ?: return null
    val fit = viewport.viewBox?.let { viewBoxFit(it, viewport.size, viewport.preserveAspectRatio) } ?: Affine.identity()
    val clips = viewport.sizeAuthored && node.style.overflow != Overflow.VISIBLE && node.style.overflow != Overflow.AUTO
    val clip =
        if (clips) {
            Rect(0f, 0f, viewport.size.width, viewport.size.height)
        } else {
            null
        }
    return NestedSvgFrame(fit, clip)
}

/** A nested viewport with the positive dimensions authored on the use. */
internal fun viewportSizedForUse(
    target: SvgG,
    use: SvgUse,
): SvgG {
    val viewport = target.viewport ?: return target
    val width = positiveDimension(use.width) ?: viewport.size.width
    val height = positiveDimension(use.height) ?: viewport.size.height
    val sizeAuthored = viewport.sizeAuthored || positiveDimension(use.width) != null || positiveDimension(use.height) != null
    return target.copy(viewport = viewport.copy(size = Size(width, height), sizeAuthored = sizeAuthored))
}

private fun positiveDimension(value: Float?): Float? =
    if (value != null && value > 0f) {
        value
    } else {
        null
    }

/** Place [children] in [frame], preserving the viewport clip outside the fit. */
internal fun nestedSvgContent(
    node: SvgG,
    frame: NestedSvgFrame,
    children: List<Renderable>,
): List<Renderable> {
    val fitted =
        Container(
            nodeId = node.nodeId,
            ctm = frame.fit,
            children = children.toPersistentList(),
            bounds = unionMappedBounds(children),
        )
    val clip = frame.clip ?: return listOf(fitted)
    val clipped =
        Container(
            nodeId = node.nodeId,
            ctm = Affine.identity(),
            children = persistentListOf(fitted),
            bounds = frame.fit.apply(fitted.bounds),
            clip =
                ClipDefinition(
                    persistentListOf(
                        ClipChild(
                            ShapeGeometry.sharpRectPath(clip.x, clip.y, clip.width, clip.height),
                            Affine.identity(),
                            FillRule.NonZero,
                        ),
                    ),
                ),
        )
    return listOf(clipped)
}

/**
 * The candidate re-expressed in the content space behind [fit]: a `new` region authored in
 * the element's user space maps back through the viewBox fit, so the root lands in the same
 * place as on the no-effects path, where the candidate rides the outer container. A singular
 * fit leaves the region unclipped — nothing renders under a singular fit anyway.
 */
private fun EnableBackground.inContentSpace(fit: Affine): EnableBackground =
    when (this) {
        is EnableBackground.New -> EnableBackground.New(region?.let { box -> fit.inverseOrNull()?.apply(box) })
        EnableBackground.Accumulate -> EnableBackground.Accumulate
    }

/**
 * The filter, clip path and mask measure in content space. The viewport clip is
 * applied before them so a filter shadow can extend beyond it.
 */
internal fun nestedSvgWithEffects(
    node: SvgG,
    frame: NestedSvgFrame,
    children: List<Renderable>,
    scope: ProjectionScope,
): Container? {
    val inverse = frame.fit.inverseOrNull() ?: return null
    val clippedChildren =
        frame.clip?.let { clip ->
            val clipped =
                Container(
                    nodeId = node.nodeId,
                    ctm = Affine.identity(),
                    children = children.toPersistentList(),
                    bounds = unionMappedBounds(children),
                    clip =
                        ClipDefinition(
                            persistentListOf(
                                ClipChild(
                                    ShapeGeometry.sharpRectPath(clip.x, clip.y, clip.width, clip.height),
                                    inverse,
                                    FillRule.NonZero,
                                ),
                            ),
                        ),
                )
            listOf(clipped)
        } ?: children
    val effectNode =
        node.copy(
            transform = frame.fit,
            style =
                Style(
                    filter = node.style.filter,
                    clipPath = node.style.clipPath,
                    mask = node.style.mask,
                    color = node.style.color,
                    fontSize = node.style.fontSize,
                    // The backdrop-root candidate rides the INNER container,
                    // the one that also carries the element's own shader
                    // step: a container's own step must not make it a root,
                    // and here candidate and reader are the same container.
                    // The region is authored in the element's user space,
                    // but the inner container's user space is the content
                    // space BEHIND the viewBox fit, so the region is mapped
                    // back through the fit to land where the no-effects path
                    // (root on the outer container) puts it.
                    enableBackground = node.style.enableBackground?.inContentSpace(frame.fit),
                ),
        )
    val viewport = nestedViewportOf(node)
    val effected = ContainerProjection.container(effectNode, clippedChildren, scope.inside(viewport, frame.fit)) ?: return null
    return ContainerProjection.container(
        // The filter, clip, mask and effect all rode the inner container;
        // the outer one must not apply them a second time. Neither may it
        // carry the backdrop-root candidate — that rode the inner one.
        node.copy(style = node.style.copy(filter = null, clipPath = null, mask = null, enableBackground = null), effect = null),
        listOf(effected),
        scope,
    )
}
