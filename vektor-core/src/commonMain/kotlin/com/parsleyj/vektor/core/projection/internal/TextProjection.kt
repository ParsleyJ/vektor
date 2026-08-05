package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.projection.ProjectionScope
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.resolved
import kotlinx.collections.immutable.toPersistentList

/**
 * Geometry lowering for `<text>` into a [TextLike] (#267, split from
 * `ProjectGeometry.kt`).
 *
 * A stateless collaborator of `BasicShapesProjectGeometry`, sibling to
 * [ShapeProjection] and [ImageProjection]. The tspan-tree flattening itself
 * lives in [TextFlattening]; this object is the thin layer that turns the
 * flattened runs plus the element's clip into the [TextLike] the renderer
 * consumes.
 *
 * Bounds are the construction-time, glyph-less estimate — core cannot measure
 * glyphs (R5) — which is why `<text>` cannot go through [ShapeProjection]'s
 * `pathLike` assembler and why the viewport cull declines to cull it.
 */
internal object TextProjection {
    /**
     * Project a `<text>` to a [TextLike]: the tspan tree flattens to
     * ordered `ResolvedTextRun`s (via [TextFlattening.flatten]), each
     * carrying the pen controls of its tspan chain (absolute x/y reset,
     * accumulated dx/dy applied to the chain's FIRST text run) and a
     * fully-folded style (tspan layers replace unset fields over the
     * element's cascaded style). Text with no non-empty content projects
     * to nothing, as does text whose `clip-path` resolves to Hidden.
     */
    fun text(
        node: SvgText,
        scope: ProjectionScope,
    ): TextLike? {
        val flattened = TextFlattening.flatten(node, scope.doc, scope.onIssue)
        val runs = flattened.runs
        if (runs.isEmpty()) return null
        val resolved = node.style.resolved()
        val anchor = Point(node.x, node.y)
        val estimate = TextFlattening.estimatedBounds(anchor, runs)
        val clipDefinition =
            when (
                val clip =
                    ClipProjection.resolve(
                        scope.doc,
                        node.style.clipPath,
                        estimate,
                        scope.visited,
                        scope.clipChildren(),
                        fontSize = resolved.fontSize,
                    )
            ) {
                ClipProjection.ClipResolution.Hidden -> return null
                ClipProjection.ClipResolution.None -> null
                is ClipProjection.ClipResolution.Clipped -> clip.definition
            }
        return TextLike(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, scope.rootViewBox),
            anchor = anchor,
            runs = runs.toPersistentList(),
            textAnchor = resolved.textAnchor,
            writingMode = resolved.writingMode,
            localBounds = estimate,
            opacity = resolved.opacity,
            clip = clipDefinition,
            lengthGroups = flattened.lengthGroups.toPersistentList(),
        )
    }
}
