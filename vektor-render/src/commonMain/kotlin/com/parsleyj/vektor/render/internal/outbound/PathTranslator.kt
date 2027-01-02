package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.PathOperation
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.arcToCubics
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.document.style.FillRule

/**
 * Convert VeKTor's [PathData] into a Compose [Path], memoizing the
 * result so identical (structurally equal) [PathData] values share a
 * single decoded [Path] instance within one translator. Arcs lower to
 * cubic segments in the emitted [Path].
 *
 * The cache is bounded to [MAX_ENTRIES] with least-recently-used
 * eviction (every path-heavy document mints distinct [PathData]
 * values, so unbounded growth is real). Keys are structural — common
 * Kotlin has no identity hash.
 *
 * **Usage:** confine one instance to a single draw pass on a single
 * thread. [ComposeCanvasRenderer.draw] allocates a fresh translator
 * per call and threads it through that pass.
 *
 * **Gotcha — NOT thread-safe; never share across concurrent renders.**
 * The cache is a plain mutable [LinkedHashMap] with no synchronization.
 * Sharing one instance across draws that may run concurrently is a
 * data race: this is exactly the defect fixed by dropping
 * the process-wide Koin `single { PathTranslator() }` binding in favour
 * of per-draw confinement. Do NOT re-introduce that single, and do NOT
 * hand one translator to two coroutines/threads.
 *
 * **Gotcha — cached [Path] instances are shared and must not be mutated
 * in place.** [translate] returns the same [Path] object for equal
 * [PathData] within the pass; a caller that sets `fillType` or applies
 * a transform must do so on a defensive copy (`addPath` into a fresh
 * [Path]), or one node clobbers another's render (see
 * [ComposeCanvasRenderer]'s `drawPath` and [buildClipRegion]).
 */
internal class PathTranslator {
    private val cache = LinkedHashMap<PathData, Path>()

    /**
     * Returns the Compose [Path] for [data], translating on cache miss.
     * Equal [data] yields the SAME shared [Path] instance — copy before
     * mutating it (see class doc). Not safe for concurrent calls.
     */
    internal fun translate(data: PathData): Path {
        val hit = cache.remove(data)
        if (hit != null) {
            // Re-insert to refresh recency (LinkedHashMap keeps
            // insertion order; oldest-first iteration = LRU eviction).
            cache[data] = hit
            return hit
        }
        val built = build(data = data)
        cache[data] = built
        if (cache.size > MAX_ENTRIES) {
            val eldest = cache.keys.first()
            cache.remove(eldest)
        }
        return built
    }

    /**
     * Materialize a [ClipDefinition] as one Compose [Path]: the UNION of
     * each child's fill region (its path and clip-rule, intersected with the
     * child's own chained clip in local space, then mapped by its ctm), finally intersected
     * with the definition's chained clip. Path booleans via
     * [Path.combine] give TRUE geometric set operations — overlapping
     * children and even-odd rules compose correctly, unlike subpath
     * concatenation.
     *
     * Each child path comes from this translator's own per-draw cache
     * (via [translate]); the clip region shares the translator's
     * single-draw, single-thread confinement (see class doc — NOT
     * thread-safe).
     *
     * **Gotcha:** [translate]'s cache shares [Path] instances; every child
     * path is COPIED (`addPath` into a fresh [Path]) before the transform
     * mutates it.
     */
    internal fun buildClipRegion(definition: ClipDefinition): Path {
        var union: Path? = null
        for (child in definition.children) {
            // The chained clip lives in the child's local space, like its path:
            // intersect there, then map the result through the child's ctm.
            val local =
                Path().apply {
                    addPath(path = translate(data = child.path))
                    fillType =
                        when (child.fillRule) {
                            FillRule.NonZero -> PathFillType.NonZero
                            FillRule.EvenOdd -> PathFillType.EvenOdd
                        }
                }
            val childRegion =
                child.intersect
                    ?.let { chained ->
                        Path.combine(
                            operation = PathOperation.Intersect,
                            path1 = local,
                            path2 = buildClipRegion(definition = chained),
                        )
                    }
                    ?: local
            childRegion.transform(matrix = child.ctm.toComposeMatrix())
            union =
                union?.let { Path.combine(operation = PathOperation.Union, path1 = it, path2 = childRegion) }
                    ?: childRegion
        }
        // The projection never emits an empty children list, but an empty
        // path (clips everything) is the right defensive value.
        val total = union ?: Path()
        return definition.intersect?.let { chained ->
            Path.combine(
                operation = PathOperation.Intersect,
                path1 = total,
                path2 = buildClipRegion(definition = chained),
            )
        } ?: total
    }

    private fun build(data: PathData): Path {
        val path = Path()
        var cx = 0f
        var cy = 0f
        var sx = 0f
        var sy = 0f
        for (cmd in data.commands) {
            when (cmd) {
                is PathCommand.MoveTo -> {
                    path.moveTo(x = cmd.x, y = cmd.y)
                    cx = cmd.x
                    cy = cmd.y
                    sx = cmd.x
                    sy = cmd.y
                }

                is PathCommand.LineTo -> {
                    path.lineTo(x = cmd.x, y = cmd.y)
                    cx = cmd.x
                    cy = cmd.y
                }

                is PathCommand.CubicTo -> {
                    path.cubicTo(x1 = cmd.x1, y1 = cmd.y1, x2 = cmd.x2, y2 = cmd.y2, x3 = cmd.x, y3 = cmd.y)
                    cx = cmd.x
                    cy = cmd.y
                }

                is PathCommand.QuadTo -> {
                    path.quadraticBezierTo(x1 = cmd.x1, y1 = cmd.y1, x2 = cmd.x, y2 = cmd.y)
                    cx = cmd.x
                    cy = cmd.y
                }

                is PathCommand.ArcTo -> {
                    val cubics = arcToCubics(x0 = cx, y0 = cy, arc = cmd)
                    if (cubics.isEmpty()) {
                        // Degenerate arc: zero radius is a straight line
                        // per spec; coincident endpoints make this a no-op.
                        path.lineTo(x = cmd.x, y = cmd.y)
                    } else {
                        for (c in cubics) {
                            path.cubicTo(x1 = c.x1, y1 = c.y1, x2 = c.x2, y2 = c.y2, x3 = c.x, y3 = c.y)
                        }
                    }
                    cx = cmd.x
                    cy = cmd.y
                }

                PathCommand.Close -> {
                    path.close()
                    cx = sx
                    cy = sy
                }
            }
        }
        return path
    }

    internal companion object {
        /** LRU capacity — comfortably above any one document's distinct paths. */
        internal const val MAX_ENTRIES: Int = 1024
    }
}
