package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

/**
 * Cascade tests for `marker-start` / `marker-mid` / `marker-end`.
 *
 * The cascade wire is already in [CascadeStyle.resolveStyle]:
 *
 * ```
 * markerStart = own.markerStart ?: inherited.markerStart,
 * markerMid   = own.markerMid   ?: inherited.markerMid,
 * markerEnd   = own.markerEnd   ?: inherited.markerEnd,
 * ```
 *
 * Both C1 and C2 serve as regression guards confirming the inheritance path
 * is not accidentally removed. The parser tests in `MarkerStyleParseTest`
 * exercise the full end-to-end stack.
 *
 * The `marker-*` fields are NOT seeded in [Style.INITIAL] (they propagate
 * as `null` until a node explicitly sets them), consistent with the
 * `paintOrder`/`textDecoration` precedent.
 */
class MarkerStyleCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // C1 — marker-start on a <g> parent is inherited by an unsetting child
    // Cascade wire `own ?: inherited`. Regression guard.
    // =========================================================================

    @Test
    fun `marker-start on parent g is inherited by child rect that does not set it`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(markerStart = "arrow")) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style())
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val grp =
            assertIs<SvgG>(
                value = out.root.children.single(),
                message = "root child must be the <g>",
            )
        val child =
            assertIs<SvgRect>(
                value = grp.children.single(),
                message = "g child must be the rect",
            )
        assertEquals(
            expected = "arrow",
            actual = child.style.markerStart,
            message = "marker-start set on parent <g> must be inherited by child rect; got ${child.style.markerStart}",
        )
        assertNull(
            actual = child.style.markerMid,
            message = "markerMid must stay null (parent and child both unset); got ${child.style.markerMid}",
        )
        assertNull(
            actual = child.style.markerEnd,
            message = "markerEnd must stay null (parent and child both unset); got ${child.style.markerEnd}",
        )
    }

    // =========================================================================
    // C2 — child's own marker-start overrides the inherited value
    // Own value wins via `own ?: inherited`. Regression guard.
    // =========================================================================

    @Test
    fun `child explicit marker-start overrides the value inherited from parent`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(markerStart = "parentArrow")) {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 10f,
                            height = 10f,
                            style = Style(markerStart = "childArrow"),
                        )
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val grp =
            assertIs<SvgG>(
                value = out.root.children.single(),
                message = "root child must be the <g>",
            )
        val child =
            assertIs<SvgRect>(
                value = grp.children.single(),
                message = "g child must be the rect",
            )
        assertEquals(
            expected = "childArrow",
            actual = child.style.markerStart,
            message =
                "child's own markerStart='childArrow' must override inherited 'parentArrow'; " +
                    "got ${child.style.markerStart}",
        )
    }
}
