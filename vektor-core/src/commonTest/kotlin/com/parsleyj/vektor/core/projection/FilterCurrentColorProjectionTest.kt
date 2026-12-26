package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asPathLike
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/** A `currentColor` in a filter after an edit of `color`, and in a document that no cascade has seen. */
class FilterCurrentColorProjectionTest {
    @Test
    fun `an edit of the color around a filter and a gradient changes both`() {
        val doc = filterAndGradient(Style(color = TestColors.RED))
        val projection = projectEdit(ProjectionEdit(doc, doc.restyle(GROUP_ID) { it.copy(color = TestColors.BLUE) }))
        assertEquals(projection.reference, projection.after, "the cache must not keep the old colour")
        assertEquals(listOf(TestColors.RED, TestColors.RED), colorsOf(projection.before))
        assertEquals(listOf(TestColors.BLUE, TestColors.BLUE), colorsOf(projection.after))
    }

    @Test
    fun `an edit of the color of an element changes its filter function`() {
        val doc =
            svgDoc(viewBox = VIEW_BOX) {
                circle(id = EDITED_ID, cx = 5f, cy = 5f, r = 4f, style = Style(color = TestColors.RED, filter = FilterValue.Inline(FLOOD)))
            }
        val projection = projectEdit(ProjectionEdit(doc, doc.restyle(EDITED_ID) { it.copy(color = TestColors.BLUE) }))
        assertEquals(projection.reference, projection.after, "the cache must not keep the old colour")
        assertEquals(TestColors.RED, floodOf(asContainer(projection.before.single()).children.single()))
        assertEquals(TestColors.BLUE, floodOf(asContainer(projection.after.single()).children.single()))
    }

    /** As for gradient stops: the `color` of the element that uses the definition, since nothing settled the inherited one. */
    @Test
    fun `without a cascade the color of the filtered element counts`() {
        val doc = filterAndGradient(Style(color = TestColors.RED), user = Style(color = TestColors.GREEN))
        val tree = BasicShapesProjectGeometry()(doc, null, NoopIssueSink)
        assertEquals(listOf(TestColors.GREEN, TestColors.GREEN), colorsOf(tree))
    }

    @Test
    fun `without a cascade a filtered group counts too`() {
        val doc =
            svgDoc(viewBox = VIEW_BOX) {
                g(style = Style(color = TestColors.GREEN, filter = FilterValue.Inline(FLOOD))) {
                    circle(cx = 5f, cy = 5f, r = 4f)
                }
            }
        val tree = BasicShapesProjectGeometry()(doc, null, NoopIssueSink)
        assertEquals(TestColors.GREEN, floodOf(asContainer(tree.single()).children.single()))
    }
}

private val VIEW_BOX: Rect = Rect(0f, 0f, 10f, 10f)

private val FLOOD = persistentListOf(FilterPrimitive.Flood(floodColor = Color.CurrentColor, floodOpacity = 1f))

/** A filter and a gradient in a group of the style [around]; after it, a circle of the style [user] for each. */
private fun filterAndGradient(
    around: Style,
    user: Style = Style(),
): SvgDocument =
    svgDoc(viewBox = VIEW_BOX) {
        g(style = around, id = GROUP_ID) {
            filter(id = "f", primitives = FLOOD)
            linearGradient(id = "l") {
                stop(0f, Color.CurrentColor)
            }
        }
        circle(cx = 5f, cy = 5f, r = 4f, style = user.copy(filter = FilterValue.Ref("f")))
        circle(cx = 5f, cy = 5f, r = 4f, style = user.copy(fill = Paint.Ref("l")))
    }

/** What [filterAndGradient] draws: the colour of the filtered circle, then that of the one with the gradient. */
private fun colorsOf(tree: List<Renderable>): List<Color.Resolved> {
    val children = asContainer(tree.single()).children
    val gradient = assertIs<ResolvedPaint.Solid>(asPathLike(children.last()).fill)
    return listOf(floodOf(children[children.lastIndex - 1]), gradient.color)
}

/** The colour of the flood that replaces [filtered]. */
private fun floodOf(filtered: Renderable): Color.Resolved =
    assertIs<RenderEffectSpec.Flood>(assertNotNull(asContainer(filtered).effect).singleOp).color
