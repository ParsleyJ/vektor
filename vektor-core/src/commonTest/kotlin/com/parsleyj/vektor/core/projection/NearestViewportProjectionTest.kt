package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.MarkerUnits
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.internal.domain.withViewport
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.InsetRadii
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.walk
import com.parsleyj.vektor.testsupport.nodeAs
import com.parsleyj.vektor.document.viewportG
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
                document(children = content, viewBox = Rect(x = 50f, y = 20f, width = 200f, height = 100f)) to
                    Size(width = 200f, height = 100f),
                document(children = content, viewBox = null, size = Size(width = 300f, height = 120f)) to
                    Size(width = 300f, height = 120f),
                document(
                    children = listOf(element = nested(viewBox = Rect(x = 9f, y = 9f, width = 400f, height = 300f))),
                ) to
                    Size(width = 400f, height = 300f),
                document(children = listOf(element = nested(viewBox = null))) to Size(width = 50f, height = 40f),
            )
        for (place in places) {
            assertEquals(
                expected = measuring(size = place.value),
                actual = measured(tree = VektorPipeline.renderTree(document = place.key)),
                message = "${place.value}",
            )
        }
    }

    @Test
    fun `an edit of the nearest viewport projects through the cache like a fresh projection`() {
        val doc = document(children = content)
        val inNested =
            document(children = listOf(element = nested(viewBox = Rect(x = 0f, y = 0f, width = 400f, height = 400f))))
        val outer = inNested.nodeAs<SvgG>(svgId = "nested")
        val wider = outer.viewport?.copy(viewBox = Rect(x = 0f, y = 0f, width = 800f, height = 600f))

        assertEdit(
            before = doc,
            after =
                doc.set(
                    id = doc.root.nodeId,
                    attr = SvgSvg.ViewBox,
                    value = Rect(x = 0f, y = 0f, width = 400f, height = 200f),
                ),
            expected = Size(width = 400f, height = 200f),
        )
        assertEdit(
            before = inNested,
            after = inNested.replace(nodeId = outer.nodeId, new = outer.withViewport(viewport = wider)),
            expected = Size(width = 800f, height = 600f),
        )
    }
}

/** What a projection resolved: the box of the marker, the clip region of the shape and the length of the text. */
private data class Percentages(
    val clips: List<PathData>,
    val textLengths: List<Float>,
)

/** The marker is half of [size], the clip region leaves a quarter on each side, the text is half as wide. */
private fun measuring(size: Size): Percentages {
    val half = Size(width = size.width / 2f, height = size.height / 2f)
    return Percentages(
        clips =
            listOf(
                ShapeGeometry.sharpRectPath(x = 0f, y = 0f, w = half.width, h = half.height),
                ShapeGeometry.sharpRectPath(x = size.width / 4f, y = size.height / 4f, w = half.width, h = half.height),
            ),
        textLengths = listOf(element = half.width),
    )
}

private fun percent(value: Float): Length = Length(value = value, unit = LengthUnit.PERCENT)

private val content: List<SvgNode>
    get() {
        val quarter = percent(value = 25f)
        val inset =
            BasicShape.Inset(
                top = quarter,
                right = quarter,
                bottom = quarter,
                left = quarter,
                radii = InsetRadii.SHARP,
            )
        return listOf(
            Build.marker(
                children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 500f, height = 500f)),
                id = "m",
                markerWidth = percent(value = 50f),
                markerHeight = percent(value = 50f),
                markerUnits = MarkerUnits.USER_SPACE_ON_USE,
            ),
            Build.line(x1 = 5f, y1 = 5f, x2 = 45f, y2 = 5f, style = Style(markerStart = "m")),
            Build.rect(
                x = 0f,
                y = 0f,
                width = 500f,
                height = 500f,
                style = Style(clipPath = ClipPathValue.Shape(shape = inset, referenceBox = GeometryBox.ViewBox)),
            ),
            Build.text(runs = persistentListOf(SvgTextRun.Text(content = "ab")), textLength = percent(value = 50f)),
        )
    }

private fun nested(viewBox: Rect?): SvgNode =
    Build.viewportG(
        children = persistentListOf(Build.g(children = persistentListOf(*content.toTypedArray()))),
        viewport =
            NestedSvgViewport(
                size = Size(width = 50f, height = 40f),
                viewBox = viewBox,
                preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                sizeAuthored = true,
            ),
        id = "nested",
    )

private fun document(
    children: List<SvgNode>,
    viewBox: Rect? = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
    size: Size? = null,
): SvgDocument =
    Build.document(
        root =
            Build.svg(
                viewBox = viewBox,
                children = persistentListOf(*children.toTypedArray()),
                width = size?.let { Length(value = it.width, unit = LengthUnit.USER) },
                height = size?.let { Length(value = it.height, unit = LengthUnit.USER) },
            ),
    )

private fun measured(tree: List<Renderable>): Percentages {
    val clips = mutableListOf<ClipDefinition>()
    val lengths = mutableListOf<Float>()
    tree.walk(parentCtm = Affine.identity()) { node, _ ->
        when (node) {
            is Container -> {
                clips += listOfNotNull(element = node.clip)
            }

            is PathLike -> {
                clips += listOfNotNull(element = node.clip)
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
    val viewportClip = ShapeGeometry.sharpRectPath(x = 0f, y = 0f, w = 50f, h = 40f)
    return Percentages(
        clips = clips.map { it.children.single().path }.filter { it != viewportClip },
        textLengths = lengths,
    )
}

/** [after] measures [expected], through the cache of [before] as well as without a cache. */
private fun assertEdit(
    before: SvgDocument,
    after: SvgDocument,
    expected: Size,
) {
    val projection = projectEdit(edit = ProjectionEdit(before = before, after = after))

    assertNotEquals(
        illegal = measured(tree = projection.before),
        actual = measured(tree = projection.reference),
        message = "the edit must change what is measured",
    )
    assertEquals(
        expected = measuring(size = expected),
        actual = measured(tree = projection.reference),
        message = "without a cache",
    )
    assertEquals(
        expected = measuring(size = expected),
        actual = measured(tree = projection.after),
        message = "through the cache",
    )
}
