package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.viewportG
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
        val filtered = drawn(Build.rect(20f, 20f, 100f, 50f, style = STROKED.copy(filter = FilterValue.Ref("f"))))

        assertEquals(AROUND, filtered.effect.let(::assertNotNull).region)
        assertEquals(AROUND, filtered.bounds)
    }

    @Test
    fun `a filter on a group counts its lines and not their strokes`() {
        val across = Build.line(0f, 10f, 100f, 10f, style = STROKED)
        val down = Build.line(0f, 10f, 0f, 60f, style = STROKED)

        val filtered = drawn(Build.g(persistentListOf(across, down), style = Style(filter = FilterValue.Ref("f"))))

        assertEquals(Rect(-10f, 5f, 1.2f * 100f, 1.2f * 50f), filtered.effect.let(::assertNotNull).region)
    }

    @Test
    fun `a filter on a group does not count how far the filter of a child spreads`() {
        val child = Build.rect(0f, 0f, 100f, 50f, style = Style(filter = FilterValue.Ref("f")), transform = Affine.translate(20f, 20f))

        val filtered = drawn(Build.g(persistentListOf(child), style = Style(filter = FilterValue.Ref("f"))))

        assertEquals(AROUND, filtered.effect.let(::assertNotNull).region)
    }

    @Test
    fun `a filter region in user space measures the viewport around the element`() {
        val filter =
            Build.filter(
                id = "u",
                primitives = BLUR,
                filterUnits = FilterUnits.USER_SPACE_ON_USE,
                width = Length(50f, LengthUnit.PERCENT),
            )
        val rect = Build.rect(20f, 20f, 100f, 50f, style = Style(filter = FilterValue.Ref("u")))
        val root = Build.svg(viewBox = Rect(0f, 0f, 400f, 300f), children = persistentListOf(filter, rect))

        val tree = assertIs<Container>(VektorPipeline.renderTree(Build.document(root)).single())

        assertEquals(Rect(-40f, -30f, 200f, 360f), assertIs<Container>(tree.children.single()).effect.let(::assertNotNull).region)
    }

    @Test
    fun `an edit of the viewport around the element moves its filter region through the cache`() {
        val filter =
            Build.filter(
                id = "u",
                primitives = BLUR,
                filterUnits = FilterUnits.USER_SPACE_ON_USE,
                width = Length(50f, LengthUnit.PERCENT),
            )
        val rect = Build.rect(20f, 20f, 100f, 50f, style = Style(filter = FilterValue.Ref("u")), id = "r")
        val documents =
            listOf(400f, 80f).map { width ->
                val place = NestedSvgViewport(Size(50f, 40f), Rect(0f, 0f, width, 40f), PreserveAspectRatio.DEFAULT, sizeAuthored = true)
                Build.document(
                    Build.svg(
                        viewBox = Rect(0f, 0f, 400f, 300f),
                        children = persistentListOf(filter, Build.viewportG(persistentListOf(rect), place, id = "nested")),
                    ),
                )
            }

        val projection = projectEdit(ProjectionEdit(documents.first(), documents.last()))

        assertEquals(200f, filterRegion(projection.before).width)
        assertEquals(40f, filterRegion(projection.after).width)
    }

    @Test
    fun `a mask measures the geometry of a stroked shape`() {
        val masked = drawn(Build.rect(20f, 20f, 100f, 50f, style = STROKED.copy(mask = MaskValue.Ref("m"))))

        assertEquals(AROUND, masked.mask.let(::assertNotNull).region)
    }

    @Test
    fun `a clip path in bounding box units measures the geometry of a group`() {
        val child = Build.rect(20f, 20f, 100f, 50f, style = STROKED)

        val clipped = drawn(Build.g(persistentListOf(child), style = Style(clipPath = ClipPathValue.Ref("c"))))

        val shape =
            clipped.clip
                .let(::assertNotNull)
                .children
                .single()
        assertEquals(Rect(20f, 20f, 100f, 50f), shape.ctm.apply(Rect(0f, 0f, 1f, 1f)))
    }

    @Test
    fun `an element that its filter or mask leaves without a region gives a warning`() {
        for (style in listOf(Style(filter = FilterValue.Ref("f")), Style(mask = MaskValue.Ref("m")))) {
            val issues = mutableListOf<SvgIssue>()

            drawn(Build.line(0f, 10f, 100f, 10f, style = style), onIssue = { issue -> issues += issue })

            assertTrue("has no area" in issues.single().message, issues.toString())
        }
    }

    @Test
    fun `a filter without primitives leaves a straight line drawn and gives no warning`() {
        val issues = mutableListOf<SvgIssue>()
        val line = Build.line(0f, 10f, 100f, 10f, style = Style(filter = FilterValue.Ref("empty")))

        val group = drawn(Build.g(persistentListOf(line)), onIssue = { issue -> issues += issue })

        assertIs<PathLike>(group.children.single())
        assertTrue(issues.isEmpty(), issues.toString())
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
                Build.mask(persistentListOf(Build.rect(0f, 0f, 200f, 200f)), id = "m"),
                Build.clipPath(persistentListOf(Build.rect(0f, 0f, 1f, 1f)), id = "c", units = ClipPathUnits.OBJECT_BOUNDING_BOX),
                node,
            )
        val root =
            assertIs<Container>(
                VektorPipeline.renderTree(Build.document(Build.svg(viewBox = null, children = definitions)), onIssue = onIssue).single(),
            )
        return assertIs<Container>(root.children.single())
    }
}

private val BLUR: PersistentList<FilterPrimitive> = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 1f))

/** The default region of a filter or a mask: 10% more on each side of a box of 100 by 50 at 20, 20. */
private val AROUND: Rect = Rect(10f, 15f, 1.2f * 100f, 1.2f * 50f)

private val STROKED: Style = Style(stroke = Paint.Solid(Color.Resolved(0f, 0f, 0f, 1f)), strokeWidth = 10f)

/** The region of the first filter in [tree], a chain of groups. */
private fun filterRegion(tree: List<Renderable>): Rect {
    val group = assertIs<Container>(tree.single())
    return group.effect?.region ?: filterRegion(group.children)
}
