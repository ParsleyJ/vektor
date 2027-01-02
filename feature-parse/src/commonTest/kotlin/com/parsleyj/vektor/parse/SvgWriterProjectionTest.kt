package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.paint.ResolvedStroke
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.ResolvedTextDecoration
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.TextLinePaint
import com.parsleyj.vektor.scene.projection.withCtm
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.write.writeSvg
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** What [this] document draws, with absolute transforms, without fresh ids, signs of zero or groups that only place content. */
internal fun SvgDocument.drawing(): String =
    ProjectAssembly
        .pipeline()
        .renderTree(document = this)
        .drawing(parent = Affine.identity())
        .replace(regex = Regex(pattern = "NodeId\\(raw=-?\\d+\\)"), replacement = "NodeId")
        .replace(regex = Regex(pattern = "-0(\\.0)?(?![\\d.])"), replacement = "0$1")

private fun List<Renderable>.drawing(parent: Affine): String =
    joinToString(separator = "") { node ->
        val absolute = parent * node.ctm
        when (node) {
            is Container -> {
                val children = node.children.drawing(parent = absolute)
                if (node ==
                    Container(nodeId = node.nodeId, ctm = node.ctm, children = node.children, bounds = node.bounds)
                ) {
                    children
                } else {
                    val mask =
                        node.mask?.let {
                            "${it.region} ${it.maskType} [${it.content.drawing(
                                parent = Affine.identity(),
                            )}]"
                        }
                    "${node.copy(
                        ctm = absolute,
                        children = persistentListOf(),
                        mask = null,
                    )} mask $mask {\n$children}\n"
                }
            }

            is PathLike -> {
                val tiles = listOfNotNull(node.fill, node.stroke?.paint).map { it.tileDrawing() }
                val stroke = node.stroke?.let { it.withoutTile() }
                "${node.copy(ctm = absolute, fill = node.fill.withoutTile(), stroke = stroke)} tiles $tiles\n"
            }

            is TextLike -> {
                val paints =
                    node.runs.flatMap {
                        listOf(element = TextLinePaint(fill = it.style.fill, stroke = it.style.stroke)) +
                            it.style.textDecoration.paints
                    }
                val tiles = paints.flatMap { listOfNotNull(it.fill, it.stroke?.paint) }.map { it.tileDrawing() }
                val runs = node.runs.map { it.copy(style = it.style.withoutTiles()) }
                "${node.copy(ctm = absolute, runs = runs.toPersistentList())} tiles $tiles\n"
            }

            is ImageLike, is SlotMarker -> {
                "${node.withCtm(ctm = absolute)}\n"
            }
        }
    }

private fun ResolvedPaint.tileDrawing(): String =
    when (this) {
        is ResolvedPaint.Pattern -> tile.drawing(parent = Affine.identity())
        ResolvedPaint.None, is ResolvedPaint.Solid, is ResolvedPaint.Linear, is ResolvedPaint.Radial -> ""
    }

private fun ResolvedPaint.withoutTile(): ResolvedPaint =
    when (this) {
        is ResolvedPaint.Pattern -> copy(tile = persistentListOf())
        ResolvedPaint.None, is ResolvedPaint.Solid, is ResolvedPaint.Linear, is ResolvedPaint.Radial -> this
    }

private fun ResolvedTextStyle.withoutTiles(): ResolvedTextStyle =
    copy(
        fill = fill.withoutTile(),
        stroke = stroke?.withoutTile(),
        textDecoration =
            ResolvedTextDecoration(
                underline = textDecoration.underline?.withoutTiles(),
                overline = textDecoration.overline?.withoutTiles(),
                lineThrough = textDecoration.lineThrough?.withoutTiles(),
            ),
    )

private fun TextLinePaint.withoutTiles(): TextLinePaint =
    copy(fill = fill.withoutTile(), stroke = stroke?.withoutTile())

private fun ResolvedStroke.withoutTile(): ResolvedStroke = copy(paint = paint.withoutTile())

private const val RANDOM_DOCUMENTS: Int = 400
private const val TREE_DEPTH: Int = 3
private const val ID_COUNT: Int = 12

/** A document must draw the same after writing and parsing, and give the same text when written again (ADR-0027 §5). */
class SvgWriterProjectionTest {
    @Test
    fun `explicit none on a child survives writing and suppresses inherited marker`() =
        runTest {
            val xml =
                """
                <svg viewBox="0 0 100 100">
                  <defs><marker id="arrow" markerWidth="10" markerHeight="10">
                    <rect width="10" height="10" fill="red"/>
                  </marker></defs>
                  <g marker-end="url(#arrow)">
                    <path id="child" d="M10 10 L50 50" stroke="black" marker-end="none"/>
                  </g>
                </svg>
                """.trimIndent()
            val result = roundTrip(xml = xml)
            val childTag = Regex(pattern = """<path\b[^>]*id="child"[^>]*>""").find(input = result.written)?.value
            assertTrue(actual = childTag != null && """marker-end="none"""" in childTag, message = result.written)

            val unmarked =
                VektorParser
                    .parse(
                        xml = xml.replace(oldValue = """marker-end="url(#arrow)"""", newValue = ""),
                    ).doc
            val marked = VektorParser.parse(xml = xml.replace(oldValue = """marker-end="none"""", newValue = "")).doc
            assertEquals(expected = unmarked.drawing(), actual = result.reparsed.drawing())
            assertNotEquals(
                illegal = marked.drawing(),
                actual = result.reparsed.drawing(),
                message = "the marker fixture must draw when inherited",
            )
        }

    @Test
    fun `random documents draw the same and write the same text again`() =
        runTest {
            val random = Random(seed = 93471)
            repeat(times = RANDOM_DOCUMENTS) {
                checkDrawing(xml = RandomSvg(random = random, hasUse = it % 2 == 0).document())
            }
        }

    private suspend fun checkDrawing(xml: String) {
        val original = VektorParser.parse(xml = xml).doc
        val written = writeSvg(doc = original)
        assertEquals(expected = emptyList(), actual = written.issues, message = xml)
        val parsed = VektorParser.parse(xml = written.svg).doc
        assertEquals(expected = original.drawing(), actual = parsed.drawing(), message = "$xml\n${written.svg}")
        assertEquals(expected = written, actual = writeSvg(doc = parsed), message = xml)
        if ("<use" !in xml && "<marker" !in xml) {
            assertFalse(actual = SVG_2_FORMS.containsMatchIn(input = written.svg), message = written.svg)
        }
    }
}

/** Forms that SVG 1.1 lacks and that a document without `<use>` and markers never needs, next to an origin that stays a property. */
private val SVG_2_FORMS =
    Regex(
        pattern = """<svg (?![^>]* transform-origin=)[^>]*transform=|(fill|stroke|stop-color)="(#[0-9a-f]{8}"|rgba\()""",
    )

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
        "url(#pattern)",
        "url(#solid)",
        "context-fill",
        "context-stroke",
    )

/** Properties of text and compositing. The last ones have no presentation attribute. */
private val STYLES =
    listOf(
        "letter-spacing: 1.5",
        "word-spacing: -0.5",
        "text-decoration: underline overline",
        "baseline-shift: 12.5%",
        "baseline-shift: super",
        "dominant-baseline: central",
        "alignment-baseline: hanging",
        "writing-mode: tb",
        "direction: rtl",
        "unicode-bidi: bidi-override",
        "font-variant: small-caps",
        "font-stretch: 87.5%",
        "paint-order: stroke markers",
        "vector-effect: non-scaling-stroke",
        "mask-type: alpha",
        "viewport-fill: rgba(1, 2, 3, 0.4)",
        "viewport-fill-opacity: 0.7",
        "mix-blend-mode: soft-light",
        "isolation: isolate",
        "font-kerning: none",
        "color-interpolation: linearRGB",
    )

private val ORIGINS = listOf("1 2", "center", "33% -7px", "right", "2em 1ex", "3mm 110%")

/** Builds documents that mix groups, nested viewports, text, clips, masks and filters. With [hasUse] also markers and `<use>` of any of them. */
private class RandomSvg(
    private val random: Random,
    private val hasUse: Boolean,
) {
    private var nextId: Int = 0

    fun document(): String =
        """<svg viewBox="0 0 80 60" ${style()}>
            <defs ${style()}>
                <linearGradient id="gradient" color="${color()}" color-interpolation="${listOf(
            "sRGB",
            "linearRGB",
            "inherit",
        ).random(random = random)}">
                    <stop offset="0" stop-color="${color()}" stop-opacity="${random.nextFloat()}"/>
                    <stop offset="1" stop-color="currentColor"/>
                </linearGradient>
                <pattern id="pattern" width="7" height="30%" patternTransform="${transform()}">${tree(
            depth = 1,
        )}</pattern>
                <solidColor id="solid" solid-color="${color()}" solid-opacity="${random.nextFloat()}"/>
                <clipPath id="clip"><circle r="9"/></clipPath>
                ${marker()}
                <filter id="filter" x="1" width="50%" filterUnits="userSpaceOnUse"><feFlood width="40%" flood-color="${color()}"/></filter>
                <mask id="mask" ${style()}>${tree(depth = 1)}</mask>
                <symbol id="symbol" viewBox="0 0 9 9" ${style()}>${tree(depth = 1)}</symbol>
            </defs>
            ${tree(depth = TREE_DEPTH)}
        </svg>"""

    private fun marker(): String =
        if (hasUse) {
            """<marker id="marker" refX="1" markerWidth="4" markerHeight="25%" orient="auto" ${style()}>${tree(
                depth = 1,
            )}</marker>"""
        } else {
            ""
        }

    private fun tree(depth: Int): String {
        if (depth == 0) {
            return leaf()
        }
        val children = tree(depth = depth - 1) + tree(depth = depth - 1)
        return when (random.nextInt(until = 4)) {
            0, 1 -> """<g ${id()} transform="${transform()}" ${origin()} ${style()} ${effects()}>$children</g>"""
            2 -> """<svg ${id()} ${size()} transform="${transform()}" ${origin()} ${style()} ${effects()}>$children</svg>"""
            else -> children
        }
    }

    private fun leaf(): String =
        when (random.nextInt(until = 4)) {
            0 -> "<text ${id()} ${origin()} ${style()}>a<tspan ${style()}>b<tspan ${style()}>c</tspan></tspan>d</text>"
            1 -> use()
            2 -> """<rect ${id()} width="3" height="4" transform="${transform()}" ${origin()} ${style()}/>"""
            else -> """<path ${id()} d="M0 0H5V6" transform="${transform()}" ${origin()} ${markerReference()} ${style()}/>"""
        }

    private fun use(): String {
        val target = (List(size = ID_COUNT) { "n$it" } + "symbol").random(random = random)
        return if (hasUse) {
            """<use ${id()} href="#$target" x="${random.nextInt(
                until = 5,
            )}" width="7" height="8" ${useTransform()} ${style()}/>"""
        } else {
            "<circle r=\"2\" ${style()}/>"
        }
    }

    private fun markerReference(): String =
        if (hasUse && random.nextBoolean()) {
            """marker-${listOf("start", "mid", "end").random(random = random)}="url(#marker)""""
        } else {
            ""
        }

    /** With an origin only whole numbers: its sum with `x` is made in another order after writing, which can move the last digit. */
    private fun useTransform(): String =
        if (random.nextInt(until = 3) == 0) {
            "transform=\"matrix(0 2 -1 0 3 4)\" transform-origin=\"right 5px\""
        } else {
            "transform=\"${transform()}\""
        }

    private fun id(): String = "id=\"n${nextId++}\""

    private fun size(): String =
        buildString {
            if (random.nextBoolean()) {
                append("""x="${random.nextInt(until = 10)}" y="${random.nextFloat()}" """)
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
        when (random.nextInt(until = 3)) {
            0 -> ""

            1 -> "translate(${random.nextInt(from = -5, until = 6)} ${random.nextFloat()})"

            else -> "matrix(${random.nextFloat()} ${random.nextFloat()} ${-random.nextFloat()} ${random.nextFloat()} ${random.nextInt(
                until = 10,
            )} 0)"
        }

    private fun origin(): String =
        if (random.nextInt(until = 3) == 0) {
            """transform-origin="${ORIGINS.random(random = random)}""""
        } else {
            ""
        }

    private fun effects(): String =
        when (random.nextInt(until = 8)) {
            0 -> "clip-path=\"url(#clip)\""

            1 -> "mask=\"url(#mask)\""

            2 -> "opacity=\"0.5\""

            3 -> "filter=\"url(#filter)\""

            4 -> "clip-path=\"inset(5% 1px round 1px / 2px) ${listOf(
                "view-box",
                "fill-box",
                "stroke-box",
            ).random(random = random)}\""

            5 -> "clip=\"rect(1px, auto, 5%, 2px)\""

            else -> ""
        }

    private fun color(): String =
        listOf(
            "#336699",
            "#33669988",
            "rgba(9, 8, 7, 0.3)",
            "hsla(210, 50%, 50%, 0.3)",
            "currentColor",
        ).random(random = random)

    private fun style(): String =
        buildString {
            if (random.nextInt(until = 4) == 0) {
                append("""color="${color()}" """)
            }
            for (property in listOf("fill", "stroke")) {
                if (random.nextInt(until = 3) == 0) {
                    append("""$property="${PAINTS.random(random = random)}" """)
                }
                if (random.nextInt(until = 5) == 0) {
                    append("""$property-opacity="${random.nextFloat()}" """)
                }
            }
            if (random.nextInt(until = 4) == 0) {
                append("""style="${STYLES.random(random = random)}; ${STYLES.random(random = random)}" """)
            }
        }
}
