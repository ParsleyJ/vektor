package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Path
import com.parsleyj.vektor.core.PathCommand
import com.parsleyj.vektor.core.PathData

/**
 * Convert VeKTor's [PathData] into a Compose [Path], memoizing the
 * result so identical (structurally equal) [PathData] values share a
 * single decoded [Path] instance.
 *
 * The cache lives for the lifetime of the instance; the render
 * container binds one process-wide single, and tests construct fresh
 * instances for isolation.
 *
 * The cache is bounded to [MAX_ENTRIES] with least-recently-used
 * eviction (issue 07: every path-heavy document mints distinct
 * [PathData] values, so unbounded growth is real). Keys are
 * structural — common Kotlin has no identity hash — and structural
 * sharing through the mutation API keeps hit rates high.
 *
 * [PathCommand.ArcTo] lowers to cubic segments here ([arcToCubics])
 * — arcs are first-class in the domain; their approximation is a
 * render-time concern. The translator tracks the current point and
 * subpath start while walking, because arc lowering depends on where
 * the arc starts from.
 */
internal class PathTranslator {
    private val cache = LinkedHashMap<PathData, Path>()

    /** Returns the Compose [Path] for [data], translating on cache miss. */
    fun translate(data: PathData): Path {
        val hit = cache.remove(data)
        if (hit != null) {
            // Re-insert to refresh recency (LinkedHashMap keeps
            // insertion order; oldest-first iteration = LRU eviction).
            cache[data] = hit
            return hit
        }
        val built = build(data)
        cache[data] = built
        if (cache.size > MAX_ENTRIES) {
            val eldest = cache.keys.first()
            cache.remove(eldest)
        }
        return built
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
                    path.moveTo(cmd.x, cmd.y)
                    cx = cmd.x
                    cy = cmd.y
                    sx = cmd.x
                    sy = cmd.y
                }

                is PathCommand.LineTo -> {
                    path.lineTo(cmd.x, cmd.y)
                    cx = cmd.x
                    cy = cmd.y
                }

                is PathCommand.CubicTo -> {
                    path.cubicTo(cmd.x1, cmd.y1, cmd.x2, cmd.y2, cmd.x, cmd.y)
                    cx = cmd.x
                    cy = cmd.y
                }

                is PathCommand.QuadTo -> {
                    path.quadraticBezierTo(cmd.x1, cmd.y1, cmd.x, cmd.y)
                    cx = cmd.x
                    cy = cmd.y
                }

                is PathCommand.ArcTo -> {
                    val cubics = arcToCubics(cx, cy, cmd)
                    if (cubics.isEmpty()) {
                        // Degenerate arc: zero radius is a straight line
                        // per spec; coincident endpoints make this a no-op.
                        path.lineTo(cmd.x, cmd.y)
                    } else {
                        for (c in cubics) path.cubicTo(c.x1, c.y1, c.x2, c.y2, c.x, c.y)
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

    companion object {
        /** LRU capacity — comfortably above any one document's distinct paths. */
        const val MAX_ENTRIES: Int = 1024
    }
}
