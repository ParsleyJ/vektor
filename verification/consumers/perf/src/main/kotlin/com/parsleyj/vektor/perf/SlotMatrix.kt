package com.parsleyj.vektor.perf

import com.parsleyj.vektor.feature.display.domain.SlotSplice
import com.parsleyj.vektor.feature.display.domain.SpliceAnchor
import com.parsleyj.vektor.feature.display.domain.SplicedTree
import com.parsleyj.vektor.feature.display.domain.spliceSlots
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.walk
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import java.util.Locale
import kotlin.random.Random

/** Fixed seed for tree generation and anchor picks; the same on both sides. */
private const val SLOT_SEED: Long = 0x5eed_5107L
private const val PATH_COMMANDS: Int = 8
private const val DISJOINT_GROUPS: Int = 4

/** A level must hold at least this many groups before [DISJOINT_GROUPS] of them are drawn from it. */
private const val DISJOINT_POOL: Int = 2 * DISJOINT_GROUPS
private const val TEMPLATE_UNITS: Int = 1000
private const val OPS_SPLICE: Int = 100
private const val MAX_ROTATION_DEGREES: Int = 30
private const val MAX_OFFSET: Int = 100
private const val CUBIC_POINTS: Int = 3
private const val MIN_SCALE: Double = 0.8
private const val SCALE_SPAN: Double = 0.4
private const val WIDE_FAN_OUT: Int = 8
private const val DEEP_LEVELS: Int = 7

private const val WIDE_LABEL: String = "wide"
private const val DEEP_LABEL: String = "deep"
private const val WORKLOAD_NAME: String = "splice/%s/%s-w%d-d%d"
private const val GROUP_ID_PREFIX: String = "g"
private const val PATH_ID_PREFIX: String = "p"
private const val ID_SEPARATOR: String = "-"
private const val MARKER_LABEL: String = "slot#%d"

// Template SVG text, character for character as first frozen.
private const val TEMPLATE_OPEN: String = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 %d %d\">"
private const val TEMPLATE_CLOSE: String = "</svg>"
private const val GROUP_OPEN: String = "<g id=\"g%s\" transform=\"%s\">"
private const val GROUP_CLOSE: String = "</g>"
private const val PATH_ELEMENT: String = "<path id=\"p%s-%d\" d=\"%s\" fill=\"#3366cc\"/>"
private const val TRANSFORM: String = "translate(%d %d) rotate(%d) scale(%.3f)"
private const val MOVE_TO: String = "M"
private const val LINE_TO: String = " L"
private const val CUBIC_TO: String = " C"
private const val CLOSE_PATH: String = " Z"

/** Checksum stand-in for an absent value (no box, no frame, no label); never a raw-bits pattern of these fields. */
private const val ABSENT: Long = -1L

// Renderable kinds in the checksum, one code per sealed subtype.
private const val KIND_PATH: Long = 1L
private const val KIND_CONTAINER: Long = 2L
private const val KIND_IMAGE: Long = 3L
private const val KIND_TEXT: Long = 4L
private const val KIND_MARKER: Long = 5L

/** Group fan-out [width] repeated over [depth] levels; each deepest group holds [width] paths. */
private class TreeShape(
    val label: String,
    val width: Int,
    val depth: Int,
)

private val SHAPES: List<TreeShape> =
    listOf(
        TreeShape(label = WIDE_LABEL, width = WIDE_FAN_OUT, depth = 2),
        TreeShape(label = DEEP_LABEL, width = 2, depth = DEEP_LEVELS),
    )

/** What one matrix row replaces. */
private enum class SpliceRow(
    val label: String,
) {
    NONE("none"),
    ONE_PATH("one-path"),
    ONE_GROUP("one-group"),
    DISJOINT_GROUPS("disjoint-groups"),
}

/** One matrix cell: a prepared canvas tree, the slots spliced into it, and stable labels for its nodes. */
internal class SpliceCase(
    internal val name: String,
    internal val canvasTree: List<Renderable>,
    internal val slots: List<SlotSplice>,
    internal val fit: Affine,
    internal val labels: Map<NodeId, String>,
)

/** The JVM-reachable rows of the group geometry cost matrix: `spliceSlots` on a prepared canvas tree. */
internal suspend fun slotWorkloads(): List<Workload> =
    slotCases().map { case ->
        Workload(
            name = case.name,
            opsPerSample = OPS_SPLICE,
            op = Op.Blocking { spliceOp(case.canvasTree, case.slots, case.fit) },
            checksum = { spliceChecksum(case.canvasTree.spliceSlots(case.slots, fit = case.fit), case.slots, case.labels) },
        )
    }

internal suspend fun slotCases(): List<SpliceCase> =
    SHAPES.flatMap { shape ->
        val random = Random(SLOT_SEED + shape.width * TEMPLATE_UNITS + shape.depth)
        val svg = buildString { appendTemplate(this, shape, random) }
        val doc = VektorParser.parse(svg).doc
        val fit = canvasFit(doc)
        val canvasTree = ProjectAssembly.pipeline().toCanvas(ProjectAssembly.pipeline().renderTree(doc), fit)
        val elementLabels = elementLabels(doc)
        SpliceRow.entries.map { row ->
            val slots = slotsFor(row, shape, doc, random)
            SpliceCase(
                name = String.format(Locale.ROOT, WORKLOAD_NAME, row.label, shape.label, shape.width, shape.depth),
                canvasTree = canvasTree,
                slots = slots,
                fit = fit,
                labels = elementLabels + markerLabels(slots),
            )
        }
    }

/**
 * Digests the spliced result: every node of the spliced tree in traversal order (stable label,
 * kind and the raw bits of its absolute CTM), then per slot its frame coefficients, element box
 * and paint index, then the missing and unliftable counts. Node ids are process-minted, so nodes
 * are identified by [labels] (SVG id or slot position), never by raw id.
 */
internal fun spliceChecksum(
    spliced: SplicedTree,
    slots: List<SlotSplice>,
    labels: Map<NodeId, String>,
): Long {
    val values = mutableListOf<Long>()
    spliced.tree.walk(Affine.identity()) { node, abs ->
        values += labels[node.nodeId]?.hashCode()?.toLong() ?: ABSENT
        values += kindCode(node)
        values += affineBits(abs)
    }
    for (slot in slots) {
        val frame = spliced.frames[slot.markerId]
        if (frame == null) {
            values += ABSENT
        } else {
            values += affineBits(frame)
        }
        val box = spliced.elementBoxes[slot.markerId]
        if (box == null) {
            values += ABSENT
        } else {
            values += listOf(box.x, box.y, box.width, box.height).map { value -> value.toRawBits().toLong() }
        }
        values += (spliced.paintIndex[slot.markerId] ?: -1).toLong()
    }
    values += spliced.missingAnchors.size.toLong()
    values += spliced.unliftableClips.size.toLong()
    return digest(values)
}

private fun spliceOp(
    canvasTree: List<Renderable>,
    slots: List<SlotSplice>,
    fit: Affine,
): Long {
    val spliced = canvasTree.spliceSlots(slots, fit = fit)
    return spliced.tree.size.toLong() + spliced.frames.size
}

private fun affineBits(affine: Affine): List<Long> =
    listOf(affine.a, affine.b, affine.c, affine.d, affine.e, affine.f).map { value -> value.toRawBits().toLong() }

private fun kindCode(node: Renderable): Long =
    when (node) {
        is PathLike -> KIND_PATH
        is Container -> KIND_CONTAINER
        is ImageLike -> KIND_IMAGE
        is TextLike -> KIND_TEXT
        is SlotMarker -> KIND_MARKER
    }

private fun elementLabels(doc: SvgDocument): Map<NodeId, String> {
    val labels = mutableMapOf<NodeId, String>()
    doc.walk { node ->
        val id = node.id
        if (id != null) {
            labels[node.nodeId] = id
        }
    }
    return labels
}

private fun markerLabels(slots: List<SlotSplice>): Map<NodeId, String> =
    slots.withIndex().associate { slot -> slot.value.markerId to String.format(Locale.ROOT, MARKER_LABEL, slot.index) }

private fun slotsFor(
    row: SpliceRow,
    shape: TreeShape,
    doc: SvgDocument,
    random: Random,
): List<SlotSplice> {
    val anchorIds: List<String> =
        when (row) {
            SpliceRow.NONE -> emptyList()
            SpliceRow.ONE_PATH -> listOf(PATH_ID_PREFIX + randomPath(shape, shape.depth + 1, random))
            SpliceRow.ONE_GROUP -> listOf(GROUP_ID_PREFIX + randomPath(shape, 1, random))
            SpliceRow.DISJOINT_GROUPS -> disjointGroupIds(shape, random)
        }
    return anchorIds.mapIndexed { index, svgId ->
        val nodeId = doc.getElementById(svgId)?.nodeId ?: error("generated template lost #$svgId")
        SlotSplice(markerId = NodeId.mint(), anchor = SpliceAnchor.Replace(nodeId), order = 0, declarationIndex = index, unclipped = false)
    }
}

/** An id suffix like `-3-0-5` naming one node [levels] steps below the root. */
private fun randomPath(
    shape: TreeShape,
    levels: Int,
    random: Random,
): String = (0 until levels).joinToString("") { ID_SEPARATOR + random.nextInt(shape.width) }

private fun disjointGroupIds(
    shape: TreeShape,
    random: Random,
): List<String> {
    var level = 1
    var pool = shape.width
    while (pool < DISJOINT_POOL) {
        level += 1
        pool *= shape.width
    }
    check(level <= shape.depth) { "shape ${shape.label} has no level with $DISJOINT_POOL groups" }
    return (0 until pool).shuffled(random).take(DISJOINT_GROUPS).map { index -> GROUP_ID_PREFIX + indexPath(index, level, shape.width) }
}

private fun indexPath(
    index: Int,
    levels: Int,
    width: Int,
): String {
    val digits = ArrayDeque<Int>()
    var rest = index
    repeat(levels) {
        digits.addFirst(rest % width)
        rest /= width
    }
    return digits.joinToString("") { digit -> "-$digit" }
}

private fun appendTemplate(
    out: StringBuilder,
    shape: TreeShape,
    random: Random,
) {
    out.append(String.format(Locale.ROOT, TEMPLATE_OPEN, TEMPLATE_UNITS, TEMPLATE_UNITS))
    for (child in 0 until shape.width) {
        appendGroup(out, "-$child", 1, shape, random)
    }
    out.append(TEMPLATE_CLOSE)
}

private fun appendGroup(
    out: StringBuilder,
    suffix: String,
    level: Int,
    shape: TreeShape,
    random: Random,
) {
    out.append(String.format(Locale.ROOT, GROUP_OPEN, suffix, randomTransform(random)))
    for (child in 0 until shape.width) {
        if (level == shape.depth) {
            out.append(String.format(Locale.ROOT, PATH_ELEMENT, suffix, child, randomPathData(random)))
        } else {
            appendGroup(out, "$suffix-$child", level + 1, shape, random)
        }
    }
    out.append(GROUP_CLOSE)
}

private fun randomTransform(random: Random): String {
    val dx = random.nextInt(MAX_OFFSET)
    val dy = random.nextInt(MAX_OFFSET)
    val angle = random.nextInt(-MAX_ROTATION_DEGREES, MAX_ROTATION_DEGREES + 1)
    val scale = MIN_SCALE + random.nextDouble() * SCALE_SPAN
    return String.format(Locale.ROOT, TRANSFORM, dx, dy, angle, scale)
}

/** Lines and cubic curves alternating at random, all inside the template. */
private fun randomPathData(random: Random): String =
    buildString {
        append(MOVE_TO).append(random.nextInt(TEMPLATE_UNITS)).append(' ').append(random.nextInt(TEMPLATE_UNITS))
        repeat(PATH_COMMANDS) {
            if (random.nextBoolean()) {
                append(LINE_TO).append(random.nextInt(TEMPLATE_UNITS)).append(' ').append(random.nextInt(TEMPLATE_UNITS))
            } else {
                append(CUBIC_TO)
                repeat(CUBIC_POINTS) {
                    append(' ').append(random.nextInt(TEMPLATE_UNITS)).append(' ').append(random.nextInt(TEMPLATE_UNITS))
                }
            }
        }
        append(CLOSE_PATH)
    }
