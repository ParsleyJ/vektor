package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.MaskUnits
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.internal.domain.withViewport
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TransformOrigin
import com.parsleyj.vektor.document.viewportG
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.nodeAs
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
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
            Style(
                transformOrigin =
                    TransformOrigin(
                        x = OriginComponent.Percent(fraction = 0.5f),
                        y = OriginComponent.Percent(fraction = 0.5f),
                    ),
            )
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                g(id = GROUP_ID) {
                    circle(
                        cx = 20f,
                        cy = 20f,
                        r = 5f,
                        style = pivoted,
                        transform = Affine.scale(sx = 2f, sy = 2f),
                        id = EDITED_ID,
                    )
                }
            }
        val edit =
            ProjectionEdit(
                before = doc,
                after =
                    doc.set(
                        id = doc.root.nodeId,
                        attr = SvgSvg.ViewBox,
                        value = Rect(x = 0f, y = 0f, width = 200f, height = 200f),
                    ),
            )
        val projection = projectEdit(edit = edit)
        val child = edit.nodeId(svgId = EDITED_ID)
        assertNotEquals(
            illegal = projection.before(nodeId = child),
            actual = projection.reference(nodeId = child),
            message = "the edit must move the pivot",
        )
        assertEquals(
            expected = projection.reference(nodeId = child),
            actual = projection.after(nodeId = child),
            message = "cached child vs no-memo reference",
        )
        assertEquals(
            expected = projection.reference,
            actual = projection.after,
            message = "cached re-projection vs no-memo reference",
        )
    }

    @Test
    fun `an edit of only the viewBox of a nested svg re-derives the pivots inside it`() {
        assertFollowsNestedViewBox(definition = null, reference = Style(), changed = EDITED_ID)
    }

    @Test
    fun `an edit of only the viewBox of a nested svg re-derives the pivots of definitions used outside it`() {
        val content = persistentListOf(pivotedRect(id = null))
        assertFollowsNestedViewBox(
            definition = Build.clipPath(children = content, id = "clip"),
            reference = Style(clipPath = ClipPathValue.Ref(id = "clip")),
            changed = SIBLING_ID,
        )
        assertFollowsNestedViewBox(
            definition = Build.marker(children = content, id = "marker"),
            reference = Style(markerStart = "marker"),
            changed = SIBLING_ID,
        )
    }

    @Test
    fun `a root viewBox edit re-derives a mask region in percentages`() {
        val full = Length(value = 100f, unit = LengthUnit.PERCENT)
        val doc =
            svgDocOf(
                Build.mask(
                    children =
                        persistentListOf(
                            Build.rect(
                                x = 0f,
                                y = 0f,
                                width = 500f,
                                height = 500f,
                                style = Style(fill = Paint.Solid(color = TestColors.WHITE)),
                            ),
                        ),
                    id = "m",
                    maskUnits = MaskUnits.USER_SPACE_ON_USE,
                    x = Length(value = 0f, unit = LengthUnit.USER),
                    y = Length(value = 0f, unit = LengthUnit.USER),
                    width = full,
                    height = full,
                ),
                Build.circle(cx = 60f, cy = 60f, r = 5f, style = Style(mask = MaskValue.Ref(id = "m")), id = EDITED_ID),
                viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
            )
        val projection =
            projectEdit(
                edit =
                    ProjectionEdit(
                        before = doc,
                        after =
                            doc.set(
                                id = doc.root.nodeId,
                                attr = SvgSvg.ViewBox,
                                value = Rect(x = 0f, y = 0f, width = 200f, height = 300f),
                            ),
                    ),
            )
        val masked = assertIs<Container>(value = projection.after(nodeId = doc.node(svgId = EDITED_ID).nodeId))
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 200f, height = 300f), actual = masked.mask?.region)
        assertEquals(
            expected = projection.reference,
            actual = projection.after,
            message = "cached re-projection vs no-memo reference",
        )
    }
}

private fun pivotedRect(id: String?): SvgRect =
    Build.rect(
        x = 0f,
        y = 0f,
        width = 5f,
        height = 5f,
        style =
            Style(
                transformOrigin =
                    TransformOrigin(
                        x = OriginComponent.Percent(fraction = 0.5f),
                        y = OriginComponent.Percent(fraction = 0.5f),
                    ),
            ),
        transform = Affine.scale(sx = 2f, sy = 2f),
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
                children =
                    persistentListOf(
                        Build.g(
                            children =
                                (
                                    listOf(element = pivotedRect(id = EDITED_ID)) +
                                        listOfNotNull(element = definition)
                                ).toPersistentList(),
                        ),
                    ),
                viewport =
                    NestedSvgViewport(
                        size = Size(width = 50f, height = 40f),
                        viewBox = Rect(x = 0f, y = 0f, width = 50f, height = 40f),
                        preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                        sizeAuthored = true,
                    ),
                id = GROUP_ID,
            ),
            Build.line(x1 = 0f, y1 = 0f, x2 = 50f, y2 = 50f, style = reference, id = SIBLING_ID),
            viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f),
        )
    val nested = doc.nodeAs<SvgG>(svgId = GROUP_ID)
    val wider =
        nested.withViewport(
            viewport = nested.viewport?.copy(viewBox = Rect(x = 0f, y = 0f, width = 80f, height = 60f)),
        )
    val edit = ProjectionEdit(before = doc, after = doc.replace(nodeId = nested.nodeId, new = wider))
    val projection = projectEdit(edit = edit)
    val node = edit.nodeId(svgId = changed)
    val expected = projection.reference(nodeId = node).let(block = ::assertNotNull).matrices()
    assertNotEquals(
        illegal = projection.before(nodeId = node).let(block = ::assertNotNull).matrices(),
        actual = expected,
        message = "the edit must move the pivot",
    )
    assertEquals(
        expected = expected,
        actual = projection.after(nodeId = node).let(block = ::assertNotNull).matrices(),
        message = "cached vs no-memo reference",
    )
}

/**
 * The matrices at and below this renderable and of its clip. The content of a marker gets new ids in every
 * projection, so the renderables themselves cannot be compared.
 */
private fun Renderable.matrices(): List<Affine> =
    when (this) {
        is Container -> {
            listOf(element = ctm) + children.flatMap { it.matrices() }
        }

        is PathLike -> {
            listOf(element = ctm) + clip?.children.orEmpty().map { it.ctm }
        }

        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> {
            listOf(element = ctm)
        }
    }
