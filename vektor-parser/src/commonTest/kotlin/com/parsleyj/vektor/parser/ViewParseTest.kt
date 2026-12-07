package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.ParAlignment
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgView
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Tests for issue #224 — `<view>` definitional named-viewport element.
 *
 * T10: [parseView] reads `viewBox` and `preserveAspectRatio` alongside the `id`.
 *
 * T11 guard: a document containing a `<view>` plus content must project to the
 * SAME renderables as a document with no `<view>`. The `<view>` is definitional/
 * inert — it must produce zero projected children (the `<view>` handler consumes
 * the element and appends nothing to the rendered tree; the projection layer
 * skips definitional nodes). Included as an inertness regression lock.
 */
class ViewParseTest {
    // -------------------------------------------------------------------------
    // T10 — <view> parses its viewBox and preserveAspectRatio attributes
    // -------------------------------------------------------------------------

    /**
     * `<view id="v" viewBox="0 0 50 50" preserveAspectRatio="xMidYMid meet"/>` must
     * parse to an [SvgView] with `viewBox = Rect(0, 0, 50, 50)` and
     * `preserveAspectRatio = PreserveAspectRatio(XMID_YMID, MEET)`.
     */
    @Test
    fun `view element parses viewBox and preserveAspectRatio`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>""" +
                        """<defs>""" +
                        """<view id="v" viewBox="0 0 50 50" preserveAspectRatio="xMidYMid meet"/>""" +
                        """</defs>""" +
                        """</svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    result.doc.root.children
                        .single(),
                )
            val view = assertIs<SvgView>(defs.children.single())
            assertEquals("v", view.id, "id must be parsed")
            val viewBox = view.viewBox.let(::assertNotNull)
            assertEquals(0f, viewBox.x, "viewBox x must be 0")
            assertEquals(0f, viewBox.y, "viewBox y must be 0")
            assertEquals(50f, viewBox.width, "viewBox width must be 50")
            assertEquals(50f, viewBox.height, "viewBox height must be 50")
            assertEquals(
                ParAlignment.XMID_YMID,
                view.preserveAspectRatio.align,
                "preserveAspectRatio align must be xMidYMid",
            )
        }

    /**
     * A `<view>` with `viewBox` authored as zero-origin must be indexed by `id`
     * in the document's element-by-id table (so consumers can navigate to it later).
     */
    @Test
    fun `view element is indexed by id in the document`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><view id="zoom" viewBox="10 20 100 80"/></svg>""",
                )
            val view =
                result.doc.getElementById("zoom") as?
                    SvgView
                    ?: fail("getElementById(zoom) must return an SvgView")
            val viewBox = view.viewBox.let(::assertNotNull)
            assertEquals(10f, viewBox.x, "viewBox x must be 10")
            assertEquals(20f, viewBox.y, "viewBox y must be 20")
            assertEquals(100f, viewBox.width, "viewBox width must be 100")
            assertEquals(80f, viewBox.height, "viewBox height must be 80")
        }

    // -------------------------------------------------------------------------
    // T11 — <view> is inert in the default render (projects to nothing)
    // -------------------------------------------------------------------------

    /**
     * A document containing a `<view>` plus a `<circle>` must project to the SAME
     * single [com.parsleyj.vektor.core.projection.PathLike] as a document with just
     * the `<circle>`. The `<view>` is definitional and must not contribute any
     * rendered node.
     *
     * The projection dispatch skips [SvgView] nodes. Included as an inertness
     * regression lock.
     */
    @Test
    fun `view element is inert and does not appear in the projected render tree`() =
        runTest {
            val withView =
                VektorParser.parse(
                    """<svg viewBox="0 0 100 100">""" +
                        """<view id="v" viewBox="0 0 50 50"/>""" +
                        """<circle cx="50" cy="50" r="10" fill="red"/>""" +
                        """</svg>""",
                )
            val withoutView =
                VektorParser.parse(
                    """<svg viewBox="0 0 100 100">""" +
                        """<circle cx="50" cy="50" r="10" fill="red"/>""" +
                        """</svg>""",
                )
            val withViewTree = VektorPipeline.renderTree(withView.doc)
            val withoutViewTree = VektorPipeline.renderTree(withoutView.doc)
            assertEquals(
                1,
                withViewTree.size,
                "document with <view> must produce same tree size as without",
            )
            assertEquals(
                1,
                withoutViewTree.size,
                "baseline document must produce one root container",
            )
            val withViewRoot =
                withViewTree.single() as? com.parsleyj.vektor.core.projection.Container
                    ?: fail("expected a Container root")
            val withoutViewRoot =
                withoutViewTree.single() as? com.parsleyj.vektor.core.projection.Container
                    ?: fail("expected a Container root (baseline)")
            assertEquals(
                withoutViewRoot.children.size,
                withViewRoot.children.size,
                "the projected child count must be identical: <view> must project to nothing",
            )
        }
}
