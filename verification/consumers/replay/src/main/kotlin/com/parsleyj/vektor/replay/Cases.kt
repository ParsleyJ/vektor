package com.parsleyj.vektor.replay

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.raster.RasterImage
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.walk
import java.io.File
import java.nio.ByteBuffer

private const val BYTES_PER_PIXEL: Int = 4
private const val ASSET_SCHEME: String = "asset://"

private const val CASE_PARSE_POLICY_ORDER: String = "parse/policy-order"
private const val CASE_DOCUMENT_EDIT_ROUNDTRIP: String = "document/edit-roundtrip"
private const val CASE_SCENE_CACHE_AXES: String = "scene/cache-axes"
private const val CASE_ASSET_FIRST_FRAME: String = "asset/first-frame"
private const val CASE_SLOTS_REPLACEMENT_BOX: String = "slots/replacement-box"
private const val CASE_TEXT_DEFAULT_AND_EXPLICIT: String = "text/default-and-explicit"
private const val CASE_CORPUS_RESVG_SUITE: String = "corpus/resvg-suite"

private const val STEP_CASE: String = "case"
private const val KIND_CRASH: String = "crash"
private const val KIND_RESOLVE: String = "resolve"
private const val ARROW: String = " -> "
private const val NULL_LABEL: String = "null"
private const val COUNT_SUFFIX: String = ".count"
private const val NO_SOURCE: String = "-"
private const val SIZE_SEPARATOR: String = "x"
private const val PIXEL_HASH_MARKER: String = " sha256:"
private const val PREFIX_X: String = ".x"
private const val PREFIX_Y: String = ".y"
private const val PREFIX_WIDTH: String = ".width"
private const val PREFIX_HEIGHT: String = ".height"
private const val PREFIX_A: String = ".a"
private const val PREFIX_B: String = ".b"
private const val PREFIX_C: String = ".c"
private const val PREFIX_D: String = ".d"
private const val PREFIX_E: String = ".e"
private const val PREFIX_F: String = ".f"
private const val ANON_LABEL: String = "anon"
private const val NODE_ROW_KIND: String = "node"
private const val FLOAT_PREFIX_LOCAL: String = "local"
private const val FLOAT_PREFIX_ABS: String = "abs"
private const val IMAGE_RESOLVED: String = "resolved"
private const val IMAGE_UNRESOLVED: String = "unresolved"
private const val CONTAINER_KIND: String = "Container"
private const val IMAGE_LIKE_KIND: String = "ImageLike"
private const val PATH_LIKE_KIND: String = "PathLike"
private const val SLOT_MARKER_KIND: String = "SlotMarker"
private const val TEXT_LIKE_KIND: String = "TextLike"
private const val CHILDREN_PREFIX: String = " children="
private const val SOURCE_PREFIX: String = " source="
private const val UNDERLYING_PREFIX: String = " underlying="

/**
 * One scenario: reads only from its input directory and writes only rows. The input is
 * `fixtures/<name>` unless [inputDir] picks a directory of the root under test.
 */
internal class ReplayCase(
    internal val name: String,
    internal val run: suspend (fixture: File, trace: Trace) -> Unit,
    internal val inputDir: (fixtures: File, root: File) -> File = { fixtures, _ -> File(fixtures, name) },
)

/** Fixed order; the comparator relies on names, not on this order. */
internal val REPLAY_CASES: List<ReplayCase> =
    listOf(
        ReplayCase(CASE_PARSE_POLICY_ORDER, ::parsePolicyOrder),
        ReplayCase(CASE_DOCUMENT_EDIT_ROUNDTRIP, ::documentEditRoundtrip),
        ReplayCase(CASE_SCENE_CACHE_AXES, ::sceneCacheAxes),
        ReplayCase(CASE_ASSET_FIRST_FRAME, ::assetFirstFrame),
        ReplayCase(CASE_SLOTS_REPLACEMENT_BOX, ::slotsReplacementBox),
        ReplayCase(CASE_TEXT_DEFAULT_AND_EXPLICIT, ::textDefaultAndExplicit),
        ReplayCase(CASE_CORPUS_RESVG_SUITE, ::corpusResvgSuite) { _, root -> resvgSuiteTests(root) },
    )

/**
 * Runs one case. Any exception escaping the case is itself an observation (a
 * `crash` row), so a candidate that starts throwing FAILs instead of vanishing.
 */
internal suspend fun runCase(
    replayCase: ReplayCase,
    fixture: File,
): List<OutcomeRow> {
    val trace = Trace(replayCase.name)
    val failure = runCatching { replayCase.run(fixture, trace) }.exceptionOrNull()
    if (failure is Exception) {
        // Outer boundary of one case: the failure is recorded, never swallowed.
        trace.add(STEP_CASE, KIND_CRASH, "${failure.javaClass.name}: ${failure.message}")
    } else if (failure != null) {
        throw failure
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
        trace.add(label, KIND_RESOLVE, href + ARROW + (bytes?.size ?: NULL_LABEL))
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
    trace.add(step, kind + COUNT_SUFFIX, issues.size.toString())
    issues.forEach { issue -> trace.add(step, kind, formatIssue(issue)) }
}

internal fun formatIssue(issue: SvgIssue): String {
    val where = issue.source?.let { source -> "${source.line}:${source.column}" } ?: NO_SOURCE
    return "${issue.severity} @$where ${issue.message}"
}

/** Exact pixel identity: dimensions plus SHA-256 of the ARGB ints. */
internal fun pixelHash(bitmap: ImageBitmap): String {
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.readPixels(pixels)
    return pixelHash(bitmap.width, bitmap.height, pixels)
}

/** Exact pixel identity: dimensions plus SHA-256 of the ARGB ints. */
internal fun pixelHash(image: RasterImage): String =
    pixelHash(image.size.width, image.size.height, image.readPixels().toIntArray())

private fun pixelHash(
    width: Int,
    height: Int,
    pixels: IntArray,
): String {
    val bytes: ByteBuffer = ByteBuffer.allocate(pixels.size * BYTES_PER_PIXEL)
    bytes.asIntBuffer().put(pixels)
    return width.toString() + SIZE_SEPARATOR + height + PIXEL_HASH_MARKER + sha256(bytes.array())
}

internal fun rectFloats(
    prefix: String,
    rect: Rect,
): Map<String, Double> =
    linkedMapOf(
        prefix + PREFIX_X to rect.x.toDouble(),
        prefix + PREFIX_Y to rect.y.toDouble(),
        prefix + PREFIX_WIDTH to rect.width.toDouble(),
        prefix + PREFIX_HEIGHT to rect.height.toDouble(),
    )

internal fun affineFloats(
    prefix: String,
    affine: Affine,
): Map<String, Double> =
    linkedMapOf(
        prefix + PREFIX_A to affine.a.toDouble(),
        prefix + PREFIX_B to affine.b.toDouble(),
        prefix + PREFIX_C to affine.c.toDouble(),
        prefix + PREFIX_D to affine.d.toDouble(),
        prefix + PREFIX_E to affine.e.toDouble(),
        prefix + PREFIX_F to affine.f.toDouble(),
    )

/** Stable label for an opaque node id: its SVG id, or a marker label, or `anon`. */
internal fun labelOf(
    doc: SvgDocument,
    id: NodeId,
    extra: Map<NodeId, String> = emptyMap(),
): String = extra[id] ?: doc.findById(id)?.id ?: ANON_LABEL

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
            NODE_ROW_KIND,
            "${kindOf(node)} ${labelOf(doc, node.nodeId, extraLabels)}${nodeDetail(node)}",
            rectFloats(FLOAT_PREFIX_LOCAL, node.localBounds) + affineFloats(FLOAT_PREFIX_ABS, abs),
        )
    }
}

private fun sourceState(source: ImageRef): String =
    when (source) {
        is ImageRef.Resolved -> IMAGE_RESOLVED
        is ImageRef.Unresolved -> IMAGE_UNRESOLVED
    }

private fun kindOf(node: Renderable): String =
    when (node) {
        is Container -> CONTAINER_KIND
        is ImageLike -> IMAGE_LIKE_KIND
        is PathLike -> PATH_LIKE_KIND
        is SlotMarker -> SLOT_MARKER_KIND
        is TextLike -> TEXT_LIKE_KIND
    }

private fun nodeDetail(node: Renderable): String =
    when (node) {
        is Container -> CHILDREN_PREFIX + node.children.size

        is ImageLike -> SOURCE_PREFIX + sourceState(node.source)

        is SlotMarker -> UNDERLYING_PREFIX + node.underlyingKind

        is PathLike,
        is TextLike,
        -> ""
    }
