package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.nodeAs
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
import com.parsleyj.vektor.viewportG
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

/**
 * viewBox edits, of the root and of a nested `<svg>`, through the projection memo.
 *
 * A `transform-origin` pivot resolves against the nearest viewport, which lives
 * outside the pivoted node's subtree. Editing only its viewBox leaves
 * the child value-equal, so the cache key must carry the viewport itself.
 */
class RootViewBoxEditProjectionTest {
    @Test
    fun `a root viewBox edit re-derives the pivot of an unchanged child`() {
        val pivoted =
            Style(transformOrigin = TransformOrigin(OriginComponent.Percent(0.5f), OriginComponent.Percent(0.5f)))
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                g(id = GROUP_ID) {
                    circle(cx = 20f, cy = 20f, r = 5f, style = pivoted, transform = Affine.scale(2f, 2f), id = EDITED_ID)
                }
            }
        val edit = ProjectionEdit(doc, doc.set(doc.root.nodeId, SvgSvg.ViewBox, Rect(0f, 0f, 200f, 200f)))
        val projection = projectEdit(edit)
        val child = edit.nodeId(EDITED_ID)
        assertNotEquals(projection.before(child), projection.reference(child), "the edit must move the pivot")
        assertEquals(projection.reference(child), projection.after(child), "cached child vs no-memo reference")
        assertEquals(projection.reference, projection.after, "cached re-projection vs no-memo reference")
    }

    @Test
    fun `an edit of only the viewBox of a nested svg re-derives the pivots inside it`() {
        assertFollowsNestedViewBox(definition = null, reference = Style(), changed = EDITED_ID)
    }

    @Test
    fun `an edit of only the viewBox of a nested svg re-derives the pivots of definitions used outside it`() {
        val content = persistentListOf(pivotedRect(id = null))
        assertFollowsNestedViewBox(Build.clipPath(content, id = "clip"), Style(clipPath = ClipPathValue.Ref("clip")), SIBLING_ID)
        assertFollowsNestedViewBox(Build.marker(content, id = "marker"), Style(markerStart = "marker"), SIBLING_ID)
    }

    @Test
    fun `a root viewBox edit re-derives a mask region in percentages`() {
        val full = Length(100f, LengthUnit.PERCENT)
        val doc =
            svgDocOf(
                Build.mask(
                    children = persistentListOf(Build.rect(0f, 0f, 500f, 500f, style = Style(fill = Paint.Solid(TestColors.WHITE)))),
                    id = "m",
                    maskUnits = MaskUnits.USER_SPACE_ON_USE,
                    x = Length(0f, LengthUnit.USER),
                    y = Length(0f, LengthUnit.USER),
                    width = full,
                    height = full,
                ),
                Build.circle(cx = 60f, cy = 60f, r = 5f, style = Style(mask = MaskValue.Ref("m")), id = EDITED_ID),
                viewBox = Rect(0f, 0f, 100f, 100f),
            )
        val projection = projectEdit(ProjectionEdit(doc, doc.set(doc.root.nodeId, SvgSvg.ViewBox, Rect(0f, 0f, 200f, 300f))))
        val masked = assertIs<Container>(projection.after(doc.node(EDITED_ID).nodeId))
        assertEquals(Rect(0f, 0f, 200f, 300f), masked.mask?.region)
        assertEquals(projection.reference, projection.after, "cached re-projection vs no-memo reference")
    }
}

private fun pivotedRect(id: String?): SvgRect =
    Build.rect(
        0f,
        0f,
        5f,
        5f,
        style = Style(transformOrigin = TransformOrigin(OriginComponent.Percent(0.5f), OriginComponent.Percent(0.5f))),
        transform = Affine.scale(2f, 2f),
        id = id,
    )

/**
 * Checks that [changed] is drawn elsewhere after an edit of the viewBox of a nested `<svg>`, which holds a
 * rect with a pivot and [definition]. A line outside it has the style [reference].
 */
private fun assertFollowsNestedViewBox(
    definition: SvgNode?,
    reference: Style,
    changed: String,
) {
    val doc =
        svgDocOf(
            Build.viewportG(
                persistentListOf(Build.g((listOf(pivotedRect(EDITED_ID)) + listOfNotNull(definition)).toPersistentList())),
                NestedSvgViewport(Size(50f, 40f), Rect(0f, 0f, 50f, 40f), PreserveAspectRatio.DEFAULT, sizeAuthored = true),
                id = GROUP_ID,
            ),
            Build.line(0f, 0f, 50f, 50f, style = reference, id = SIBLING_ID),
            viewBox = Rect(0f, 0f, 200f, 200f),
        )
    val nested = doc.nodeAs<SvgG>(GROUP_ID)
    val wider = nested.copy(viewport = nested.viewport?.copy(viewBox = Rect(0f, 0f, 80f, 60f)))
    val edit = ProjectionEdit(doc, doc.replace(nested.nodeId, wider))
    val projection = projectEdit(edit)
    val node = edit.nodeId(changed)
    val expected = projection.reference(node).let(::assertNotNull).matrices()
    assertNotEquals(projection.before(node).let(::assertNotNull).matrices(), expected, "the edit must move the pivot")
    assertEquals(expected, projection.after(node).let(::assertNotNull).matrices(), "cached vs no-memo reference")
}

/**
 * The matrices at and below this renderable and of its clip. The content of a marker gets new ids in every
 * projection, so the renderables themselves cannot be compared.
 */
private fun Renderable.matrices(): List<Affine> =
    when (this) {
        is Container -> {
            listOf(ctm) + children.flatMap { it.matrices() }
        }

        is PathLike -> {
            listOf(ctm) + clip?.children.orEmpty().map { it.ctm }
        }

        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> {
            listOf(ctm)
        }
    }
