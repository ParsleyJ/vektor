package com.parsleyj.vektor.core.style

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Cascade tests for `marker-start` / `marker-mid` / `marker-end` (PAI-9 #185),
 * Increment 2.
 *
 * The cascade wire is already in [CascadeStyle.resolveStyle]:
 *
 * ```
 * markerStart = own.markerStart ?: inherited.markerStart,
 * markerMid   = own.markerMid   ?: inherited.markerMid,
 * markerEnd   = own.markerEnd   ?: inherited.markerEnd,
 * ```
 *
 * Because the wire exists at scaffold time, both C1 and C2 are
 * **GREEN-at-scaffold** — they serve as regression guards confirming the
 * inheritance path is not accidentally removed. The parser tests (RED in
 * `MarkerStyleParseTest`) exercise the full end-to-end stack.
 *
 * The `marker-*` fields are NOT seeded in [Style.INITIAL] (they propagate
 * as `null` until a node explicitly sets them), consistent with the
 * `paintOrder`/`textDecoration` precedent.
 */
class MarkerStyleCascadeTest {
    private val cascade = InheritingCascadeStyle()

    // =========================================================================
    // C1 — marker-start on a <g> parent is inherited by an unsetting child
    // GREEN-AT-SCAFFOLD: cascade wire `own ?: inherited` already in place.
    // Regression guard.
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
        val out = cascade(doc, NoopIssueSink)
        val grp =
            assertIs<SvgG>(
                out.root.children.single(),
                "root child must be the <g>",
            )
        val child =
            assertIs<SvgRect>(
                grp.children.single(),
                "g child must be the rect",
            )
        assertEquals(
            "arrow",
            child.style.markerStart,
            "marker-start set on parent <g> must be inherited by child rect; got ${child.style.markerStart}",
        )
        assertNull(
            child.style.markerMid,
            "markerMid must stay null (parent and child both unset); got ${child.style.markerMid}",
        )
        assertNull(
            child.style.markerEnd,
            "markerEnd must stay null (parent and child both unset); got ${child.style.markerEnd}",
        )
    }

    // =========================================================================
    // C2 — child's own marker-start overrides the inherited value
    // GREEN-AT-SCAFFOLD: own value wins via `own ?: inherited`.
    // Regression guard.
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
        val out = cascade(doc, NoopIssueSink)
        val grp =
            assertIs<SvgG>(
                out.root.children.single(),
                "root child must be the <g>",
            )
        val child =
            assertIs<SvgRect>(
                grp.children.single(),
                "g child must be the rect",
            )
        assertEquals(
            "childArrow",
            child.style.markerStart,
            "child's own markerStart='childArrow' must override inherited 'parentArrow'; " +
                "got ${child.style.markerStart}",
        )
    }
}
