package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Projection tests for `display:none`.
 *
 * `display:none` prunes the element AND its whole subtree from the
 * render tree. The prune fires at the projector (own value only —
 * display is NOT inherited; see [DisplayNoneCascadeTest]).
 *
 * All tests drive [BasicShapesProjectGeometry] directly so the
 * cascade stage's state does not interfere. Styles are set via
 * [Style.copy] with the [Display] field.
 */
class DisplayNoneProjectionTest {
    private val pg = BasicShapesProjectGeometry()

    // ---- leaf shapes --------------------------------------------------------

    @Test
    fun `a shape with display none projects to null`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 10f, cy = 10f, r = 5f, style = Style(display = Display.None))
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertTrue(
            actual = root.children.isEmpty(),
            message =
                "display:none circle must produce no children in the container; " +
                    "got ${root.children.size}",
        )
    }

    // ---- container subtree prune -------------------------------------------

    @Test
    fun `a display none container drops its whole subtree`() {
        // A <g display="none"> with two circles inside must not render any child.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(display = Display.None)) {
                        circle(cx = 0f, cy = 0f, r = 5f)
                        circle(cx = 20f, cy = 0f, r = 5f)
                    }
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertTrue(
            actual = root.children.isEmpty(),
            message = "display:none container must be pruned entirely; got ${root.children.size} children",
        )
    }

    // ---- sibling isolation --------------------------------------------------

    @Test
    fun `a display none sibling does not affect a visible sibling`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 5f, style = Style(display = Display.None))
                    circle(cx = 20f, cy = 0f, r = 5f)
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertEquals(
            expected = 1,
            actual = root.children.size,
            message = "only the visible sibling must project; got ${root.children.size} children",
        )
        assertIs<PathLike>(value = root.children.single())
    }

    // ---- bbox impact --------------------------------------------------------

    @Test
    fun `a display none child is excluded from the container bbox`() {
        // A <g> with a large display=None rect + a small visible circle.
        // The container bounds must equal only the visible circle's AABB.
        // Visible circle: cx=10, cy=10, r=5 → local AABB = Rect(5, 5, 10, 10).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g {
                        // Large rect, display:none — must not contribute to bbox.
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 200f,
                            height = 200f,
                            style = Style(display = Display.None),
                        )
                        // Small visible circle — its AABB is the only contributor.
                        circle(cx = 10f, cy = 10f, r = 5f)
                    }
                }
            }
        val svgRoot = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val groupContainer = assertIs<Container>(value = svgRoot.children.single())
        assertEquals(
            expected = Rect(x = 5f, y = 5f, width = 10f, height = 10f),
            actual = groupContainer.bounds,
            message =
                "container bounds must equal the visible circle's AABB; " +
                    "got ${groupContainer.bounds}",
        )
    }

    // ---- root-level display:none -------------------------------------------

    @Test
    fun `display none on the root projects to an empty renderable list`() {
        // When the <svg> root itself has display=None, the render tree must be empty.
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(display = Display.None)) {
                    circle(cx = 10f, cy = 10f, r = 5f)
                }
            }
        val tree = pg(doc = doc, viewport = null, onIssue = NoopIssueSink)
        assertTrue(
            actual = tree.isEmpty(),
            message = "display:none on the SVG root must produce an empty render tree; got $tree",
        )
    }
}
