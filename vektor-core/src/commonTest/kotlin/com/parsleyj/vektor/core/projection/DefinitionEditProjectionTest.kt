package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.core.projection.internal.domain.DefsEpoch
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionKey
import com.parsleyj.vektor.core.projection.internal.domain.ReadNode
import com.parsleyj.vektor.core.projection.internal.domain.WalkIssues
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.remove
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import com.parsleyj.vektor.build.path

/**
 * Edits of a node that another node's projection reads by id. The reading
 * node stays value-equal, so only the definitions axis of the projection memo
 * can tell the two documents apart. Every edit is projected through the warmed
 * cache and compared with the no-memo reference.
 */
class DefinitionEditProjectionTest {
    @Test
    fun `editing any kind of definition or referenced node re-projects its readers`() {
        val stale = referencedNodeEdits().filter { edit -> isStale(edit = edit) }.map { it.name }
        assertEquals(expected = emptyList(), actual = stale, message = "these edits drew from an old projection")
    }

    @Test
    fun `an edit whose definitions hash the same as before still re-projects`() {
        val stale = collidingEdits().filter { edit -> isStale(edit = edit) }.map { it.name }
        assertEquals(expected = emptyList(), actual = stale, message = "these edits drew from an old projection")
    }

    @Test
    fun `lookups after a colliding edit compare the definitions once however many there are`() {
        assertEquals(expected = comparisonsFor(lookups = 1), actual = comparisonsFor(lookups = 50))
    }

    @Test
    fun `an ordinary shape edit reuses the rest of a document with referenced nodes`() {
        val before =
            svgDocOf(
                Build.defs(
                    children =
                        persistentListOf(
                            horizontalPath(id = DEF_ID),
                            feImageFilter(id = "filter", target = SIBLING_ID),
                        ),
                ),
                Build.text(runs = textPathRuns(), id = "text"),
                Build.rect(
                    x = 0f,
                    y = 40f,
                    width = 10f,
                    height = 10f,
                    style = Style(filter = FilterValue.Ref(id = "filter")),
                    id = "filtered",
                ),
                Build.rect(x = 0f, y = 60f, width = 10f, height = 10f, id = SIBLING_ID),
                Build.rect(x = 0f, y = 80f, width = 10f, height = 10f, id = EDITED_ID),
            )
        assertIncrementalEdit(
            edit = ProjectionEdit(before = before, after = before.set(svgId = EDITED_ID, attr = SvgRect.X, value = 5f)),
            spineDepth = ROOT_AND_LEAF,
            reusedIds = listOf("text", "filtered", SIBLING_ID),
        )
    }

    /** Whether the memoized projection after [edit] differs from the reference; the edit itself must be visible. */
    private fun isStale(edit: NamedEdit): Boolean {
        val projection = projectEdit(edit = ProjectionEdit(before = edit.before, after = edit.edit(edit.before)))
        val expected = drawingOf(tree = projection.reference)
        assertNotEquals(
            illegal = drawingOf(tree = projection.before),
            actual = expected,
            message = "\"${edit.name}\" must change the drawing",
        )
        return drawingOf(tree = projection.after) != expected
    }

    /** [tree] as text without node ids: `<use>` and marker copies get fresh ones in every render. */
    private fun drawingOf(tree: List<Renderable>): String =
        tree.toString().replace(regex = nodeIdPattern, replacement = "")
}

/** One row of the edit tables: a document and an edit of a node that another node reads. */
private class NamedEdit(
    val name: String,
    val before: SvgDocument,
    val edit: (SvgDocument) -> SvgDocument,
)

/** SVG id of the definition or referenced node. */
private const val DEF_ID: String = "def"

/** SVG id of the shape inside the definition that an edit moves. */
private const val PART_ID: String = "part"

private val nodeIdPattern: Regex = Regex(pattern = "NodeId\\(raw=\\d+\\)")
private val red: Color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
private val blue: Color = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)

private fun referencedNodeEdits(): List<NamedEdit> =
    definitionEdits() + templateEdits() + textReferenceEdits() + feImageEdits() + useEdits()

private fun definitionEdits(): List<NamedEdit> =
    listOf(
        NamedEdit(
            name = "clipPath",
            before = document(clipOf(child = part()), user = clippedRect()),
        ) { doc -> doc.movePart() },
        NamedEdit(
            name = "clipPath clipped by another",
            before =
                document(
                    Build.clipPath(
                        children = persistentListOf(box()),
                        id = "outer",
                        style = Style(clipPath = ClipPathValue.Ref(id = DEF_ID)),
                    ),
                    clipOf(child = part()),
                    user = clippedRect(clipId = "outer"),
                ),
        ) { doc -> doc.movePart() },
        NamedEdit(
            name = "clipPath behind a shape with the same id",
            before = document(box(id = DEF_ID), clipOf(child = part()), user = clippedRect()),
        ) { doc -> doc.remove(nodeId = doc.node(svgId = DEF_ID).nodeId) },
        NamedEdit(
            name = "mask",
            before = document(maskOf(child = part()), user = maskedRect()),
        ) { doc -> doc.movePart() },
        NamedEdit(
            name = "marker",
            before =
                document(
                    Build.marker(children = persistentListOf(part()), id = DEF_ID),
                    user = Build.line(x1 = 0f, y1 = 0f, x2 = 50f, y2 = 50f, style = Style(markerEnd = DEF_ID)),
                ),
        ) { doc -> doc.movePart() },
        NamedEdit(
            name = "linearGradient",
            before = document(Build.linearGradient(id = DEF_ID, stops = stops(first = red)), user = filledRect()),
        ) { doc ->
            doc.redefine(definition = Build.linearGradient(id = DEF_ID, stops = stops(first = blue)))
        },
        NamedEdit(
            name = "radialGradient",
            before = document(Build.radialGradient(id = DEF_ID, stops = stops(first = red)), user = filledRect()),
        ) { doc ->
            doc.redefine(definition = Build.radialGradient(id = DEF_ID, stops = stops(first = blue)))
        },
        NamedEdit(
            name = "color-interpolation of the elements around a gradient",
            before = document(Build.linearGradient(id = DEF_ID, stops = stops(first = red)), user = filledRect()),
        ) { doc ->
            doc.set(
                id = doc.root.nodeId,
                attr = Attributes.Style,
                value = Style(colorInterpolation = ColorInterpolation.LINEAR_RGB),
            )
        },
        NamedEdit(
            name = "pattern",
            before = document(patternOf(tile = box()), user = filledRect()),
        ) { doc -> doc.redefine(definition = patternOf(tile = box(x = 5f))) },
        NamedEdit(
            name = "pattern on a text",
            before =
                document(
                    patternOf(tile = box()),
                    user = Build.text(runs = literalRuns(content = "a"), style = Style(fill = Paint.Ref(id = DEF_ID))),
                ),
        ) { doc -> doc.redefine(definition = patternOf(tile = box(x = 5f))) },
        NamedEdit(
            name = "gradient around a part of a text",
            before =
                document(
                    Build.linearGradient(id = DEF_ID, stops = stops(first = red)),
                    user =
                        Build.text(
                            runs =
                                persistentListOf(
                                    SvgTextRun.Tspan(
                                        runs = literalRuns(content = "a"),
                                        style = Style(stroke = Paint.Ref(id = DEF_ID)),
                                    ),
                                ),
                        ),
                ),
        ) { doc -> doc.redefine(definition = Build.linearGradient(id = DEF_ID, stops = stops(first = blue))) },
        NamedEdit(
            name = "solidColor",
            before = document(Build.solidColor(id = DEF_ID, solidColor = red), user = filledRect()),
        ) { doc ->
            doc.redefine(definition = Build.solidColor(id = DEF_ID, solidColor = blue))
        },
        NamedEdit(
            name = "filter",
            before = document(Build.filter(id = DEF_ID, primitives = blur(deviation = 1f)), user = filteredRect()),
        ) { doc ->
            doc.set(svgId = DEF_ID, attr = SvgFilter.Primitives, value = blur(deviation = 2f))
        },
    )

private fun templateEdits(): List<NamedEdit> =
    listOf(
        NamedEdit(
            name = "gradient template",
            before =
                document(
                    Build.linearGradient(id = "derived", href = DEF_ID),
                    Build.linearGradient(id = DEF_ID, stops = stops(first = red)),
                    user = filledRect(paintId = "derived"),
                ),
        ) { doc -> doc.redefine(definition = Build.linearGradient(id = DEF_ID, stops = stops(first = blue))) },
        NamedEdit(
            name = "pattern template",
            before =
                document(
                    Build.pattern(id = "derived", href = DEF_ID),
                    patternOf(tile = box()),
                    user = filledRect(paintId = "derived"),
                ),
        ) { doc -> doc.redefine(definition = patternOf(tile = box(x = 5f))) },
        NamedEdit(
            name = "solidColor inside a pattern tile",
            before =
                document(
                    patternOf(tile = filledRect(), id = "tiled"),
                    Build.solidColor(id = DEF_ID, solidColor = red),
                    user = filledRect(paintId = "tiled"),
                ),
        ) { doc -> doc.redefine(definition = Build.solidColor(id = DEF_ID, solidColor = blue)) },
    )

private fun textReferenceEdits(): List<NamedEdit> =
    listOf(
        NamedEdit(name = "textPath path data", before = textPathDocument()) { doc ->
            doc.set(svgId = DEF_ID, attr = SvgPath.D, value = horizontalPath(y = 80f).d)
        },
        NamedEdit(name = "textPath path transform", before = textPathDocument()) { doc ->
            doc.set(svgId = DEF_ID, attr = Attributes.Transform, value = Affine.translate(tx = 0f, ty = 50f))
        },
        NamedEdit(
            name = "textPath path removed",
            before = textPathDocument(),
        ) { doc -> doc.remove(nodeId = doc.node(svgId = DEF_ID).nodeId) },
        NamedEdit(
            name = "tref",
            before = document(textNode(content = "Hello"), user = Build.text(runs = trefRuns())),
        ) { doc -> doc.set(svgId = DEF_ID, attr = SvgText.Runs, value = literalRuns(content = "World")) },
        NamedEdit(
            name = "tref to a text that holds a tref",
            before =
                document(
                    Build.text(runs = trefRuns(), id = "middle"),
                    textNode(content = "Hello"),
                    user = Build.text(runs = trefRuns(targetId = "middle")),
                ),
        ) { doc -> doc.set(svgId = DEF_ID, attr = SvgText.Runs, value = literalRuns(content = "World")) },
        NamedEdit(
            name = "tref nested in a tspan",
            before =
                document(
                    textNode(content = "Hello"),
                    user = Build.text(runs = persistentListOf(SvgTextRun.Tspan(runs = trefRuns()))),
                ),
        ) { doc -> doc.set(svgId = DEF_ID, attr = SvgText.Runs, value = literalRuns(content = "World")) },
        NamedEdit(
            name = "tref nested in a textPath",
            before =
                document(
                    horizontalPath(id = "line"),
                    textNode(content = "Hello"),
                    user = Build.text(runs = textPathRuns(pathId = "line", runs = trefRuns())),
                ),
        ) { doc -> doc.set(svgId = DEF_ID, attr = SvgText.Runs, value = literalRuns(content = "World")) },
    )

private fun feImageEdits(): List<NamedEdit> {
    val filtered = filteredRect(filterId = "filter")
    val filter = feImageFilter(id = "filter", target = DEF_ID)
    return listOf(
        NamedEdit(
            name = "feImage target",
            before = document(filter, box(id = DEF_ID), user = filtered),
        ) { doc -> doc.set(svgId = DEF_ID, attr = SvgRect.X, value = 5f) },
        NamedEdit(
            name = "shape inside a feImage target",
            before = document(filter, Build.g(children = persistentListOf(part()), id = DEF_ID), user = filtered),
        ) { doc -> doc.movePart() },
        NamedEdit(
            name = "style inherited by a feImage target",
            before =
                document(
                    filter,
                    Build.g(children = persistentListOf(box(id = DEF_ID)), id = GROUP_ID),
                    user = filtered,
                ),
        ) { doc -> doc.restyle(svgId = GROUP_ID) { it.copy(fill = Paint.Solid(color = blue)) } },
        NamedEdit(
            name = "feImage target of a filter written on the shape",
            before =
                document(
                    box(id = DEF_ID),
                    user =
                        Build.rect(
                            x = 0f,
                            y = 0f,
                            width = 60f,
                            height = 60f,
                            style = Style(filter = FilterValue.Inline(primitives = feImage(target = DEF_ID))),
                        ),
                ),
        ) { doc -> doc.set(svgId = DEF_ID, attr = SvgRect.X, value = 5f) },
    )
}

private fun useEdits(): List<NamedEdit> =
    listOf(
        NamedEdit(
            name = "use target",
            before = document(box(id = DEF_ID), user = Build.use(href = DEF_ID)),
        ) { doc -> doc.set(svgId = DEF_ID, attr = SvgRect.X, value = 5f) },
        NamedEdit(
            name = "symbol",
            before =
                document(
                    Build.symbol(children = persistentListOf(part()), id = DEF_ID),
                    user = Build.use(href = DEF_ID, width = 50f, height = 50f),
                ),
        ) { doc -> doc.movePart() },
    )

/** Edits that leave a node's 32-bit `hashCode` unchanged (on the JVM and native), so a hash cannot see them. */
private fun collidingEdits(): List<NamedEdit> =
    listOf(
        collision(
            name = "clipPath moved from 0,0 to 2,2",
            definition = clipOf(child = part()),
            user = clippedRect(),
            target = Rect(x = 2f, y = 2f, width = 20f, height = 20f),
        ),
        collision(
            name = "clipPath moved from 33,33 to 34,17",
            definition = clipOf(child = part(x = 33f, y = 33f)),
            user = clippedRect(),
            target = Rect(x = 34f, y = 17f, width = 20f, height = 20f),
        ),
        collision(
            name = "clipPath moved from 64,80 to 68,21",
            definition = clipOf(child = part(x = 64f, y = 80f)),
            user = clippedRect(),
            target = Rect(x = 68f, y = 21f, width = 20f, height = 20f),
        ),
        collision(
            name = "clipPath resized from 33 x 49 to 34 x 25",
            definition = clipOf(child = part(width = 33f, height = 49f)),
            user = clippedRect(),
            target = Rect(x = 0f, y = 0f, width = 34f, height = 25f),
        ),
        collision(
            name = "mask moved from 0,0 to 2,2",
            definition = maskOf(child = part()),
            user = maskedRect(),
            target = Rect(x = 2f, y = 2f, width = 20f, height = 20f),
        ),
    )

/** An edit that puts the definition's inner shape at [target]. */
private fun collision(
    name: String,
    definition: SvgNode,
    user: SvgNode,
    target: Rect,
): NamedEdit =
    NamedEdit(name = name, before = document(definition, user = user)) { doc ->
        doc
            .set(svgId = PART_ID, attr = SvgRect.X, value = target.x)
            .set(svgId = PART_ID, attr = SvgRect.Y, value = target.y)
            .set(svgId = PART_ID, attr = SvgRect.Width, value = target.width)
            .set(svgId = PART_ID, attr = SvgRect.Height, value = target.height)
    }

/** How often the definitions are compared by value while [lookups] unchanged shapes are looked up after a colliding edit. */
private fun comparisonsFor(lookups: Int): Int {
    val before = CollidingList(nodes = listOf(element = clipOf(child = part())))
    val after = CollidingList(nodes = listOf(element = clipOf(child = part(x = 2f, y = 2f))))
    val cache = ProjectionCache()
    val shapes = List(size = lookups) { index -> box(x = index.toFloat()) }
    for (epoch in listOf(
        DefsEpoch(nodes = before.map(transform = ::ReadNode)),
        DefsEpoch(nodes = after.map(transform = ::ReadNode)),
    )) {
        for (shape in shapes) {
            val key = ProjectionKey(subtree = shape, defsEpoch = epoch, parentCtm = null, viewport = null)
            cache.getOrComputeNullable(key = key, issues = WalkIssues(target = NoopIssueSink)) { null }
        }
    }
    assertEquals(expected = 2 * lookups, actual = cache.misses, message = "the edit must miss for every shape")
    return before.comparisons + after.comparisons
}

/** A list whose hash equals that of every other one, and that counts its comparisons by value. */
private class CollidingList(
    private val nodes: List<SvgNode>,
) : List<SvgNode> by nodes {
    var comparisons: Int = 0

    override fun equals(other: Any?): Boolean {
        comparisons += 1
        return other is CollidingList && nodes == other.nodes
    }

    override fun hashCode(): Int = 0
}

private fun document(
    vararg definitions: SvgNode,
    user: SvgNode,
): SvgDocument =
    svgDocOf(
        Build.defs(children = persistentListOf(*definitions)),
        user,
        viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
    )

private fun SvgDocument.movePart(): SvgDocument = set(svgId = PART_ID, attr = SvgRect.X, value = 5f)

private fun SvgDocument.redefine(definition: SvgNode): SvgDocument =
    replace(nodeId = node(svgId = DEF_ID).nodeId, new = definition)

private fun box(
    x: Float = 0f,
    id: String? = null,
): SvgNode = Build.rect(x = x, y = 0f, width = 20f, height = 20f, id = id)

private fun part(
    x: Float = 0f,
    y: Float = 0f,
    width: Float = 20f,
    height: Float = 20f,
): SvgNode = Build.rect(x = x, y = y, width = width, height = height, id = PART_ID)

private fun clipOf(child: SvgNode): SvgNode = Build.clipPath(children = persistentListOf(child), id = DEF_ID)

private fun maskOf(child: SvgNode): SvgNode = Build.mask(children = persistentListOf(child), id = DEF_ID)

private fun patternOf(
    tile: SvgNode,
    id: String = DEF_ID,
): SvgNode =
    Build.pattern(
        id = id,
        tile = persistentListOf(tile),
        width = Length(value = 0.5f, unit = LengthUnit.USER),
        height = Length(value = 0.5f, unit = LengthUnit.USER),
    )

private fun stops(first: Color): ImmutableList<SvgStop> =
    persistentListOf(
        SvgStop(offset = 0f, stopColor = first),
        SvgStop(offset = 1f, stopColor = Color.Resolved(r = 0f, g = 1f, b = 0f, a = 1f)),
    )

private fun blur(deviation: Float): ImmutableList<FilterPrimitive> =
    persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = deviation))

private fun feImage(target: String): ImmutableList<FilterPrimitive> =
    persistentListOf(
        FilterPrimitive.Image(
            href = "#$target",
            preserveAspectRatio = PreserveAspectRatio.DEFAULT,
            image = ImageRef.Unresolved(href = "#$target"),
        ),
    )

private fun feImageFilter(
    id: String,
    target: String,
): SvgNode = Build.filter(id = id, primitives = feImage(target = target))

private fun clippedRect(clipId: String = DEF_ID): SvgNode =
    Build.rect(x = 0f, y = 0f, width = 100f, height = 100f, style = Style(clipPath = ClipPathValue.Ref(id = clipId)))

private fun maskedRect(): SvgNode =
    Build.rect(x = 0f, y = 0f, width = 60f, height = 60f, style = Style(mask = MaskValue.Ref(id = DEF_ID)))

private fun filledRect(paintId: String = DEF_ID): SvgNode =
    Build.rect(x = 0f, y = 0f, width = 60f, height = 60f, style = Style(fill = Paint.Ref(id = paintId)))

private fun filteredRect(filterId: String = DEF_ID): SvgNode =
    Build.rect(x = 0f, y = 0f, width = 60f, height = 60f, style = Style(filter = FilterValue.Ref(id = filterId)))

private fun horizontalPath(
    y: Float = 30f,
    id: String? = null,
): SvgPath =
    Build.path(id = id) {
        moveTo(x = 0f, y = y)
        lineTo(x = 90f, y = y)
    }

private fun textPathDocument(): SvgDocument =
    document(horizontalPath(id = DEF_ID), user = Build.text(runs = textPathRuns()))

private fun textPathRuns(
    pathId: String = DEF_ID,
    runs: ImmutableList<SvgTextRun> = literalRuns(content = "Hello"),
): ImmutableList<SvgTextRun> = persistentListOf(SvgTextRun.TextPath(href = pathId, runs = runs))

private fun trefRuns(targetId: String = DEF_ID): ImmutableList<SvgTextRun> =
    persistentListOf(SvgTextRun.Tref(href = targetId))

private fun literalRuns(content: String): ImmutableList<SvgTextRun> =
    persistentListOf(SvgTextRun.Text(content = content))

private fun textNode(content: String): SvgNode = Build.text(runs = literalRuns(content = content), id = DEF_ID)
