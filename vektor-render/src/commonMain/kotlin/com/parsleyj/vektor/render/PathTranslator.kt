package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Path
import com.parsleyj.vektor.core.PathCommand
import com.parsleyj.vektor.core.PathData

/**
 * Convert VeKTor's [PathData] into a Compose [Path], memoizing the
 * result so identical (structurally equal) [PathData] values share a
 * single decoded [Path] instance.
 *
 * The cache is unbounded for issue 04 — the tracer-bullet slice has
 * at most a handful of distinct paths. Eviction (LRU or weak-keyed)
 * is a follow-up once shape variety lands in issues 06–11.
 *
 * Only the [PathCommand] subtypes actually emitted by issue 04's
 * projection (MoveTo, CubicTo, Close) are implemented; the rest
 * throw [NotImplementedError] until their owning issues land
 * (LineTo / QuadTo in issue 06+, ArcTo in issue 07).
 */
internal object PathTranslator {

    private val cache = mutableMapOf<PathData, Path>()

    /** Returns the Compose [Path] for [data], translating on cache miss. */
    fun translate(data: PathData): Path = cache.getOrPut(data) { build(data) }

    /** Visible for tests — drops every cached translation. */
    internal fun clearCache() {
        cache.clear()
    }

    private fun build(data: PathData): Path {
        val path = Path()
        for (cmd in data.commands) {
            when (cmd) {
                is PathCommand.MoveTo -> path.moveTo(cmd.x, cmd.y)
                is PathCommand.CubicTo -> path.cubicTo(cmd.x1, cmd.y1, cmd.x2, cmd.y2, cmd.x, cmd.y)
                PathCommand.Close -> path.close()
                is PathCommand.LineTo -> TODO("LineTo translation arrives with the rect/polygon issue (06)")
                is PathCommand.QuadTo -> TODO("QuadTo translation arrives with the path-command issue (07)")
                is PathCommand.ArcTo -> TODO("ArcTo translation arrives with the arc-to-cubic issue (07)")
            }
        }
        return path
    }
}
