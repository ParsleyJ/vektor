package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import com.parsleyj.vektor.core.ClipDefinition
import com.parsleyj.vektor.core.FillRule

/**
 * Materialize a [ClipDefinition] as one Compose [Path]: the UNION of
 * each child's fill region (its path under its ctm and clip-rule,
 * intersected with the child's own chained clip), finally intersected
 * with the definition's chained clip. Path booleans via
 * [Path.combine] give TRUE geometric set operations — overlapping
 * children and even-odd rules compose correctly, unlike subpath
 * concatenation.
 *
 * **Gotcha:** [translate]'s cache shares [Path] instances; every child
 * path is COPIED (`addPath` into a fresh [Path]) before the transform
 * mutates it.
 */
internal fun buildClipRegion(
    translate: (com.parsleyj.vektor.core.PathData) -> Path,
    definition: ClipDefinition,
): Path {
    var union: Path? = null
    for (child in definition.children) {
        val shaped =
            Path().apply {
                addPath(translate(child.path))
                fillType =
                    when (child.fillRule) {
                        FillRule.NonZero -> androidx.compose.ui.graphics.PathFillType.NonZero
                        FillRule.EvenOdd -> androidx.compose.ui.graphics.PathFillType.EvenOdd
                    }
                transform(child.ctm.toComposeMatrix())
            }
        val childRegion =
            child.intersect?.let { chained ->
                Path.combine(PathOperation.Intersect, shaped, buildClipRegion(translate, chained))
            } ?: shaped
        union = union?.let { Path.combine(PathOperation.Union, it, childRegion) } ?: childRegion
    }
    // The projection never emits an empty children list, but an empty
    // path (clips everything) is the right defensive value.
    val total = union ?: Path()
    return definition.intersect?.let { chained ->
        Path.combine(PathOperation.Intersect, total, buildClipRegion(translate, chained))
    } ?: total
}
