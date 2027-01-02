package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.FilterUnits
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.viewportG
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The box that a filter, a mask and a group's clip path measure: the geometry of the element,
 * without stroke, markers and the effects of its children.
 */
class ObjectBoundingBoxTest {
    /** @covers SVG11.15.5.02, SVG11.15.5.03 */
    @Test
    fun `a filter without a region gets the default one around the geometry of a stroked shape`() {
        val filtered =
            drawn(
                node =
                    Build.rect(
                        x = 20f,
                        y = 20f,
                        width = 100f,
                        height = 50f,
                        style = STROKED.copy(filter = FilterValue.Ref(id = "f")),
                    ),
            )

        assertEquals(expected = AROUND, actual = filtered.effect.let(block = ::assertNotNull).region)
        assertEquals(expected = AROUND, actual = filtered.bounds)
    }

    @Test
    fun `a filter on a group counts its lines and not their strokes`() {
        val across = Build.line(x1 = 0f, y1 = 10f, x2 = 100f, y2 = 10f, style = STROKED)
        val down = Build.line(x1 = 0f, y1 = 10f, x2 = 0f, y2 = 60f, style = STROKED)

        val filtered =
            drawn(
                node =
                    Build.g(
                        children = persistentListOf(across, down),
                        style = Style(filter = FilterValue.Ref(id = "f")),
                    ),
            )

        assertEquals(
            expected = Rect(x = -10f, y = 5f, width = 1.2f * 100f, height = 1.2f * 50f),
            actual = filtered.effect.let(block = ::assertNotNull).region,
        )
    }

    @Test
    fun `a filter on a group does not count how far the filter of a child spreads`() {
        val child =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 100f,
                height = 50f,
                style = Style(filter = FilterValue.Ref(id = "f")),
                transform = Affine.translate(tx = 20f, ty = 20f),
            )

        val filtered =
            drawn(node = Build.g(children = persistentListOf(child), style = Style(filter = FilterValue.Ref(id = "f"))))

        assertEquals(expected = AROUND, actual = filtered.effect.let(block = ::assertNotNull).region)
    }

    @Test
    fun `a filter region in user space measures the viewport around the element`() {
        val filter =
            Build.filter(
                id = "u",
                primitives = BLUR,
                filterUnits = FilterUnits.USER_SPACE_ON_USE,
                width = Length(value = 50f, unit = LengthUnit.PERCENT),
            )
        val rect =
            Build.rect(
                x = 20f,
                y = 20f,
                width = 100f,
                height = 50f,
                style = Style(filter = FilterValue.Ref(id = "u")),
            )
        val root =
            Build.svg(
                viewBox = Rect(x = 0f, y = 0f, width = 400f, height = 300f),
                children = persistentListOf(filter, rect),
            )

        val tree =
            assertIs<Container>(value = VektorPipeline.renderTree(document = Build.document(root = root)).single())

        assertEquals(
            expected = Rect(x = -40f, y = -30f, width = 200f, height = 360f),
            actual = assertIs<Container>(value = tree.children.single()).effect.let(block = ::assertNotNull).region,
        )
    }

    @Test
    fun `an edit of the viewport around the element moves its filter region through the cache`() {
        val filter =
            Build.filter(
                id = "u",
                primitives = BLUR,
                filterUnits = FilterUnits.USER_SPACE_ON_USE,
                width = Length(value = 50f, unit = LengthUnit.PERCENT),
            )
        val rect =
            Build.rect(
                x = 20f,
                y = 20f,
                width = 100f,
                height = 50f,
                style = Style(filter = FilterValue.Ref(id = "u")),
                id = "r",
            )
        val documents =
            listOf(400f, 80f).map { width ->
                val place =
                    NestedSvgViewport(
                        size = Size(width = 50f, height = 40f),
                        viewBox = Rect(x = 0f, y = 0f, width = width, height = 40f),
                        preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                        sizeAuthored = true,
                    )
                Build.document(
                    root =
                        Build.svg(
                            viewBox = Rect(x = 0f, y = 0f, width = 400f, height = 300f),
                            children =
                                persistentListOf(
                                    filter,
                                    Build.viewportG(children = persistentListOf(rect), viewport = place, id = "nested"),
                                ),
                        ),
                )
            }

        val projection = projectEdit(edit = ProjectionEdit(before = documents.first(), after = documents.last()))

        assertEquals(expected = 200f, actual = filterRegion(tree = projection.before).width)
        assertEquals(expected = 40f, actual = filterRegion(tree = projection.after).width)
    }

    @Test
    fun `a mask measures the geometry of a stroked shape`() {
        val masked =
            drawn(
                node =
                    Build.rect(
                        x = 20f,
                        y = 20f,
                        width = 100f,
                        height = 50f,
                        style = STROKED.copy(mask = MaskValue.Ref(id = "m")),
                    ),
            )

        assertEquals(expected = AROUND, actual = masked.mask.let(block = ::assertNotNull).region)
    }

    @Test
    fun `a clip path in bounding box units measures the geometry of a group`() {
        val child = Build.rect(x = 20f, y = 20f, width = 100f, height = 50f, style = STROKED)

        val clipped =
            drawn(
                node =
                    Build.g(
                        children = persistentListOf(child),
                        style = Style(clipPath = ClipPathValue.Ref(id = "c")),
                    ),
            )

        val shape =
            clipped.clip
                .let(block = ::assertNotNull)
                .children
                .single()
        assertEquals(
            expected = Rect(x = 20f, y = 20f, width = 100f, height = 50f),
            actual = shape.ctm.apply(r = Rect(x = 0f, y = 0f, width = 1f, height = 1f)),
        )
    }

    @Test
    fun `an element that its filter or mask leaves without a region gives a warning`() {
        for (style in listOf(Style(filter = FilterValue.Ref(id = "f")), Style(mask = MaskValue.Ref(id = "m")))) {
            val issues = mutableListOf<SvgIssue>()

            drawn(node = Build.line(x1 = 0f, y1 = 10f, x2 = 100f, y2 = 10f, style = style), onIssue = { issue ->
                issues +=
                    issue
            })

            assertTrue(actual = "has no area" in issues.single().message, message = issues.toString())
        }
    }

    @Test
    fun `a filter without primitives leaves a straight line drawn and gives no warning`() {
        val issues = mutableListOf<SvgIssue>()
        val line =
            Build.line(
                x1 = 0f,
                y1 = 10f,
                x2 = 100f,
                y2 = 10f,
                style = Style(filter = FilterValue.Ref(id = "empty")),
            )

        val group = drawn(node = Build.g(children = persistentListOf(line)), onIssue = { issue -> issues += issue })

        assertIs<PathLike>(value = group.children.single())
        assertTrue(actual = issues.isEmpty(), message = issues.toString())
    }

    /** The group that [node] is drawn as, next to a filter "f", a mask "m" and a clip path "c" in their default units. */
    private fun drawn(
        node: SvgNode,
        onIssue: (SvgIssue) -> Unit = {},
    ): Container {
        val definitions =
            persistentListOf(
                Build.filter(id = "f", primitives = BLUR),
                Build.filter(id = "empty", primitives = persistentListOf()),
                Build.mask(
                    children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 200f, height = 200f)),
                    id = "m",
                ),
                Build.clipPath(
                    children = persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)),
                    id = "c",
                    units = ClipPathUnits.OBJECT_BOUNDING_BOX,
                ),
                node,
            )
        val root =
            assertIs<Container>(
                value =
                    VektorPipeline
                        .renderTree(
                            document = Build.document(root = Build.svg(viewBox = null, children = definitions)),
                            onIssue = onIssue,
                        ).single(),
            )
        return assertIs<Container>(value = root.children.single())
    }
}

private val BLUR: PersistentList<FilterPrimitive> = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 1f))

/** The default region of a filter or a mask: 10% more on each side of a box of 100 by 50 at 20, 20. */
private val AROUND: Rect = Rect(x = 10f, y = 15f, width = 1.2f * 100f, height = 1.2f * 50f)

private val STROKED: Style =
    Style(stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)), strokeWidth = 10f)

/** The region of the first filter in [tree], a chain of groups. */
private fun filterRegion(tree: List<Renderable>): Rect {
    val group = assertIs<Container>(value = tree.single())
    return group.effect?.region ?: filterRegion(tree = group.children)
}
