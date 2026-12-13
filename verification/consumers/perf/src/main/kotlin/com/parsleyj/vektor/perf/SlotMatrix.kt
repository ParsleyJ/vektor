package com.parsleyj.vektor.perf

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.SplicedTree
import com.parsleyj.vektor.core.projection.spliceSlots
import kotlinx.coroutines.runBlocking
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

/** Group fan-out [width] repeated over [depth] levels; each deepest group holds [width] paths. */
private class TreeShape(
    val label: String,
    val width: Int,
    val depth: Int,
)

private val SHAPES: List<TreeShape> =
    listOf(
        TreeShape(label = "wide", width = 8, depth = 2),
        TreeShape(label = "deep", width = 2, depth = 7),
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

/** The JVM-reachable rows of the group geometry cost matrix: `spliceSlots` on a prepared canvas tree. */
internal fun slotWorkloads(): List<Workload> =
    SHAPES.flatMap { shape ->
        val random = Random(SLOT_SEED + shape.width * TEMPLATE_UNITS + shape.depth)
        val svg = buildString { appendTemplate(this, shape, random) }
        val doc = runBlocking { VektorParser.parse(svg).doc }
        val fit = canvasFit(doc)
        val canvasTree = VektorPipeline.toCanvas(VektorPipeline.renderTree(doc), fit)
        SpliceRow.entries.map { row ->
            val slots = slotsFor(row, shape, doc, random)
            Workload(
                name = "splice/${row.label}/${shape.label}-w${shape.width}-d${shape.depth}",
                opsPerSample = OPS_SPLICE,
                op = { spliceOp(canvasTree, slots, fit) },
                checksum = { spliceChecksum(canvasTree.spliceSlots(slots, fit = fit), slots) },
            )
        }
    }

private fun spliceOp(
    canvasTree: List<Renderable>,
    slots: List<SlotSplice>,
    fit: Affine,
): Long {
    val spliced = canvasTree.spliceSlots(slots, fit = fit)
    return spliced.tree.size.toLong() + spliced.frames.size
}

private fun spliceChecksum(
    spliced: SplicedTree,
    slots: List<SlotSplice>,
): Long {
    val values = mutableListOf(countRenderables(spliced.tree), spliced.frames.size.toLong(), spliced.missingAnchors.size.toLong())
    for (slot in slots) {
        val box = spliced.elementBoxes[slot.markerId]
        if (box != null) {
            values += listOf(box.x, box.y, box.width, box.height).map { value -> value.toRawBits().toLong() }
        }
        values += (spliced.paintIndex[slot.markerId] ?: -1).toLong()
    }
    return digest(values)
}

private fun slotsFor(
    row: SpliceRow,
    shape: TreeShape,
    doc: SvgDocument,
    random: Random,
): List<SlotSplice> {
    val anchorIds: List<String> =
        when (row) {
            SpliceRow.NONE -> emptyList()
            SpliceRow.ONE_PATH -> listOf("p" + randomPath(shape, shape.depth + 1, random))
            SpliceRow.ONE_GROUP -> listOf("g" + randomPath(shape, 1, random))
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
): String = (0 until levels).joinToString("") { "-" + random.nextInt(shape.width) }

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
    return (0 until pool).shuffled(random).take(DISJOINT_GROUPS).map { index -> "g" + indexPath(index, level, shape.width) }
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
    out.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 $TEMPLATE_UNITS $TEMPLATE_UNITS\">")
    for (child in 0 until shape.width) {
        appendGroup(out, "-$child", 1, shape, random)
    }
    out.append("</svg>")
}

private fun appendGroup(
    out: StringBuilder,
    suffix: String,
    level: Int,
    shape: TreeShape,
    random: Random,
) {
    out.append("<g id=\"g$suffix\" transform=\"").append(randomTransform(random)).append("\">")
    for (child in 0 until shape.width) {
        if (level == shape.depth) {
            out.append("<path id=\"p$suffix-$child\" d=\"").append(randomPathData(random)).append("\" fill=\"#3366cc\"/>")
        } else {
            appendGroup(out, "$suffix-$child", level + 1, shape, random)
        }
    }
    out.append("</g>")
}

private fun randomTransform(random: Random): String {
    val dx = random.nextInt(MAX_OFFSET)
    val dy = random.nextInt(MAX_OFFSET)
    val angle = random.nextInt(-MAX_ROTATION_DEGREES, MAX_ROTATION_DEGREES + 1)
    val scale = MIN_SCALE + random.nextDouble() * SCALE_SPAN
    return "translate($dx $dy) rotate($angle) scale(${"%.3f".format(Locale.ROOT, scale)})"
}

/** Lines and cubic curves alternating at random, all inside the template. */
private fun randomPathData(random: Random): String =
    buildString {
        append("M").append(random.nextInt(TEMPLATE_UNITS)).append(' ').append(random.nextInt(TEMPLATE_UNITS))
        repeat(PATH_COMMANDS) {
            if (random.nextBoolean()) {
                append(" L").append(random.nextInt(TEMPLATE_UNITS)).append(' ').append(random.nextInt(TEMPLATE_UNITS))
            } else {
                append(" C")
                repeat(CUBIC_POINTS) {
                    append(' ').append(random.nextInt(TEMPLATE_UNITS)).append(' ').append(random.nextInt(TEMPLATE_UNITS))
                }
            }
        }
        append(" Z")
    }
