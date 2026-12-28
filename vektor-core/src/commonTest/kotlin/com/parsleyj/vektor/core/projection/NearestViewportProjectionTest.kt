package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.InsetRadii
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.nodeAs
import com.parsleyj.vektor.viewportG
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * The size of a `<marker>`, a `view-box` clip shape and a `textLength` in percentages:
 * they measure the nearest viewport, also when the document has no `viewBox`, and after an edit.
 */
class NearestViewportProjectionTest {
    @Test
    fun `percentages measure the nearest viewport`() {
        val places =
            mapOf(
                document(content, viewBox = Rect(50f, 20f, 200f, 100f)) to Size(200f, 100f),
                document(content, viewBox = null, size = Size(300f, 120f)) to Size(300f, 120f),
                document(listOf(nested(viewBox = Rect(9f, 9f, 400f, 300f)))) to Size(400f, 300f),
                document(listOf(nested(viewBox = null))) to Size(50f, 40f),
            )
        for (place in places) {
            assertEquals(measuring(place.value), measured(VektorPipeline.renderTree(place.key)), "${place.value}")
        }
    }

    @Test
    fun `an edit of the nearest viewport projects through the cache like a fresh projection`() {
        val doc = document(content)
        val inNested = document(listOf(nested(viewBox = Rect(0f, 0f, 400f, 400f))))
        val outer = inNested.nodeAs<SvgG>("nested")
        val wider = outer.viewport?.copy(viewBox = Rect(0f, 0f, 800f, 600f))

        assertEdit(doc, doc.set(doc.root.nodeId, SvgSvg.ViewBox, Rect(0f, 0f, 400f, 200f)), Size(400f, 200f))
        assertEdit(inNested, inNested.replace(outer.nodeId, outer.copy(viewport = wider)), Size(800f, 600f))
    }
}

/** What a projection resolved: the box of the marker, the clip region of the shape and the length of the text. */
private data class Percentages(
    val clips: List<PathData>,
    val textLengths: List<Float>,
)

/** The marker is half of [size], the clip region leaves a quarter on each side, the text is half as wide. */
private fun measuring(size: Size): Percentages {
    val half = Size(size.width / 2f, size.height / 2f)
    return Percentages(
        clips =
            listOf(
                ShapeGeometry.sharpRectPath(0f, 0f, half.width, half.height),
                ShapeGeometry.sharpRectPath(size.width / 4f, size.height / 4f, half.width, half.height),
            ),
        textLengths = listOf(half.width),
    )
}

private fun percent(value: Float): Length = Length(value, LengthUnit.PERCENT)

private val content: List<SvgNode>
    get() {
        val quarter = percent(25f)
        val inset = BasicShape.Inset(quarter, quarter, quarter, quarter, InsetRadii.SHARP)
        return listOf(
            Build.marker(
                persistentListOf(Build.rect(0f, 0f, 500f, 500f)),
                id = "m",
                markerWidth = percent(50f),
                markerHeight = percent(50f),
                markerUnits = MarkerUnits.USER_SPACE_ON_USE,
            ),
            Build.line(5f, 5f, 45f, 5f, style = Style(markerStart = "m")),
            Build.rect(0f, 0f, 500f, 500f, style = Style(clipPath = ClipPathValue.Shape(inset, GeometryBox.ViewBox))),
            Build.text(runs = persistentListOf(SvgTextRun.Text("ab")), textLength = percent(50f)),
        )
    }

private fun nested(viewBox: Rect?): SvgNode =
    Build.viewportG(
        persistentListOf(Build.g(persistentListOf(*content.toTypedArray()))),
        NestedSvgViewport(Size(50f, 40f), viewBox, PreserveAspectRatio.DEFAULT, sizeAuthored = true),
        id = "nested",
    )

private fun document(
    children: List<SvgNode>,
    viewBox: Rect? = Rect(0f, 0f, 200f, 100f),
    size: Size? = null,
): SvgDocument =
    Build.document(
        Build.svg(
            viewBox,
            persistentListOf(*children.toTypedArray()),
            width = size?.let { Length(it.width, LengthUnit.USER) },
            height = size?.let { Length(it.height, LengthUnit.USER) },
        ),
    )

private fun measured(tree: List<Renderable>): Percentages {
    val clips = mutableListOf<ClipDefinition>()
    val lengths = mutableListOf<Float>()
    tree.walk(Affine.identity()) { node, _ ->
        when (node) {
            is Container -> {
                clips += listOfNotNull(node.clip)
            }

            is PathLike -> {
                clips += listOfNotNull(node.clip)
            }

            is TextLike -> {
                lengths += node.lengthGroups.map { it.targetLength }
            }

            is ImageLike,
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    val viewportClip = ShapeGeometry.sharpRectPath(0f, 0f, 50f, 40f)
    return Percentages(clips.map { it.children.single().path }.filter { it != viewportClip }, lengths)
}

/** [after] measures [expected], through the cache of [before] as well as without a cache. */
private fun assertEdit(
    before: SvgDocument,
    after: SvgDocument,
    expected: Size,
) {
    val projection = projectEdit(ProjectionEdit(before, after))

    assertNotEquals(measured(projection.before), measured(projection.reference), "the edit must change what is measured")
    assertEquals(measuring(expected), measured(projection.reference), "without a cache")
    assertEquals(measuring(expected), measured(projection.after), "through the cache")
}
