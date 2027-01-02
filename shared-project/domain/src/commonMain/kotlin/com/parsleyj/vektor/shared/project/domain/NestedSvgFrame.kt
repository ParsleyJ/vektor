package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.internal.domain.inverseOrNull
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.internal.domain.withEffectOf
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.model.internal.domain.withTransform
import com.parsleyj.vektor.document.model.internal.domain.withTransformOf
import com.parsleyj.vektor.document.model.internal.domain.withViewport
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.document.projection.internal.domain.nestedViewportOf
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.Renderable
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
    val fit =
        viewport.viewBox?.let { viewBoxFit(viewBox = it, canvas = viewport.size, par = viewport.preserveAspectRatio) }
            ?: Affine.identity()
    val clips = viewport.sizeAuthored && node.style.overflow != Overflow.VISIBLE && node.style.overflow != Overflow.AUTO
    val clip =
        if (clips) {
            Rect(x = 0f, y = 0f, width = viewport.size.width, height = viewport.size.height)
        } else {
            null
        }
    return NestedSvgFrame(fit = fit, clip = clip)
}

/** A nested viewport with the positive dimensions authored on the use. */
internal fun viewportSizedForUse(
    target: SvgG,
    use: SvgUse,
): SvgG {
    val viewport = target.viewport ?: return target
    val width = positiveDimension(value = use.width) ?: viewport.size.width
    val height = positiveDimension(value = use.height) ?: viewport.size.height
    val sizeAuthored =
        viewport.sizeAuthored || positiveDimension(value = use.width) != null ||
            positiveDimension(value = use.height) != null
    return target.withViewport(
        viewport = viewport.copy(size = Size(width = width, height = height), sizeAuthored = sizeAuthored),
    )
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
            bounds = unionMappedBounds(children = children),
        )
    val clip = frame.clip ?: return listOf(element = fitted)
    val clipped =
        Container(
            nodeId = node.nodeId,
            ctm = Affine.identity(),
            children = persistentListOf(fitted),
            bounds = frame.fit.apply(r = fitted.bounds),
            clip =
                ClipDefinition(
                    children =
                        persistentListOf(
                            ClipChild(
                                path =
                                    ShapeGeometry.sharpRectPath(
                                        x = clip.x,
                                        y = clip.y,
                                        w = clip.width,
                                        h = clip.height,
                                    ),
                                ctm = Affine.identity(),
                                fillRule = FillRule.NonZero,
                            ),
                        ),
                ),
        )
    return listOf(element = clipped)
}

/**
 * The candidate re-expressed in the content space behind [fit]: a `new` region authored in
 * the element's user space maps back through the viewBox fit, so the root lands in the same
 * place as on the no-effects path, where the candidate rides the outer container. A singular
 * fit leaves the region unclipped — nothing renders under a singular fit anyway.
 */
private fun EnableBackground.inContentSpace(fit: Affine): EnableBackground =
    when (this) {
        is EnableBackground.New ->
            EnableBackground.New(
                region =
                    region?.let { box ->
                        fit.inverseOrNull()?.apply(r = box)
                    },
            )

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
                    bounds = unionMappedBounds(children = children),
                    clip =
                        ClipDefinition(
                            children =
                                persistentListOf(
                                    ClipChild(
                                        path =
                                            ShapeGeometry.sharpRectPath(
                                                x = clip.x,
                                                y = clip.y,
                                                w = clip.width,
                                                h = clip.height,
                                            ),
                                        ctm = inverse,
                                        fillRule = FillRule.NonZero,
                                    ),
                                ),
                        ),
                )
            listOf(element = clipped)
        } ?: children
    val effectNode =
        node
            .withStyleOf(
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
                        enableBackground = node.style.enableBackground?.inContentSpace(fit = frame.fit),
                    ),
            ).withTransformOf(transform = frame.fit)
    val viewport = nestedViewportOf(node = node)
    val effected =
        ContainerProjection.container(
            node = effectNode,
            children = clippedChildren,
            scope = scope.inside(viewport = viewport, placement = frame.fit),
        )
            ?: return null
    return ContainerProjection.container(
        // The filter, clip, mask and effect all rode the inner container;
        // the outer one must not apply them a second time. Neither may it
        // carry the backdrop-root candidate — that rode the inner one.
        node =
            node
                .withStyleOf(
                    style = node.style.copy(filter = null, clipPath = null, mask = null, enableBackground = null),
                ).withEffectOf(effect = null),
        children = listOf(element = effected),
        scope = scope,
    )
}
