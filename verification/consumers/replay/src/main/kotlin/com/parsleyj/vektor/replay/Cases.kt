package com.parsleyj.vektor.replay

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.walk
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.ByteBuffer

private const val BYTES_PER_PIXEL: Int = 4
private const val ASSET_SCHEME: String = "asset://"

/** One scenario: reads only from its fixture directory and writes only rows. */
internal class ReplayCase(
    val name: String,
    val run: suspend (fixture: File, trace: Trace) -> Unit,
)

/** Fixed order; the comparator relies on names, not on this order. */
internal val REPLAY_CASES: List<ReplayCase> =
    listOf(
        ReplayCase("parse/policy-order", ::parsePolicyOrder),
        ReplayCase("document/edit-roundtrip", ::documentEditRoundtrip),
        ReplayCase("scene/cache-axes", ::sceneCacheAxes),
        ReplayCase("asset/first-frame", ::assetFirstFrame),
        ReplayCase("slots/replacement-box", ::slotsReplacementBox),
        ReplayCase("text/default-and-explicit", ::textDefaultAndExplicit),
    )

/**
 * Runs one case. Any exception escaping the case is itself an observation (a
 * `crash` row), so a candidate that starts throwing FAILs instead of vanishing.
 */
internal fun runCase(
    replayCase: ReplayCase,
    fixture: File,
): List<OutcomeRow> {
    val trace = Trace(replayCase.name)
    try {
        runBlocking { replayCase.run(fixture, trace) }
    } catch (error: Exception) {
        // Outer boundary of one case: the failure is recorded, never swallowed.
        trace.add("case", "crash", "${error.javaClass.name}: ${error.message}")
    }
    return trace.rows
}

/** Resolves `asset://name` to the bytes of `name` in [dir]; logs every call, in order. */
internal class FixtureResolver(
    private val dir: File,
    private val label: String,
    private val trace: Trace,
) : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        val bytes = fixtureBytes(dir, href)
        trace.add(label, "resolve", "$href -> ${bytes?.size ?: "null"}")
        return bytes
    }
}

/** Bytes of `asset://name` from [dir], or null when the scheme differs or the file is absent. */
internal fun fixtureBytes(
    dir: File,
    href: String,
): ByteArray? {
    val file = File(dir, href.removePrefix(ASSET_SCHEME))
    return if (href.startsWith(ASSET_SCHEME) && file.isFile) {
        file.readBytes()
    } else {
        null
    }
}

internal fun issueRows(
    trace: Trace,
    step: String,
    kind: String,
    issues: List<SvgIssue>,
) {
    trace.add(step, "$kind.count", issues.size.toString())
    issues.forEach { issue -> trace.add(step, kind, formatIssue(issue)) }
}

internal fun formatIssue(issue: SvgIssue): String {
    val where = issue.source?.let { source -> "${source.line}:${source.column}" } ?: "-"
    return "${issue.severity} @$where ${issue.message}"
}

/** Exact pixel identity: dimensions plus SHA-256 of the ARGB ints. */
internal fun pixelHash(bitmap: ImageBitmap): String {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.readPixels(pixels)
    val bytes = ByteBuffer.allocate(pixels.size * BYTES_PER_PIXEL)
    bytes.asIntBuffer().put(pixels)
    return "${bitmap.width}x${bitmap.height} sha256:${sha256(bytes.array())}"
}

internal fun rectFloats(
    prefix: String,
    rect: Rect,
): Map<String, Double> =
    linkedMapOf(
        "$prefix.x" to rect.x.toDouble(),
        "$prefix.y" to rect.y.toDouble(),
        "$prefix.width" to rect.width.toDouble(),
        "$prefix.height" to rect.height.toDouble(),
    )

internal fun affineFloats(
    prefix: String,
    affine: Affine,
): Map<String, Double> =
    linkedMapOf(
        "$prefix.a" to affine.a.toDouble(),
        "$prefix.b" to affine.b.toDouble(),
        "$prefix.c" to affine.c.toDouble(),
        "$prefix.d" to affine.d.toDouble(),
        "$prefix.e" to affine.e.toDouble(),
        "$prefix.f" to affine.f.toDouble(),
    )

/** Stable label for an opaque node id: its SVG id, or a marker label, or `anon`. */
internal fun labelOf(
    doc: SvgDocument,
    id: NodeId,
    extra: Map<NodeId, String> = emptyMap(),
): String = extra[id] ?: doc.findById(id)?.id ?: "anon"

/** One row per renderable, depth-first: kind, label, depth; local bounds and absolute CTM as floats. */
internal fun treeRows(
    trace: Trace,
    step: String,
    doc: SvgDocument,
    tree: List<Renderable>,
    extraLabels: Map<NodeId, String> = emptyMap(),
) {
    tree.walk(Affine.identity()) { node, abs ->
        trace.add(
            step,
            "node",
            "${kindOf(node)} ${labelOf(doc, node.nodeId, extraLabels)}${nodeDetail(node)}",
            rectFloats("local", node.localBounds) + affineFloats("abs", abs),
        )
    }
}

private fun sourceState(source: ImageRef): String =
    when (source) {
        is ImageRef.Resolved -> "resolved"
        is ImageRef.Unresolved -> "unresolved"
    }

private fun kindOf(node: Renderable): String =
    when (node) {
        is Container -> "Container"
        is ImageLike -> "ImageLike"
        is PathLike -> "PathLike"
        is SlotMarker -> "SlotMarker"
        is TextLike -> "TextLike"
    }

private fun nodeDetail(node: Renderable): String =
    when (node) {
        is Container -> " children=${node.children.size}"

        is ImageLike -> " source=${sourceState(node.source)}"

        is SlotMarker -> " underlying=${node.underlyingKind}"

        is PathLike,
        is TextLike,
        -> ""
    }
