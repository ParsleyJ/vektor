package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Projection tests for `visibility:hidden`.
 *
 * Unlike `display:none`, `visibility:hidden` does NOT prune the
 * element from the projected tree. The element still occupies layout,
 * contributes to bounding boxes, and produces a [PathLike] (or
 * [Container] child) — only its [PathLike.visible] flag is `false`,
 * which the renderer uses to suppress paint.
 *
 * Tests 1 and 2 set visibility directly on the own style and drive
 * [BasicShapesProjectGeometry] directly (no cascade needed — own value).
 *
 * Tests 3 and 4 set visibility on a parent `<g>` and must run the
 * [InheritingCascadeStyle] stage first so the inherited value reaches
 * each child before [BasicShapesProjectGeometry] projects it.
 */
class VisibilityProjectionTest {
    private val cascade = InheritingCascadeStyle()
    private val pg = BasicShapesProjectGeometry()

    // ---- leaf shape with own visibility:hidden --------------------------------

    @Test
    fun `a hidden shape still projects to a PathLike`() {
        // visibility:hidden must NOT prune — the element retains its layout slot.
        // The root container must have exactly ONE child (a PathLike), not zero.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 10f, cy = 10f, r = 5f, style = Style(visibility = Visibility.Hidden))
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertEquals(
            expected = 1,
            actual = root.children.size,
            message =
                "visibility:hidden circle must NOT be pruned — container must have 1 child; " +
                    "got ${root.children.size}",
        )
        assertIs<PathLike>(value = root.children.single())
    }

    @Test
    fun `a hidden shape is marked not visible but keeps its bounds`() {
        // visibility:hidden sets PathLike.visible = false (paint suppressed) but
        // the geometry/bounds are retained intact.
        // Circle cx=10, cy=10, r=5 → AABB = Rect(5, 5, 10, 10).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 10f, cy = 10f, r = 5f, style = Style(visibility = Visibility.Hidden))
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val leaf = assertIs<PathLike>(value = root.children.single())
        assertFalse(
            actual = leaf.visible,
            message = "visibility:hidden circle must have PathLike.visible == false; got ${leaf.visible}",
        )
        assertEquals(
            expected = Rect(x = 5f, y = 5f, width = 10f, height = 10f),
            actual = leaf.bounds,
            message = "visibility:hidden circle must retain its geometry bounds; got ${leaf.bounds}",
        )
    }

    // ---- container bbox: hidden child still contributes ----------------------

    @Test
    fun `a hidden child still contributes to the container bbox`() {
        // KEY distinction from display:none: visibility:hidden does NOT remove
        // the element from layout. A large hidden rect MUST contribute its
        // bounds to the parent container's bbox.
        //
        // <g> with:
        //   - large rect x=0, y=0, w=100, h=100, visibility=Hidden (AABB = Rect(0,0,100,100))
        //   - small visible circle cx=10, cy=10, r=5 (AABB = Rect(5,5,10,10))
        // → container bounds must be the UNION = Rect(0, 0, 100, 100)
        //   (compare display:none where the rect is pruned and bounds = circle only)
        //
        // The hidden rect must also appear as a PathLike with visible == false.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 100f,
                            height = 100f,
                            style = Style(visibility = Visibility.Hidden),
                        )
                        circle(cx = 10f, cy = 10f, r = 5f)
                    }
                }
            }
        val cascaded = cascade(doc = doc, onIssue = NoopIssueSink)
        val svgRoot = assertIs<Container>(value = pg(doc = cascaded, viewport = null, onIssue = NoopIssueSink).single())
        val groupContainer = assertIs<Container>(value = svgRoot.children.single())
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
            actual = groupContainer.bounds,
            message =
                "container bounds must be the UNION including the hidden rect " +
                    "(visibility:hidden keeps geometry — contrast display:none which prunes); " +
                    "got ${groupContainer.bounds}",
        )
        // The rect child must still project as PathLike but be marked not visible.
        val rectLeaf =
            groupContainer.children
                .filterIsInstance<PathLike>()
                .first()
        assertFalse(
            actual = rectLeaf.visible,
            message = "the hidden rect must project with PathLike.visible == false; got ${rectLeaf.visible}",
        )
    }

    // ---- inherited visibility with visible override --------------------------

    @Test
    fun `a visible descendant of a hidden group projects visible true`() {
        // <g visibility=Hidden> contains two circles:
        //   - circle A: no own visibility → inherits Hidden → PathLike.visible == false
        //   - circle B: explicit visibility=Visible → overrides → PathLike.visible == true
        //
        // Cascade must run first so the inherited Hidden reaches circle A's style.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(visibility = Visibility.Hidden)) {
                        circle(cx = 0f, cy = 0f, r = 5f)
                        circle(cx = 20f, cy = 0f, r = 5f, style = Style(visibility = Visibility.Visible))
                    }
                }
            }
        val cascaded = cascade(doc = doc, onIssue = NoopIssueSink)
        val svgRoot = assertIs<Container>(value = pg(doc = cascaded, viewport = null, onIssue = NoopIssueSink).single())
        val groupContainer = assertIs<Container>(value = svgRoot.children.single())
        assertEquals(
            expected = 2,
            actual = groupContainer.children.size,
            message =
                "both circles must project (visibility:hidden does not prune); " +
                    "got ${groupContainer.children.size}",
        )
        // Circles project in document order: first = A (inherits Hidden), second = B (explicit Visible).
        val circleA = assertIs<PathLike>(value = groupContainer.children[0])
        val circleB = assertIs<PathLike>(value = groupContainer.children[1])
        assertFalse(
            actual = circleA.visible,
            message =
                "circle A inherits Hidden from the group → PathLike.visible must be false; " +
                    "got ${circleA.visible}",
        )
        assertTrue(
            actual = circleB.visible,
            message = "circle B has explicit Visible → PathLike.visible must be true; got ${circleB.visible}",
        )
    }
}
