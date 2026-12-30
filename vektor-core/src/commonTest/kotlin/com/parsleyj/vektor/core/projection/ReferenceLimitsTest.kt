package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextDecoration
import com.parsleyj.vektor.testsupport.IssueRecorder
import com.parsleyj.vektor.testsupport.allNodes
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals

private const val DEFAULT_LIMIT = 20_000
private const val CHART_POINTS = 10_000
private const val MAX_LEVELS = 256
private const val FAN_OUT = 10
private const val HEAVY_USES = 1_000
private const val HEAVY_PARTS = 1_300
private const val MANY = 100
private const val GIVEN_LIMIT = 500
private const val CHAIN = 2_000

/** The shapes around the ones a test draws. */
private const val CIRCLES = 2

/**
 * A definition is built again for every element that refers to it, so masks of
 * masked shapes, markers on markers and the like multiply just as `<use>` does.
 * They share its limits: a number of created elements and a depth.
 */
class ReferenceLimitsTest {
    @Test
    fun `references of every kind stop at the element limit with one error`() {
        val outcomes =
            KINDS.mapValues { (_, kind) ->
                errorsOf(kind.fanOut(levels = 5)) { "more than $DEFAULT_LIMIT elements (maxCreatedElements)" in it }
            }
        assertEquals(KINDS.mapValues { "1 error, before and after drawn" }, outcomes)
    }

    @Test
    fun `chains of references stop at the depth limit with one error`() {
        val outcomes = KINDS.mapValues { (_, kind) -> errorsOf(kind.chain(length = 300)) { "$MAX_LEVELS levels" in it } }
        assertEquals(KINDS.mapValues { "1 error, before and after drawn" }, outcomes)
    }

    @Test
    fun `a large marker on many vertices stops at the element limit`() {
        val marker = Build.marker(id = "m", children = List(100) { unitRect() }.toPersistentList())
        val line = Build.polyline(List(HEAVY_USES) { Point(it.toFloat(), 0f) }.toPersistentList(), Style(markerMid = "m"))
        assertEquals("1 error, before and after drawn", errorsOf(docOf(listOf(marker), listOf(line))) { "elements" in it })
    }

    @Test
    fun `an element that holds many parts counts for more than one`() {
        val points = List(HEAVY_PARTS) { Point(it.toFloat(), 0f) }.toPersistentList()
        val characters = persistentListOf<SvgTextRun>(SvgTextRun.Text("a".repeat(HEAVY_PARTS)))
        val stops = List(HEAVY_PARTS) { SvgStop(offset = 0f) }.toPersistentList()
        val primitives = List(HEAVY_PARTS) { FilterPrimitive.Offset(dx = 1f, dy = 0f) }.toPersistentList()
        val targets =
            mapOf(
                "points" to listOf(Build.polygon(points, id = "u")),
                "text" to listOf(Build.text(id = "u", runs = characters, rotate = persistentListOf(1f))),
                "gradient" to listOf(Build.linearGradient(id = "g", stops = stops), unitRect(Style(fill = Paint.Ref("g")), "u")),
                "filter" to
                    listOf(Build.filter(id = "f", primitives = primitives), unitRect(Style(filter = FilterValue.Ref("f")), "u")),
            )
        val uses = List(HEAVY_USES) { Build.use(href = "#u") }
        val outcomes = targets.mapValues { (_, target) -> errorsOf(docOf(target, uses)) { "elements" in it } }
        assertEquals(targets.mapValues { "1 error, before and after drawn" }, outcomes)
    }

    @Test
    fun `the few parts of many elements add up`() {
        val square = List(4) { Point(it.toFloat(), 0f) }.toPersistentList()
        val issues = IssueRecorder()
        limitedTree(docOf(listOf(Build.polygon(square, id = "u")), List(GIVEN_LIMIT - 1) { Build.use(href = "#u") }), issues)
        issues.assertCount(1)
        issues.assertAny(severity = Severity.Error, messageContains = "$GIVEN_LIMIT")
    }

    @Test
    fun `a document over the limit is drawn and reported the same each time`() {
        val doc = MASK.fanOut(levels = 5)
        val first = IssueRecorder()
        val second = IssueRecorder()
        val firstCount = shapes(VektorPipeline.renderTree(doc, onIssue = first::report))
        assertEquals(firstCount, shapes(VektorPipeline.renderTree(doc, onIssue = second::report)))
        first.assertCount(1)
        assertEquals(first.issues, second.issues)
    }

    @Test
    fun `what references build stays within the limit they are given`() {
        val outcomes =
            KINDS.mapValues { (_, kind) ->
                val doc = kind.repeated(MANY)
                val issues = IssueRecorder()
                val built = shapes(limitedTree(doc, issues)) - written(doc)
                "${issues.issues.size} error, too many ${built > GIVEN_LIMIT}"
            }
        assertEquals(KINDS.mapValues { "1 error, too many false" }, outcomes)
    }

    @Test
    fun `definitions that are used once do not count`() {
        val issues = IssueRecorder()
        for (kind in listOf(MASK, CLIP_PATH, PATTERN, MARKER)) {
            val definitions = (0..MANY).flatMap { kind.define("d$it", listOf(unitRect(), unitRect())) }
            limitedTree(docOf(definitions, List(MANY) { kind.refer("d$it") }), issues, limit = 0)
        }
        issues.assertNone()
    }

    @Test
    fun `content taken over from another definition counts each time`() {
        val tile = Build.pattern("tile", List(FAN_OUT) { unitRect() }.toPersistentList(), width = ONE, height = ONE)
        val patterns = List(MANY) { Build.pattern("d$it", href = "tile") }
        val issues = IssueRecorder()
        limitedTree(docOf(patterns + tile, List(MANY) { PATTERN.refer("d$it") }), issues)
        issues.assertCount(1)
        issues.assertAny(severity = Severity.Error, messageContains = "$GIVEN_LIMIT")
    }

    @Test
    fun `a chart of 10000 points with a marker on each is drawn whole`() {
        val points = List(CHART_POINTS) { Point(it.toFloat(), 0f) }.toPersistentList()
        val chart = Build.polyline(points, Style(markerStart = "m", markerMid = "m", markerEnd = "m"))
        val issues = IssueRecorder()
        val tree = VektorPipeline.renderTree(docOf(MARKER.define("m", listOf(unitRect())), listOf(chart)), onIssue = issues::report)
        issues.assertNone()
        // the marker's shape and the clip to its box for every point, the line, and the two circles around it
        assertEquals(2 * points.size + 3, shapes(tree))
    }

    @Test
    fun `a hidden group in a pattern tile builds nothing`() {
        val hidden = Build.g(List(MANY) { unitRect() }.toPersistentList(), Style(display = Display.None))
        val issues = IssueRecorder()
        val tree = limitedTree(docOf(PATTERN.define("p", listOf(hidden)), List(3) { PATTERN.refer("p") }), issues, limit = 2)
        issues.assertNone()
        assertEquals(CIRCLES + 3, shapes(tree))
    }

    @Test
    fun `a marker that shows the pattern of its shape counts it for that shape`() {
        val marker = Build.marker(List(4) { unitRect(Style(fill = Paint.ContextFill)) }.toPersistentList(), "m")
        val tile = PATTERN.define("p", List(MANY) { unitRect() })
        val line = persistentListOf(Point(0f, 0f), Point(1f, 1f))
        val plain = Build.polyline(line, Style(markerStart = "m"))
        val painted = Build.polyline(line, Style(markerStart = "m", fill = Paint.Ref("p")))
        val outcomes =
            listOf(listOf(plain, painted), listOf(painted, plain)).map { drawn ->
                val issues = IssueRecorder()
                val tree = limitedTree(docOf(tile + marker, drawn), issues, limit = 5)
                "${issues.issues.size} error, tiles ${shapes(tree) / MANY}"
            }
        assertEquals(List(2) { "1 error, tiles 1" }, outcomes)
    }

    @Test
    fun `copies count the filter functions and the clip shapes in their style`() {
        val blurs = List(HEAVY_PARTS) { FilterPrimitive.Offset(dx = 1f, dy = 0f) }.toPersistentList()
        val corners = List(HEAVY_PARTS) { ONE to ONE }.toPersistentList()
        val styles =
            mapOf(
                "filter" to Style(filter = FilterValue.Inline(blurs)),
                "clip" to Style(clipPath = ClipPathValue.Shape(BasicShape.Polygon(FillRule.NonZero, corners), GeometryBox.FillBox)),
            )
        val copied =
            styles.mapValues { (_, style) ->
                val issues = IssueRecorder()
                limitedTree(docOf(listOf(unitRect(style, "u")), List(4) { Build.use(href = "#u") }), issues)
                val masks = MASK.define("m", listOf(unitRect(style)))
                limitedTree(docOf(masks, List(5) { MASK.refer("m") }), issues)
                limitedTree(docOf(emptyList(), List(5) { unitRect(style) }), issues, limit = 0)
                issues.issues.size
            }
        assertEquals(styles.mapValues { 2 }, copied)
    }

    @Test
    fun `a definition that is left out costs the definitions in it nothing`() {
        val inner = MASK.define("i", listOf(unitRect()))
        val outer = MASK.define("o", List(2) { MASK.refer("i") })
        val issues = IssueRecorder()
        val tree = limitedTree(docOf(inner + outer, listOf(MASK.refer("o"), MASK.refer("i"))), issues, limit = 0)
        issues.assertCount(1)
        assertEquals(CIRCLES + 2 + 1, shapes(tree))
    }

    @Test
    fun `a shape without an area costs the definitions it names nothing`() {
        val style = Style(markerStart = "m", mask = MaskValue.Ref("k"))
        val definitions = MARKER.define("m", listOf(unitRect())) + MASK.define("k", listOf(unitRect()))
        val empty =
            listOf(
                Build.rect(0f, 0f, 0f, 1f, style = style),
                Build.circle(0f, 0f, 0f, style = style),
                Build.ellipse(0f, 0f, 1f, 0f, style = style),
                Build.polyline(persistentListOf(Point(0f, 0f)), style),
                Build.polygon(persistentListOf(Point(0f, 0f)), style),
                Build.path(PathData(persistentListOf()), style),
            )
        val issues = IssueRecorder()
        limitedTree(docOf(definitions, empty + Build.polyline(persistentListOf(Point(0f, 0f), Point(1f, 0f)), style)), issues, limit = 0)
        assertEquals(emptyList(), issues.issues.filter { it.severity == Severity.Error })
    }

    @Test
    fun `long chains of gradients and patterns count the links that are followed`() {
        val gradients = List(CHAIN) { Build.linearGradient(id = "d$it", href = "d${it + 1}") }
        val patterns = List(CHAIN) { Build.pattern("d$it", href = "d${it + 1}") }
        val outcomes =
            listOf(gradients, patterns).map { definitions ->
                errorsOf(docOf(definitions, List(CHAIN) { PATTERN.refer("d$it") })) { "elements" in it }
            }
        assertEquals(List(2) { "1 error, before and after drawn" }, outcomes)
    }

    @Test
    fun `gradients that take their stops from one count little`() {
        val stops = List(FAN_OUT) { SvgStop(offset = 0f) }.toPersistentList()
        val gradients = List(HEAVY_USES) { Build.linearGradient(id = "d$it", href = "stops") }
        val doc = docOf(gradients + Build.linearGradient(id = "stops", stops = stops), List(HEAVY_USES) { PATTERN.refer("d$it") })
        val issues = IssueRecorder()
        limitedTree(doc, issues, limit = 2 * HEAVY_USES)
        issues.assertNone()
    }

    @Test
    fun `the elements around a tref count for the depth of the text it shows`() {
        val texts =
            List(FAN_OUT) { index ->
                val inner: SvgTextRun = SvgTextRun.Tref("t${index + 1}")
                val nested = (1..MAX_LEVELS / 4).fold(inner) { run, _ -> SvgTextRun.Tspan(runs = persistentListOf(run)) }
                Build.text(id = "t$index", runs = persistentListOf(nested))
            }
        val last = Build.text(id = "t$FAN_OUT", runs = persistentListOf(SvgTextRun.Text("a")))
        val drawn = Build.text(runs = persistentListOf(SvgTextRun.Tref("t0")))
        assertEquals("1 error, before and after drawn", errorsOf(docOf(texts + last, listOf(drawn))) { "$MAX_LEVELS levels" in it })
    }
}

/** One kind of reference: a definition with some content, and an element that refers to it. */
private class ReferenceKind(
    val leaf: SvgNode = unitRect(),
    val define: (id: String, content: List<SvgNode>) -> List<SvgNode>,
    val refer: (id: String) -> SvgNode,
) {
    /** A definition holding [FAN_OUT] references to the next one, and so on for [levels]. */
    fun fanOut(levels: Int): SvgDocument = nested(levels, FAN_OUT)

    fun chain(length: Int): SvgDocument = nested(length, 1)

    /** [times] references to one definition of [FAN_OUT] references. */
    fun repeated(times: Int): SvgDocument =
        docOf(
            define("d0", listOf(leaf)) + define("d1", List(FAN_OUT) { refer("d0") }),
            List(times) { refer("d1") },
        )

    private fun nested(
        levels: Int,
        fanOut: Int,
    ): SvgDocument {
        val inner = (1..levels).flatMap { level -> define("d$level", List(fanOut) { refer("d${level - 1}") }) }
        return docOf(define("d0", listOf(leaf)) + inner, listOf(refer("d$levels")))
    }
}

private val MASK =
    ReferenceKind(
        define = { id, content -> listOf(Build.mask(content.toPersistentList(), id)) },
        refer = { unitRect(Style(mask = MaskValue.Ref(it))) },
    )

private val CLIP_PATH =
    ReferenceKind(
        define = { id, content -> listOf(Build.clipPath(content.toPersistentList(), id)) },
        refer = { unitRect(Style(clipPath = ClipPathValue.Ref(it))) },
    )

private val PATTERN =
    ReferenceKind(
        define = { id, content -> listOf(Build.pattern(id, content.toPersistentList(), width = ONE, height = ONE)) },
        refer = { unitRect(Style(fill = Paint.Ref(it))) },
    )

private val MARKER =
    ReferenceKind(
        define = { id, content -> listOf(Build.marker(content.toPersistentList(), id)) },
        refer = { Build.polyline(persistentListOf(Point(0f, 0f), Point(1f, 0f)), Style(markerStart = it)) },
    )

private val KINDS =
    mapOf(
        "mask" to MASK,
        "clipPath" to CLIP_PATH,
        "pattern" to PATTERN,
        "pattern on a text" to
            ReferenceKind(
                define = PATTERN.define,
                refer = { Build.text(runs = persistentListOf(SvgTextRun.Text("a")), style = Style(fill = Paint.Ref(it))) },
            ),
        "pattern of a line from a group around a text" to
            ReferenceKind(
                define = PATTERN.define,
                refer = {
                    val text = Build.text(runs = persistentListOf(SvgTextRun.Text("a")), style = Style(fill = Paint.None))
                    val underline = TextDecoration(underline = true, overline = false, lineThrough = false)
                    Build.g(persistentListOf(text), style = Style(fill = Paint.Ref(it), textDecoration = underline))
                },
            ),
        "pattern around a part of a text" to
            ReferenceKind(
                define = PATTERN.define,
                refer = {
                    val part = SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text("a")), style = Style(strokeWidth = 2f))
                    Build.text(runs = persistentListOf(part), style = Style(stroke = Paint.Ref(it), strokeWidth = 0f))
                },
            ),
        "marker" to MARKER,
        "feImage" to
            ReferenceKind(
                define = { id, content ->
                    val image = FilterPrimitive.Image("#$id", PreserveAspectRatio.DEFAULT, ImageRef.Unresolved("#$id"))
                    listOf(Build.filter("f$id", persistentListOf(image)), Build.g(content.toPersistentList(), id = id))
                },
                refer = { unitRect(Style(filter = FilterValue.Ref("f$it"))) },
            ),
        "tref" to
            ReferenceKind(
                leaf = Build.text(runs = persistentListOf(SvgTextRun.Text("a"))),
                define = { id, content ->
                    listOf(Build.text(id = id, runs = content.filterIsInstance<SvgText>().flatMap { it.runs }.toPersistentList()))
                },
                refer = { Build.text(runs = persistentListOf(SvgTextRun.Tref(it))) },
            ),
    )

private val ONE = Length(1f, LengthUnit.USER)

/** The elements [doc] writes, with the content of its patterns and the references in its texts. */
private fun written(doc: SvgDocument): Int {
    val nodes = doc.allNodes()
    return nodes.size +
        nodes.filterIsInstance<SvgPattern>().sumOf { it.tile.size } +
        nodes.filterIsInstance<SvgText>().sumOf { it.runs.filterIsInstance<SvgTextRun.Tref>().size }
}

private fun limitedTree(
    doc: SvgDocument,
    issues: IssueRecorder,
    limit: Int = GIVEN_LIMIT,
): List<Renderable> = VektorPipeline.renderTree(doc, maxCreatedElements = limit, onIssue = issues::report)

private fun unitRect(
    style: Style = Style(),
    id: String? = null,
): SvgNode = Build.rect(x = 0f, y = 0f, width = 1f, height = 1f, style = style, id = id)

/** [definitions], and [drawn] between two circles that refer to nothing. */
private fun docOf(
    definitions: List<SvgNode>,
    drawn: List<SvgNode> = emptyList(),
): SvgDocument =
    svgDocOf(
        *(
            listOf(Build.defs(definitions.toPersistentList()), Build.circle(0f, 0f, BEFORE)) +
                drawn + Build.circle(0f, 0f, AFTER)
        ).toTypedArray(),
    )

private const val BEFORE = 101f
private const val AFTER = 102f

/** How many errors [doc] reports, those that do not satisfy [isExpected], and whether the plain circles around its references are drawn. */
private fun errorsOf(
    doc: SvgDocument,
    isExpected: (message: String) -> Boolean,
): String = runCatching { drawnErrorsOf(doc, isExpected) }.getOrElse { it::class.simpleName.orEmpty() }

private fun drawnErrorsOf(
    doc: SvgDocument,
    isExpected: (message: String) -> Boolean,
): String {
    val issues = IssueRecorder()
    val drawn = VektorPipeline.renderTree(doc, onIssue = issues::report).flatMap(::radii)
    val errors = issues.issues.filter { it.severity == Severity.Error }
    val unexpected = errors.filterNot { isExpected(it.message) }
    val ends =
        if (drawn.firstOrNull() == BEFORE && drawn.lastOrNull() == AFTER) {
            "before and after drawn"
        } else {
            "drawn $drawn"
        }
    return (listOf("${errors.size} error") + unexpected.map { it.message } + ends).joinToString()
}

/** The half widths of the shapes of more than 100 in [node]. */
private fun radii(node: Renderable): List<Float> =
    when (node) {
        is Container -> node.children.flatMap(::radii)

        is PathLike -> listOf(node.bounds.width / 2).filter { it > 100f }

        is TextLike,
        is ImageLike,
        is SlotMarker,
        -> emptyList()
    }

/** The shapes in [tree] with those of its masks, clip paths, patterns and filters. */
private fun shapes(tree: List<Renderable>): Int =
    tree.sumOf { node ->
        when (node) {
            is Container -> {
                val fragments =
                    node.effect
                        ?.nodes
                        .orEmpty()
                        .map { it.op }
                        .filterIsInstance<RenderEffectSpec.ImageFragment>()
                shapes(node.children) + shapes(node.mask?.content.orEmpty()) + shapes(node.clip) + fragments.sumOf { shapes(it.content) }
            }

            is PathLike -> {
                1 + shapes(node.clip) + shapes(node.fill)
            }

            is TextLike -> {
                node.runs.distinctBy { it.style }.sumOf { shapes(it.style.fill) + shapes(it.style.stroke?.paint) }
            }

            is ImageLike,
            is SlotMarker,
            -> {
                0
            }
        }
    }

private fun shapes(clip: ClipDefinition?): Int =
    if (clip == null) {
        0
    } else {
        clip.children.sumOf { 1 + shapes(it.intersect) } + shapes(clip.intersect)
    }

private fun shapes(paint: ResolvedPaint?): Int =
    when (paint) {
        is ResolvedPaint.Pattern -> shapes(paint.tile)

        is ResolvedPaint.Solid,
        is ResolvedPaint.Gradient,
        ResolvedPaint.None,
        null,
        -> 0
    }
