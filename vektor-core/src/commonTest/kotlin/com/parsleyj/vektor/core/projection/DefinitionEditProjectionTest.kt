package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ColorInterpolation
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.internal.domain.DefsEpoch
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionKey
import com.parsleyj.vektor.core.projection.internal.domain.ReadNode
import com.parsleyj.vektor.core.projection.internal.domain.WalkIssues
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Edits of a node that another node's projection reads by id. The reading
 * node stays value-equal, so only the definitions axis of the projection memo
 * can tell the two documents apart. Every edit is projected through the warmed
 * cache and compared with the no-memo reference.
 */
class DefinitionEditProjectionTest {
    @Test
    fun `editing any kind of definition or referenced node re-projects its readers`() {
        val stale = referencedNodeEdits().filter { edit -> isStale(edit) }.map { it.name }
        assertEquals(emptyList(), stale, "these edits drew from an old projection")
    }

    @Test
    fun `an edit whose definitions hash the same as before still re-projects`() {
        val stale = collidingEdits().filter { edit -> isStale(edit) }.map { it.name }
        assertEquals(emptyList(), stale, "these edits drew from an old projection")
    }

    @Test
    fun `lookups after a colliding edit compare the definitions once however many there are`() {
        assertEquals(comparisonsFor(lookups = 1), comparisonsFor(lookups = 50))
    }

    @Test
    fun `an ordinary shape edit reuses the rest of a document with referenced nodes`() {
        val before =
            svgDocOf(
                Build.defs(persistentListOf(horizontalPath(id = DEF_ID), feImageFilter(id = "filter", target = SIBLING_ID))),
                Build.text(runs = textPathRuns(), id = "text"),
                Build.rect(x = 0f, y = 40f, width = 10f, height = 10f, style = Style(filter = FilterValue.Ref("filter")), id = "filtered"),
                Build.rect(x = 0f, y = 60f, width = 10f, height = 10f, id = SIBLING_ID),
                Build.rect(x = 0f, y = 80f, width = 10f, height = 10f, id = EDITED_ID),
            )
        assertIncrementalEdit(
            ProjectionEdit(before, before.set(EDITED_ID, SvgRect.X, 5f)),
            ROOT_AND_LEAF,
            listOf("text", "filtered", SIBLING_ID),
        )
    }

    /** Whether the memoized projection after [edit] differs from the reference; the edit itself must be visible. */
    private fun isStale(edit: NamedEdit): Boolean {
        val projection = projectEdit(ProjectionEdit(edit.before, edit.edit(edit.before)))
        val expected = drawingOf(projection.reference)
        assertNotEquals(drawingOf(projection.before), expected, "\"${edit.name}\" must change the drawing")
        return drawingOf(projection.after) != expected
    }

    /** [tree] as text without node ids: `<use>` and marker copies get fresh ones in every render. */
    private fun drawingOf(tree: List<Renderable>): String = tree.toString().replace(nodeIdPattern, "")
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

private val nodeIdPattern: Regex = Regex("NodeId\\(raw=\\d+\\)")
private val red: Color = Color.Resolved(1f, 0f, 0f, 1f)
private val blue: Color = Color.Resolved(0f, 0f, 1f, 1f)

private fun referencedNodeEdits(): List<NamedEdit> =
    definitionEdits() + templateEdits() + textReferenceEdits() + feImageEdits() + useEdits()

private fun definitionEdits(): List<NamedEdit> =
    listOf(
        NamedEdit("clipPath", document(clipOf(part()), user = clippedRect())) { doc -> doc.movePart() },
        NamedEdit(
            "clipPath clipped by another",
            document(
                Build.clipPath(persistentListOf(box()), id = "outer", style = Style(clipPath = ClipPathValue.Ref(DEF_ID))),
                clipOf(part()),
                user = clippedRect(clipId = "outer"),
            ),
        ) { doc -> doc.movePart() },
        NamedEdit(
            "clipPath behind a shape with the same id",
            document(box(id = DEF_ID), clipOf(part()), user = clippedRect()),
        ) { doc -> doc.remove(doc.node(DEF_ID).nodeId) },
        NamedEdit("mask", document(maskOf(part()), user = maskedRect())) { doc -> doc.movePart() },
        NamedEdit(
            "marker",
            document(
                Build.marker(persistentListOf(part()), id = DEF_ID),
                user = Build.line(0f, 0f, 50f, 50f, style = Style(markerEnd = DEF_ID)),
            ),
        ) { doc -> doc.movePart() },
        NamedEdit("linearGradient", document(Build.linearGradient(id = DEF_ID, stops = stops(red)), user = filledRect())) { doc ->
            doc.redefine(Build.linearGradient(id = DEF_ID, stops = stops(blue)))
        },
        NamedEdit("radialGradient", document(Build.radialGradient(id = DEF_ID, stops = stops(red)), user = filledRect())) { doc ->
            doc.redefine(Build.radialGradient(id = DEF_ID, stops = stops(blue)))
        },
        NamedEdit(
            "color-interpolation of the elements around a gradient",
            document(Build.linearGradient(id = DEF_ID, stops = stops(red)), user = filledRect()),
        ) { doc -> doc.set(doc.root.nodeId, Attributes.Style, Style(colorInterpolation = ColorInterpolation.LINEAR_RGB)) },
        NamedEdit("pattern", document(patternOf(box()), user = filledRect())) { doc -> doc.redefine(patternOf(box(x = 5f))) },
        NamedEdit(
            "pattern on a text",
            document(patternOf(box()), user = Build.text(runs = literalRuns("a"), style = Style(fill = Paint.Ref(DEF_ID)))),
        ) { doc -> doc.redefine(patternOf(box(x = 5f))) },
        NamedEdit(
            "gradient around a part of a text",
            document(
                Build.linearGradient(id = DEF_ID, stops = stops(red)),
                user =
                    Build.text(
                        runs = persistentListOf(SvgTextRun.Tspan(runs = literalRuns("a"), style = Style(stroke = Paint.Ref(DEF_ID)))),
                    ),
            ),
        ) { doc -> doc.redefine(Build.linearGradient(id = DEF_ID, stops = stops(blue))) },
        NamedEdit("solidColor", document(Build.solidColor(id = DEF_ID, solidColor = red), user = filledRect())) { doc ->
            doc.redefine(Build.solidColor(id = DEF_ID, solidColor = blue))
        },
        NamedEdit("filter", document(Build.filter(id = DEF_ID, primitives = blur(1f)), user = filteredRect())) { doc ->
            doc.set(DEF_ID, SvgFilter.Primitives, blur(2f))
        },
    )

private fun templateEdits(): List<NamedEdit> =
    listOf(
        NamedEdit(
            "gradient template",
            document(
                Build.linearGradient(id = "derived", href = DEF_ID),
                Build.linearGradient(id = DEF_ID, stops = stops(red)),
                user = filledRect(paintId = "derived"),
            ),
        ) { doc -> doc.redefine(Build.linearGradient(id = DEF_ID, stops = stops(blue))) },
        NamedEdit(
            "pattern template",
            document(Build.pattern(id = "derived", href = DEF_ID), patternOf(box()), user = filledRect(paintId = "derived")),
        ) { doc -> doc.redefine(patternOf(box(x = 5f))) },
        NamedEdit(
            "solidColor inside a pattern tile",
            document(
                patternOf(filledRect(), id = "tiled"),
                Build.solidColor(id = DEF_ID, solidColor = red),
                user = filledRect(paintId = "tiled"),
            ),
        ) { doc -> doc.redefine(Build.solidColor(id = DEF_ID, solidColor = blue)) },
    )

private fun textReferenceEdits(): List<NamedEdit> =
    listOf(
        NamedEdit("textPath path data", textPathDocument()) { doc ->
            doc.set(DEF_ID, SvgPath.D, horizontalPath(y = 80f).d)
        },
        NamedEdit("textPath path transform", textPathDocument()) { doc ->
            doc.set(DEF_ID, Attributes.Transform, Affine.translate(0f, 50f))
        },
        NamedEdit("textPath path removed", textPathDocument()) { doc -> doc.remove(doc.node(DEF_ID).nodeId) },
        NamedEdit(
            "tref",
            document(textNode("Hello"), user = Build.text(runs = trefRuns())),
        ) { doc -> doc.set(DEF_ID, SvgText.Runs, literalRuns("World")) },
        NamedEdit(
            "tref to a text that holds a tref",
            document(Build.text(runs = trefRuns(), id = "middle"), textNode("Hello"), user = Build.text(runs = trefRuns("middle"))),
        ) { doc -> doc.set(DEF_ID, SvgText.Runs, literalRuns("World")) },
        NamedEdit(
            "tref nested in a tspan",
            document(textNode("Hello"), user = Build.text(runs = persistentListOf(SvgTextRun.Tspan(runs = trefRuns())))),
        ) { doc -> doc.set(DEF_ID, SvgText.Runs, literalRuns("World")) },
        NamedEdit(
            "tref nested in a textPath",
            document(horizontalPath(id = "line"), textNode("Hello"), user = Build.text(runs = textPathRuns("line", trefRuns()))),
        ) { doc -> doc.set(DEF_ID, SvgText.Runs, literalRuns("World")) },
    )

private fun feImageEdits(): List<NamedEdit> {
    val filtered = filteredRect(filterId = "filter")
    val filter = feImageFilter(id = "filter", target = DEF_ID)
    return listOf(
        NamedEdit("feImage target", document(filter, box(id = DEF_ID), user = filtered)) { doc -> doc.set(DEF_ID, SvgRect.X, 5f) },
        NamedEdit(
            "shape inside a feImage target",
            document(filter, Build.g(persistentListOf(part()), id = DEF_ID), user = filtered),
        ) { doc -> doc.movePart() },
        NamedEdit(
            "style inherited by a feImage target",
            document(filter, Build.g(persistentListOf(box(id = DEF_ID)), id = GROUP_ID), user = filtered),
        ) { doc -> doc.restyle(GROUP_ID) { it.copy(fill = Paint.Solid(blue)) } },
        NamedEdit(
            "feImage target of a filter written on the shape",
            document(
                box(id = DEF_ID),
                user = Build.rect(0f, 0f, 60f, 60f, style = Style(filter = FilterValue.Inline(feImage(DEF_ID)))),
            ),
        ) { doc -> doc.set(DEF_ID, SvgRect.X, 5f) },
    )
}

private fun useEdits(): List<NamedEdit> =
    listOf(
        NamedEdit("use target", document(box(id = DEF_ID), user = Build.use(DEF_ID))) { doc -> doc.set(DEF_ID, SvgRect.X, 5f) },
        NamedEdit(
            "symbol",
            document(Build.symbol(persistentListOf(part()), id = DEF_ID), user = Build.use(DEF_ID, width = 50f, height = 50f)),
        ) { doc -> doc.movePart() },
    )

/** Edits that leave a node's 32-bit `hashCode` unchanged (on the JVM and native), so a hash cannot see them. */
private fun collidingEdits(): List<NamedEdit> =
    listOf(
        collision("clipPath moved from 0,0 to 2,2", clipOf(part()), clippedRect(), Rect(2f, 2f, 20f, 20f)),
        collision("clipPath moved from 33,33 to 34,17", clipOf(part(x = 33f, y = 33f)), clippedRect(), Rect(34f, 17f, 20f, 20f)),
        collision("clipPath moved from 64,80 to 68,21", clipOf(part(x = 64f, y = 80f)), clippedRect(), Rect(68f, 21f, 20f, 20f)),
        collision(
            "clipPath resized from 33 x 49 to 34 x 25",
            clipOf(part(width = 33f, height = 49f)),
            clippedRect(),
            Rect(0f, 0f, 34f, 25f),
        ),
        collision("mask moved from 0,0 to 2,2", maskOf(part()), maskedRect(), Rect(2f, 2f, 20f, 20f)),
    )

/** An edit that puts the definition's inner shape at [target]. */
private fun collision(
    name: String,
    definition: SvgNode,
    user: SvgNode,
    target: Rect,
): NamedEdit =
    NamedEdit(name, document(definition, user = user)) { doc ->
        doc
            .set(PART_ID, SvgRect.X, target.x)
            .set(PART_ID, SvgRect.Y, target.y)
            .set(PART_ID, SvgRect.Width, target.width)
            .set(PART_ID, SvgRect.Height, target.height)
    }

/** How often the definitions are compared by value while [lookups] unchanged shapes are looked up after a colliding edit. */
private fun comparisonsFor(lookups: Int): Int {
    val before = CollidingList(listOf(clipOf(part())))
    val after = CollidingList(listOf(clipOf(part(x = 2f, y = 2f))))
    val cache = ProjectionCache()
    val shapes = List(lookups) { index -> box(x = index.toFloat()) }
    for (epoch in listOf(DefsEpoch(before.map(::ReadNode)), DefsEpoch(after.map(::ReadNode)))) {
        for (shape in shapes) {
            val key = ProjectionKey(shape, epoch, parentCtm = null, viewport = null, rootViewBox = null)
            cache.getOrComputeNullable(key, WalkIssues(NoopIssueSink)) { null }
        }
    }
    assertEquals(2 * lookups, cache.misses, "the edit must miss for every shape")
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
): SvgDocument = svgDocOf(Build.defs(persistentListOf(*definitions)), user, viewBox = Rect(0f, 0f, 100f, 100f))

private fun SvgDocument.movePart(): SvgDocument = set(PART_ID, SvgRect.X, 5f)

private fun SvgDocument.redefine(definition: SvgNode): SvgDocument = replace(node(DEF_ID).nodeId, definition)

private fun box(
    x: Float = 0f,
    id: String? = null,
): SvgNode = Build.rect(x, 0f, 20f, 20f, id = id)

private fun part(
    x: Float = 0f,
    y: Float = 0f,
    width: Float = 20f,
    height: Float = 20f,
): SvgNode = Build.rect(x, y, width, height, id = PART_ID)

private fun clipOf(child: SvgNode): SvgNode = Build.clipPath(persistentListOf(child), id = DEF_ID)

private fun maskOf(child: SvgNode): SvgNode = Build.mask(persistentListOf(child), id = DEF_ID)

private fun patternOf(
    tile: SvgNode,
    id: String = DEF_ID,
): SvgNode =
    Build.pattern(
        id = id,
        tile = persistentListOf(tile),
        width = Length(0.5f, LengthUnit.USER),
        height = Length(0.5f, LengthUnit.USER),
    )

private fun stops(first: Color): ImmutableList<SvgStop> = persistentListOf(SvgStop(0f, first), SvgStop(1f, Color.Resolved(0f, 1f, 0f, 1f)))

private fun blur(deviation: Float): ImmutableList<FilterPrimitive> =
    persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = deviation))

private fun feImage(target: String): ImmutableList<FilterPrimitive> =
    persistentListOf(FilterPrimitive.Image("#$target", PreserveAspectRatio.DEFAULT, ImageRef.Unresolved("#$target")))

private fun feImageFilter(
    id: String,
    target: String,
): SvgNode = Build.filter(id = id, primitives = feImage(target))

private fun clippedRect(clipId: String = DEF_ID): SvgNode =
    Build.rect(0f, 0f, 100f, 100f, style = Style(clipPath = ClipPathValue.Ref(clipId)))

private fun maskedRect(): SvgNode = Build.rect(0f, 0f, 60f, 60f, style = Style(mask = MaskValue.Ref(DEF_ID)))

private fun filledRect(paintId: String = DEF_ID): SvgNode = Build.rect(0f, 0f, 60f, 60f, style = Style(fill = Paint.Ref(paintId)))

private fun filteredRect(filterId: String = DEF_ID): SvgNode =
    Build.rect(0f, 0f, 60f, 60f, style = Style(filter = FilterValue.Ref(filterId)))

private fun horizontalPath(
    y: Float = 30f,
    id: String? = null,
): SvgPath =
    Build.path(id = id) {
        moveTo(0f, y)
        lineTo(90f, y)
    }

private fun textPathDocument(): SvgDocument = document(horizontalPath(id = DEF_ID), user = Build.text(runs = textPathRuns()))

private fun textPathRuns(
    pathId: String = DEF_ID,
    runs: ImmutableList<SvgTextRun> = literalRuns("Hello"),
): ImmutableList<SvgTextRun> = persistentListOf(SvgTextRun.TextPath(href = pathId, runs = runs))

private fun trefRuns(targetId: String = DEF_ID): ImmutableList<SvgTextRun> = persistentListOf(SvgTextRun.Tref(href = targetId))

private fun literalRuns(content: String): ImmutableList<SvgTextRun> = persistentListOf(SvgTextRun.Text(content))

private fun textNode(content: String): SvgNode = Build.text(runs = literalRuns(content), id = DEF_ID)
