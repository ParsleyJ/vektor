package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.withCtm
import com.parsleyj.vektor.core.writeSvg
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What [this] document draws, with absolute transforms, without fresh ids, signs of zero or groups that only place content. */
internal fun SvgDocument.drawing(): String =
    VektorPipeline
        .renderTree(this)
        .drawing(Affine.identity())
        .replace(Regex("NodeId\\(raw=-?\\d+\\)"), "NodeId")
        .replace(Regex("-0(\\.0)?(?![\\d.])"), "0$1")

private fun List<Renderable>.drawing(parent: Affine): String =
    joinToString("") { node ->
        val absolute = parent * node.ctm
        when (node) {
            is Container -> {
                val children = node.children.drawing(absolute)
                if (node == Container(node.nodeId, node.ctm, node.children, node.bounds)) {
                    children
                } else {
                    val mask = node.mask?.let { "${it.region} ${it.maskType} [${it.content.drawing(Affine.identity())}]" }
                    "${node.copy(ctm = absolute, children = persistentListOf(), mask = null)} mask $mask {\n$children}\n"
                }
            }

            is PathLike, is ImageLike, is TextLike, is SlotMarker -> {
                "${node.withCtm(absolute)}\n"
            }
        }
    }

private const val RANDOM_DOCUMENTS: Int = 400
private const val TREE_DEPTH: Int = 3
private const val ID_COUNT: Int = 12

/** A document must draw the same after writing and parsing, and give the same text when written again (ADR-0027 §5). */
class SvgWriterProjectionTest {
    @Test
    fun `random documents draw the same and write the same text again`() =
        runTest {
            val random = Random(93471)
            repeat(RANDOM_DOCUMENTS) {
                checkDrawing(RandomSvg(random, hasUse = it % 2 == 0).document())
            }
        }

    private suspend fun checkDrawing(xml: String) {
        val original = VektorParser.parse(xml).doc
        val written = writeSvg(original)
        assertEquals(emptyList(), written.issues, xml)
        val parsed = VektorParser.parse(written.svg).doc
        assertEquals(original.drawing(), parsed.drawing(), "$xml\n${written.svg}")
        assertEquals(written, writeSvg(parsed), xml)
        if ("<use" !in xml) {
            assertFalse(SVG_2_FORMS.containsMatchIn(written.svg), written.svg)
        }
    }
}

/** Forms that SVG 1.1 lacks and that a document without `<use>` never needs. */
private val SVG_2_FORMS = Regex("""<svg [^>]*transform=|(fill|stroke|stop-color)="(#[0-9a-f]{8}"|rgba\()""")

private val PAINTS =
    listOf(
        "none",
        "currentColor",
        "#abcdef",
        "#12345678",
        "transparent",
        "rgba(12, 45, 99, 0.5)",
        "rgba(127.5, 0, 1, 0.2)",
        "hsl(210, 50%, 50%)",
        "url(#missing) #aabbcc33",
        "url(#gradient)",
        "context-fill",
        "context-stroke",
    )

/** Builds documents that mix groups, nested viewports, text, clips, masks and, with [hasUse], `<use>` of any of them. */
private class RandomSvg(
    private val random: Random,
    private val hasUse: Boolean,
) {
    private var nextId: Int = 0

    fun document(): String =
        """<svg viewBox="0 0 80 60" ${style()}>
            <defs ${style()}>
                <linearGradient id="gradient" color="${color()}">
                    <stop offset="0" stop-color="${color()}" stop-opacity="${random.nextFloat()}"/>
                    <stop offset="1" stop-color="currentColor"/>
                </linearGradient>
                <clipPath id="clip"><circle r="9"/></clipPath>
                <mask id="mask" ${style()}>${tree(1)}</mask>
                <symbol id="symbol" viewBox="0 0 9 9" ${style()}>${tree(1)}</symbol>
            </defs>
            ${tree(TREE_DEPTH)}
        </svg>"""

    private fun tree(depth: Int): String {
        if (depth == 0) {
            return leaf()
        }
        val children = tree(depth - 1) + tree(depth - 1)
        return when (random.nextInt(4)) {
            0, 1 -> "<g ${id()} ${style()} ${effects()}>$children</g>"
            2 -> """<svg ${id()} ${size()} transform="${transform()}" ${style()} ${effects()}>$children</svg>"""
            else -> children
        }
    }

    private fun leaf(): String =
        when (random.nextInt(4)) {
            0 -> "<text ${id()} ${style()}>a<tspan ${style()}>b<tspan ${style()}>c</tspan></tspan>d</text>"
            1 -> use()
            else -> """<rect ${id()} width="3" height="4" ${style()}/>"""
        }

    private fun use(): String {
        val target = (List(ID_COUNT) { "n$it" } + "symbol").random(random)
        return if (hasUse) {
            """<use ${id()} href="#$target" x="${random.nextInt(5)}" width="7" height="8" transform="${transform()}" ${style()}/>"""
        } else {
            "<circle r=\"2\" ${style()}/>"
        }
    }

    private fun id(): String = "id=\"n${nextId++}\""

    private fun size(): String =
        buildString {
            if (random.nextBoolean()) {
                append("""x="${random.nextInt(10)}" y="${random.nextFloat()}" """)
            }
            if (random.nextBoolean()) {
                append("""width="20" height="50%" """)
            }
            if (random.nextBoolean()) {
                append("""viewBox="0 0 8 4" """)
            }
            if (random.nextBoolean()) {
                append("""overflow="visible" """)
            }
        }

    private fun transform(): String =
        when (random.nextInt(3)) {
            0 -> ""

            1 -> "translate(${random.nextInt(-5, 6)} ${random.nextFloat()})"

            else -> "matrix(${random.nextFloat()} ${random.nextFloat()} ${-random.nextFloat()} ${random.nextFloat()} ${random.nextInt(
                10,
            )} 0)"
        }

    private fun effects(): String =
        when (random.nextInt(6)) {
            0 -> "clip-path=\"url(#clip)\""
            1 -> "mask=\"url(#mask)\""
            2 -> "opacity=\"0.5\""
            else -> ""
        }

    private fun color(): String =
        listOf("#336699", "#33669988", "rgba(9, 8, 7, 0.3)", "hsla(210, 50%, 50%, 0.3)", "currentColor").random(random)

    private fun style(): String =
        buildString {
            if (random.nextInt(4) == 0) {
                append("""color="${color()}" """)
            }
            for (property in listOf("fill", "stroke")) {
                if (random.nextInt(3) == 0) {
                    append("""$property="${PAINTS.random(random)}" """)
                }
                if (random.nextInt(5) == 0) {
                    append("""$property-opacity="${random.nextFloat()}" """)
                }
            }
        }
}
