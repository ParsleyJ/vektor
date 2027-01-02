package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextDecoration
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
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
                errorsOf(
                    doc = kind.fanOut(levels = 5),
                ) { "more than $DEFAULT_LIMIT elements (maxCreatedElements)" in it }
            }
        assertEquals(expected = KINDS.mapValues { "1 error, before and after drawn" }, actual = outcomes)
    }

    @Test
    fun `chains of references stop at the depth limit with one error`() {
        val outcomes =
            KINDS.mapValues { (_, kind) ->
                errorsOf(doc = kind.chain(length = 300)) {
                    "$MAX_LEVELS levels" in
                        it
                }
            }
        assertEquals(expected = KINDS.mapValues { "1 error, before and after drawn" }, actual = outcomes)
    }

    @Test
    fun `a large marker on many vertices stops at the element limit`() {
        val marker = Build.marker(id = "m", children = List(size = 100) { unitRect() }.toPersistentList())
        val line =
            Build.polyline(
                points =
                    List(size = HEAVY_USES) {
                        Point(x = it.toFloat(), y = 0f)
                    }.toPersistentList(),
                style = Style(markerMid = "m"),
            )
        assertEquals(
            expected = "1 error, before and after drawn",
            actual =
                errorsOf(doc = docOf(definitions = listOf(element = marker), drawn = listOf(element = line))) {
                    "elements" in
                        it
                },
        )
    }

    @Test
    fun `an element that holds many parts counts for more than one`() {
        val points = List(size = HEAVY_PARTS) { Point(x = it.toFloat(), y = 0f) }.toPersistentList()
        val characters = persistentListOf<SvgTextRun>(SvgTextRun.Text(content = "a".repeat(n = HEAVY_PARTS)))
        val stops = List(size = HEAVY_PARTS) { SvgStop(offset = 0f) }.toPersistentList()
        val primitives = List(size = HEAVY_PARTS) { FilterPrimitive.Offset(dx = 1f, dy = 0f) }.toPersistentList()
        val targets =
            mapOf(
                "points" to listOf(element = Build.polygon(points = points, id = "u")),
                "text" to listOf(element = Build.text(id = "u", runs = characters, rotate = persistentListOf(1f))),
                "gradient" to
                    listOf(
                        Build.linearGradient(id = "g", stops = stops),
                        unitRect(style = Style(fill = Paint.Ref(id = "g")), id = "u"),
                    ),
                "filter" to
                    listOf(
                        Build.filter(id = "f", primitives = primitives),
                        unitRect(style = Style(filter = FilterValue.Ref(id = "f")), id = "u"),
                    ),
            )
        val uses = List(size = HEAVY_USES) { Build.use(href = "#u") }
        val outcomes =
            targets.mapValues { (_, target) ->
                errorsOf(doc = docOf(definitions = target, drawn = uses)) {
                    "elements" in
                        it
                }
            }
        assertEquals(expected = targets.mapValues { "1 error, before and after drawn" }, actual = outcomes)
    }

    @Test
    fun `the few parts of many elements add up`() {
        val square = List(size = 4) { Point(x = it.toFloat(), y = 0f) }.toPersistentList()
        val issues = IssueRecorder()
        limitedTree(
            doc =
                docOf(
                    definitions = listOf(element = Build.polygon(points = square, id = "u")),
                    drawn =
                        List(
                            size =
                                GIVEN_LIMIT - 1,
                        ) { Build.use(href = "#u") },
                ),
            issues = issues,
        )
        issues.assertCount(count = 1)
        issues.assertAny(severity = Severity.Error, messageContains = "$GIVEN_LIMIT")
    }

    @Test
    fun `a document over the limit is drawn and reported the same each time`() {
        val doc = MASK.fanOut(levels = 5)
        val first = IssueRecorder()
        val second = IssueRecorder()
        val firstCount = shapes(tree = VektorPipeline.renderTree(document = doc, onIssue = first::report))
        assertEquals(
            expected = firstCount,
            actual = shapes(tree = VektorPipeline.renderTree(document = doc, onIssue = second::report)),
        )
        first.assertCount(count = 1)
        assertEquals(expected = first.issues, actual = second.issues)
    }

    @Test
    fun `what references build stays within the limit they are given`() {
        val outcomes =
            KINDS.mapValues { (_, kind) ->
                val doc = kind.repeated(times = MANY)
                val issues = IssueRecorder()
                val built = shapes(tree = limitedTree(doc = doc, issues = issues)) - written(doc = doc)
                "${issues.issues.size} error, too many ${built > GIVEN_LIMIT}"
            }
        assertEquals(expected = KINDS.mapValues { "1 error, too many false" }, actual = outcomes)
    }

    @Test
    fun `definitions that are used once do not count`() {
        val issues = IssueRecorder()
        for (kind in listOf(MASK, CLIP_PATH, PATTERN, MARKER)) {
            val definitions = (0..MANY).flatMap { kind.define("d$it", listOf(unitRect(), unitRect())) }
            limitedTree(
                doc =
                    docOf(
                        definitions = definitions,
                        drawn =
                            List(size = MANY) {
                                kind.refer("d$it")
                            },
                    ),
                issues = issues,
                limit = 0,
            )
        }
        issues.assertNone()
    }

    @Test
    fun `content taken over from another definition counts each time`() {
        val tile =
            Build.pattern(
                id = "tile",
                tile =
                    List(size = FAN_OUT) {
                        unitRect()
                    }.toPersistentList(),
                width = ONE,
                height = ONE,
            )
        val patterns = List(size = MANY) { Build.pattern(id = "d$it", href = "tile") }
        val issues = IssueRecorder()
        limitedTree(
            doc =
                docOf(
                    definitions = patterns + tile,
                    drawn =
                        List(size = MANY) {
                            PATTERN.refer("d$it")
                        },
                ),
            issues = issues,
        )
        issues.assertCount(count = 1)
        issues.assertAny(severity = Severity.Error, messageContains = "$GIVEN_LIMIT")
    }

    @Test
    fun `a chart of 10000 points with a marker on each is drawn whole`() {
        val points = List(size = CHART_POINTS) { Point(x = it.toFloat(), y = 0f) }.toPersistentList()
        val chart = Build.polyline(points = points, style = Style(markerStart = "m", markerMid = "m", markerEnd = "m"))
        val issues = IssueRecorder()
        val tree =
            VektorPipeline.renderTree(
                document =
                    docOf(
                        definitions = MARKER.define("m", listOf(element = unitRect())),
                        drawn = listOf(element = chart),
                    ),
                onIssue = issues::report,
            )
        issues.assertNone()
        // the marker's shape and the clip to its box for every point, the line, and the two circles around it
        assertEquals(expected = 2 * points.size + 3, actual = shapes(tree = tree))
    }

    @Test
    fun `a hidden group in a pattern tile builds nothing`() {
        val hidden =
            Build.g(
                children =
                    List(size = MANY) {
                        unitRect()
                    }.toPersistentList(),
                style = Style(display = Display.None),
            )
        val issues = IssueRecorder()
        val tree =
            limitedTree(
                doc =
                    docOf(
                        definitions =
                            PATTERN.define(
                                "p",
                                listOf(element = hidden),
                            ),
                        drawn =
                            List(size = 3) {
                                PATTERN.refer("p")
                            },
                    ),
                issues = issues,
                limit = 2,
            )
        issues.assertNone()
        assertEquals(expected = CIRCLES + 3, actual = shapes(tree = tree))
    }

    @Test
    fun `a marker that shows the pattern of its shape counts it for that shape`() {
        val marker =
            Build.marker(
                children =
                    List(size = 4) {
                        unitRect(style = Style(fill = Paint.ContextFill))
                    }.toPersistentList(),
                id = "m",
            )
        val tile = PATTERN.define("p", List(size = MANY) { unitRect() })
        val line = persistentListOf(Point(x = 0f, y = 0f), Point(x = 1f, y = 1f))
        val plain = Build.polyline(points = line, style = Style(markerStart = "m"))
        val painted = Build.polyline(points = line, style = Style(markerStart = "m", fill = Paint.Ref(id = "p")))
        val outcomes =
            listOf(listOf(plain, painted), listOf(painted, plain)).map { drawn ->
                val issues = IssueRecorder()
                val tree =
                    limitedTree(doc = docOf(definitions = tile + marker, drawn = drawn), issues = issues, limit = 5)
                "${issues.issues.size} error, tiles ${shapes(tree = tree) / MANY}"
            }
        assertEquals(expected = List(size = 2) { "1 error, tiles 1" }, actual = outcomes)
    }

    @Test
    fun `copies count the filter functions and the clip shapes in their style`() {
        val blurs = List(size = HEAVY_PARTS) { FilterPrimitive.Offset(dx = 1f, dy = 0f) }.toPersistentList()
        val corners = List(size = HEAVY_PARTS) { ONE to ONE }.toPersistentList()
        val styles =
            mapOf(
                "filter" to Style(filter = FilterValue.Inline(primitives = blurs)),
                "clip" to
                    Style(
                        clipPath =
                            ClipPathValue.Shape(
                                shape = BasicShape.Polygon(rule = FillRule.NonZero, points = corners),
                                referenceBox = GeometryBox.FillBox,
                            ),
                    ),
            )
        val copied =
            styles.mapValues { (_, style) ->
                val issues = IssueRecorder()
                limitedTree(
                    doc =
                        docOf(
                            definitions =
                                listOf(
                                    element = unitRect(style = style, id = "u"),
                                ),
                            drawn =
                                List(size = 4) {
                                    Build.use(href = "#u")
                                },
                        ),
                    issues = issues,
                )
                val masks = MASK.define("m", listOf(element = unitRect(style = style)))
                limitedTree(
                    doc = docOf(definitions = masks, drawn = List(size = 5) { MASK.refer("m") }),
                    issues = issues,
                )
                limitedTree(
                    doc =
                        docOf(
                            definitions = emptyList(),
                            drawn =
                                List(size = 5) {
                                    unitRect(style = style)
                                },
                        ),
                    issues = issues,
                    limit = 0,
                )
                issues.issues.size
            }
        assertEquals(expected = styles.mapValues { 2 }, actual = copied)
    }

    @Test
    fun `a definition that is left out costs the definitions in it nothing`() {
        val inner = MASK.define("i", listOf(element = unitRect()))
        val outer = MASK.define("o", List(size = 2) { MASK.refer("i") })
        val issues = IssueRecorder()
        val tree =
            limitedTree(
                doc = docOf(definitions = inner + outer, drawn = listOf(MASK.refer("o"), MASK.refer("i"))),
                issues = issues,
                limit = 0,
            )
        issues.assertCount(count = 1)
        assertEquals(expected = CIRCLES + 2 + 1, actual = shapes(tree = tree))
    }

    @Test
    fun `a shape without an area costs the definitions it names nothing`() {
        val style = Style(markerStart = "m", mask = MaskValue.Ref(id = "k"))
        val definitions =
            MARKER.define("m", listOf(element = unitRect())) + MASK.define("k", listOf(element = unitRect()))
        val empty =
            listOf(
                Build.rect(x = 0f, y = 0f, width = 0f, height = 1f, style = style),
                Build.circle(cx = 0f, cy = 0f, r = 0f, style = style),
                Build.ellipse(cx = 0f, cy = 0f, rx = 1f, ry = 0f, style = style),
                Build.polyline(points = persistentListOf(Point(x = 0f, y = 0f)), style = style),
                Build.polygon(points = persistentListOf(Point(x = 0f, y = 0f)), style = style),
                Build.path(d = PathData(commands = persistentListOf()), style = style),
            )
        val issues = IssueRecorder()
        limitedTree(
            doc =
                docOf(
                    definitions = definitions,
                    drawn =
                        empty +
                            Build.polyline(
                                points = persistentListOf(Point(x = 0f, y = 0f), Point(x = 1f, y = 0f)),
                                style = style,
                            ),
                ),
            issues = issues,
            limit = 0,
        )
        assertEquals(expected = emptyList(), actual = issues.issues.filter { it.severity == Severity.Error })
    }

    @Test
    fun `long chains of gradients and patterns count the links that are followed`() {
        val gradients = List(size = CHAIN) { Build.linearGradient(id = "d$it", href = "d${it + 1}") }
        val patterns = List(size = CHAIN) { Build.pattern(id = "d$it", href = "d${it + 1}") }
        val outcomes =
            listOf(gradients, patterns).map { definitions ->
                errorsOf(doc = docOf(definitions = definitions, drawn = List(size = CHAIN) { PATTERN.refer("d$it") })) {
                    "elements" in
                        it
                }
            }
        assertEquals(expected = List(size = 2) { "1 error, before and after drawn" }, actual = outcomes)
    }

    @Test
    fun `gradients that take their stops from one count little`() {
        val stops = List(size = FAN_OUT) { SvgStop(offset = 0f) }.toPersistentList()
        val gradients = List(size = HEAVY_USES) { Build.linearGradient(id = "d$it", href = "stops") }
        val doc =
            docOf(
                definitions =
                    gradients +
                        Build.linearGradient(
                            id = "stops",
                            stops = stops,
                        ),
                drawn =
                    List(size = HEAVY_USES) {
                        PATTERN.refer("d$it")
                    },
            )
        val issues = IssueRecorder()
        limitedTree(doc = doc, issues = issues, limit = 2 * HEAVY_USES)
        issues.assertNone()
    }

    @Test
    fun `the elements around a tref count for the depth of the text it shows`() {
        val texts =
            List(size = FAN_OUT) { index ->
                val inner: SvgTextRun = SvgTextRun.Tref(href = "t${index + 1}")
                val nested =
                    (1..MAX_LEVELS / 4).fold(
                        initial = inner,
                    ) { run, _ -> SvgTextRun.Tspan(runs = persistentListOf(run)) }
                Build.text(id = "t$index", runs = persistentListOf(nested))
            }
        val last = Build.text(id = "t$FAN_OUT", runs = persistentListOf(SvgTextRun.Text(content = "a")))
        val drawn = Build.text(runs = persistentListOf(SvgTextRun.Tref(href = "t0")))
        assertEquals(
            expected = "1 error, before and after drawn",
            actual =
                errorsOf(
                    doc =
                        docOf(
                            definitions =
                                texts + last,
                            drawn = listOf(element = drawn),
                        ),
                ) { "$MAX_LEVELS levels" in it },
        )
    }
}

/** One kind of reference: a definition with some content, and an element that refers to it. */
private class ReferenceKind(
    val leaf: SvgNode = unitRect(),
    val define: (id: String, content: List<SvgNode>) -> List<SvgNode>,
    val refer: (id: String) -> SvgNode,
) {
    /** A definition holding [FAN_OUT] references to the next one, and so on for [levels]. */
    fun fanOut(levels: Int): SvgDocument = nested(levels = levels, fanOut = FAN_OUT)

    fun chain(length: Int): SvgDocument = nested(levels = length, fanOut = 1)

    /** [times] references to one definition of [FAN_OUT] references. */
    fun repeated(times: Int): SvgDocument =
        docOf(
            definitions = define("d0", listOf(element = leaf)) + define("d1", List(size = FAN_OUT) { refer("d0") }),
            drawn = List(size = times) { refer("d1") },
        )

    private fun nested(
        levels: Int,
        fanOut: Int,
    ): SvgDocument {
        val inner = (1..levels).flatMap { level -> define("d$level", List(size = fanOut) { refer("d${level - 1}") }) }
        return docOf(
            definitions = define("d0", listOf(element = leaf)) + inner,
            drawn = listOf(element = refer("d$levels")),
        )
    }
}

private val MASK =
    ReferenceKind(
        define = { id, content -> listOf(element = Build.mask(children = content.toPersistentList(), id = id)) },
        refer = { unitRect(style = Style(mask = MaskValue.Ref(id = it))) },
    )

private val CLIP_PATH =
    ReferenceKind(
        define = { id, content -> listOf(element = Build.clipPath(children = content.toPersistentList(), id = id)) },
        refer = { unitRect(style = Style(clipPath = ClipPathValue.Ref(id = it))) },
    )

private val PATTERN =
    ReferenceKind(
        define = {
            id,
            content,
            ->
            listOf(element = Build.pattern(id = id, tile = content.toPersistentList(), width = ONE, height = ONE))
        },
        refer = { unitRect(style = Style(fill = Paint.Ref(id = it))) },
    )

private val MARKER =
    ReferenceKind(
        define = { id, content -> listOf(element = Build.marker(children = content.toPersistentList(), id = id)) },
        refer = {
            Build.polyline(
                points = persistentListOf(Point(x = 0f, y = 0f), Point(x = 1f, y = 0f)),
                style = Style(markerStart = it),
            )
        },
    )

private val KINDS =
    mapOf(
        "mask" to MASK,
        "clipPath" to CLIP_PATH,
        "pattern" to PATTERN,
        "pattern on a text" to
            ReferenceKind(
                define = PATTERN.define,
                refer = {
                    Build.text(
                        runs = persistentListOf(SvgTextRun.Text(content = "a")),
                        style = Style(fill = Paint.Ref(id = it)),
                    )
                },
            ),
        "pattern of a line from a group around a text" to
            ReferenceKind(
                define = PATTERN.define,
                refer = {
                    val text =
                        Build.text(
                            runs = persistentListOf(SvgTextRun.Text(content = "a")),
                            style = Style(fill = Paint.None),
                        )
                    val underline = TextDecoration(underline = true, overline = false, lineThrough = false)
                    Build.g(
                        children = persistentListOf(text),
                        style = Style(fill = Paint.Ref(id = it), textDecoration = underline),
                    )
                },
            ),
        "pattern around a part of a text" to
            ReferenceKind(
                define = PATTERN.define,
                refer = {
                    val part =
                        SvgTextRun.Tspan(
                            runs = persistentListOf(SvgTextRun.Text(content = "a")),
                            style = Style(strokeWidth = 2f),
                        )
                    Build.text(
                        runs = persistentListOf(part),
                        style = Style(stroke = Paint.Ref(id = it), strokeWidth = 0f),
                    )
                },
            ),
        "marker" to MARKER,
        "feImage" to
            ReferenceKind(
                define = { id, content ->
                    val image =
                        FilterPrimitive.Image(
                            href = "#$id",
                            preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                            image = ImageRef.Unresolved(href = "#$id"),
                        )
                    listOf(
                        Build.filter(id = "f$id", primitives = persistentListOf(image)),
                        Build.g(children = content.toPersistentList(), id = id),
                    )
                },
                refer = { unitRect(style = Style(filter = FilterValue.Ref(id = "f$it"))) },
            ),
        "tref" to
            ReferenceKind(
                leaf = Build.text(runs = persistentListOf(SvgTextRun.Text(content = "a"))),
                define = { id, content ->
                    listOf(
                        element =
                            Build.text(
                                id = id,
                                runs = content.filterIsInstance<SvgText>().flatMap { it.runs }.toPersistentList(),
                            ),
                    )
                },
                refer = { Build.text(runs = persistentListOf(SvgTextRun.Tref(href = it))) },
            ),
    )

private val ONE = Length(value = 1f, unit = LengthUnit.USER)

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
): List<Renderable> = VektorPipeline.renderTree(document = doc, maxCreatedElements = limit, onIssue = issues::report)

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
            listOf(Build.defs(children = definitions.toPersistentList()), Build.circle(cx = 0f, cy = 0f, r = BEFORE)) +
                drawn + Build.circle(cx = 0f, cy = 0f, r = AFTER)
        ).toTypedArray(),
    )

private const val BEFORE = 101f
private const val AFTER = 102f

/** How many errors [doc] reports, those that do not satisfy [isExpected], and whether the plain circles around its references are drawn. */
private fun errorsOf(
    doc: SvgDocument,
    isExpected: (message: String) -> Boolean,
): String =
    runCatching {
        drawnErrorsOf(doc = doc, isExpected = isExpected)
    }.getOrElse { it::class.simpleName.orEmpty() }

private fun drawnErrorsOf(
    doc: SvgDocument,
    isExpected: (message: String) -> Boolean,
): String {
    val issues = IssueRecorder()
    val drawn = VektorPipeline.renderTree(document = doc, onIssue = issues::report).flatMap(transform = ::radii)
    val errors = issues.issues.filter { it.severity == Severity.Error }
    val unexpected = errors.filterNot { isExpected(it.message) }
    val ends =
        if (drawn.firstOrNull() == BEFORE && drawn.lastOrNull() == AFTER) {
            "before and after drawn"
        } else {
            "drawn $drawn"
        }
    return (listOf(element = "${errors.size} error") + unexpected.map { it.message } + ends).joinToString()
}

/** The half widths of the shapes of more than 100 in [node]. */
private fun radii(node: Renderable): List<Float> =
    when (node) {
        is Container -> node.children.flatMap(transform = ::radii)

        is PathLike -> listOf(element = node.bounds.width / 2).filter { it > 100f }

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
                shapes(tree = node.children) + shapes(tree = node.mask?.content.orEmpty()) + shapes(clip = node.clip) +
                    fragments.sumOf { shapes(tree = it.content) }
            }

            is PathLike -> {
                1 + shapes(clip = node.clip) + shapes(paint = node.fill)
            }

            is TextLike -> {
                node.runs.distinctBy { it.style }.sumOf {
                    shapes(paint = it.style.fill) +
                        shapes(paint = it.style.stroke?.paint)
                }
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
        clip.children.sumOf { 1 + shapes(clip = it.intersect) } + shapes(clip = clip.intersect)
    }

private fun shapes(paint: ResolvedPaint?): Int =
    when (paint) {
        is ResolvedPaint.Pattern -> shapes(tree = paint.tile)

        is ResolvedPaint.Solid,
        is ResolvedPaint.Gradient,
        ResolvedPaint.None,
        null,
        -> 0
    }
