package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.core.writer.internal.inbound.color
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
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
        val doc = filterAndGradient(around = Style(color = TestColors.RED))
        val projection =
            projectEdit(
                edit =
                    ProjectionEdit(
                        before = doc,
                        after =
                            doc.restyle(svgId = GROUP_ID) {
                                it.copy(color = TestColors.BLUE)
                            },
                    ),
            )
        assertEquals(
            expected = projection.reference,
            actual = projection.after,
            message = "the cache must not keep the old colour",
        )
        assertEquals(expected = listOf(TestColors.RED, TestColors.RED), actual = colorsOf(tree = projection.before))
        assertEquals(expected = listOf(TestColors.BLUE, TestColors.BLUE), actual = colorsOf(tree = projection.after))
    }

    @Test
    fun `an edit of the color of an element changes its filter function`() {
        val doc =
            svgDoc(viewBox = VIEW_BOX) {
                circle(
                    id = EDITED_ID,
                    cx = 5f,
                    cy = 5f,
                    r = 4f,
                    style = Style(color = TestColors.RED, filter = FilterValue.Inline(primitives = FLOOD)),
                )
            }
        val projection =
            projectEdit(
                edit =
                    ProjectionEdit(
                        before = doc,
                        after =
                            doc.restyle(svgId = EDITED_ID) {
                                it.copy(color = TestColors.BLUE)
                            },
                    ),
            )
        assertEquals(
            expected = projection.reference,
            actual = projection.after,
            message = "the cache must not keep the old colour",
        )
        assertEquals(
            expected = TestColors.RED,
            actual = floodOf(filtered = asContainer(node = projection.before.single()).children.single()),
        )
        assertEquals(
            expected = TestColors.BLUE,
            actual = floodOf(filtered = asContainer(node = projection.after.single()).children.single()),
        )
    }

    /** As for gradient stops: the `color` of the element that uses the definition, since nothing settled the inherited one. */
    @Test
    fun `without a cascade the color of the filtered element counts`() {
        val doc = filterAndGradient(around = Style(color = TestColors.RED), user = Style(color = TestColors.GREEN))
        val tree = BasicShapesProjectGeometry()(doc = doc, viewport = null, onIssue = NoopIssueSink)
        assertEquals(expected = listOf(TestColors.GREEN, TestColors.GREEN), actual = colorsOf(tree = tree))
    }

    @Test
    fun `without a cascade a filtered group counts too`() {
        val doc =
            svgDoc(viewBox = VIEW_BOX) {
                g(style = Style(color = TestColors.GREEN, filter = FilterValue.Inline(primitives = FLOOD))) {
                    circle(cx = 5f, cy = 5f, r = 4f)
                }
            }
        val tree = BasicShapesProjectGeometry()(doc = doc, viewport = null, onIssue = NoopIssueSink)
        assertEquals(
            expected = TestColors.GREEN,
            actual = floodOf(filtered = asContainer(node = tree.single()).children.single()),
        )
    }
}

private val VIEW_BOX: Rect = Rect(x = 0f, y = 0f, width = 10f, height = 10f)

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
                stop(offset = 0f, color = Color.CurrentColor)
            }
        }
        circle(cx = 5f, cy = 5f, r = 4f, style = user.copy(filter = FilterValue.Ref(id = "f")))
        circle(cx = 5f, cy = 5f, r = 4f, style = user.copy(fill = Paint.Ref(id = "l")))
    }

/** What [filterAndGradient] draws: the colour of the filtered circle, then that of the one with the gradient. */
private fun colorsOf(tree: List<Renderable>): List<Color.Resolved> {
    val children = asContainer(node = tree.single()).children
    val gradient = assertIs<ResolvedPaint.Solid>(value = asPathLike(node = children.last()).fill)
    return listOf(floodOf(filtered = children[children.lastIndex - 1]), gradient.color)
}

/** The colour of the flood that replaces [filtered]. */
private fun floodOf(filtered: Renderable): Color.Resolved =
    assertIs<RenderEffectSpec.Flood>(value = assertNotNull(actual = asContainer(node = filtered).effect).singleOp).color
