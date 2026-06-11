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
 * The cache is unbounded today — the current shape coverage has at
 * most a handful of distinct paths. Eviction (LRU or weak-keyed) is
 * a follow-up once shape variety grows.
 *
 * Only the [PathCommand] subtypes the current projection actually
 * emits (MoveTo, CubicTo, Close) are implemented; the rest throw
 * [NotImplementedError] until their owning slices land.
 */
internal class PathTranslator {

    private val cache = mutableMapOf<PathData, Path>()

    /** Returns the Compose [Path] for [data], translating on cache miss. */
    fun translate(data: PathData): Path = cache.getOrPut(data) { build(data) }

    private fun build(data: PathData): Path {
        val path = Path()
        for (cmd in data.commands) {
            when (cmd) {
                is PathCommand.MoveTo -> path.moveTo(cmd.x, cmd.y)
                is PathCommand.CubicTo -> path.cubicTo(cmd.x1, cmd.y1, cmd.x2, cmd.y2, cmd.x, cmd.y)
                PathCommand.Close -> path.close()
                is PathCommand.LineTo -> TODO("LineTo translation lands with the rect/polygon slice")
                is PathCommand.QuadTo -> TODO("QuadTo translation lands with the path-command slice")
                is PathCommand.ArcTo -> TODO("ArcTo translation lands with the arc-to-cubic slice")
            }
        }
        return path
    }
}
