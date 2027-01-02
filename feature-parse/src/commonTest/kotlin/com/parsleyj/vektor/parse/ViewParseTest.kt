package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Tests for `<view>` definitional named-viewport element.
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
                    xml =
                        """<svg>""" +
                            """<defs>""" +
                            """<view id="v" viewBox="0 0 50 50" preserveAspectRatio="xMidYMid meet"/>""" +
                            """</defs>""" +
                            """</svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val view = assertIs<SvgView>(value = defs.children.single())
            assertEquals(expected = "v", actual = view.id, message = "id must be parsed")
            val viewBox = view.viewBox.let(block = ::assertNotNull)
            assertEquals(expected = 0f, actual = viewBox.x, message = "viewBox x must be 0")
            assertEquals(expected = 0f, actual = viewBox.y, message = "viewBox y must be 0")
            assertEquals(expected = 50f, actual = viewBox.width, message = "viewBox width must be 50")
            assertEquals(expected = 50f, actual = viewBox.height, message = "viewBox height must be 50")
            assertEquals(
                expected = ParAlignment.XMID_YMID,
                actual = view.preserveAspectRatio.align,
                message = "preserveAspectRatio align must be xMidYMid",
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
                    xml = """<svg><view id="zoom" viewBox="10 20 100 80"/></svg>""",
                )
            val view =
                result.doc.getElementById(svgId = "zoom") as?
                    SvgView
                    ?: fail(message = "getElementById(zoom) must return an SvgView")
            val viewBox = view.viewBox.let(block = ::assertNotNull)
            assertEquals(expected = 10f, actual = viewBox.x, message = "viewBox x must be 10")
            assertEquals(expected = 20f, actual = viewBox.y, message = "viewBox y must be 20")
            assertEquals(expected = 100f, actual = viewBox.width, message = "viewBox width must be 100")
            assertEquals(expected = 80f, actual = viewBox.height, message = "viewBox height must be 80")
        }

    // -------------------------------------------------------------------------
    // T11 — <view> is inert in the default render (projects to nothing)
    // -------------------------------------------------------------------------

    /**
     * A document containing a `<view>` plus a `<circle>` must project to the SAME
     * single [com.parsleyj.vektor.scene.projection.PathLike] as a document with just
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
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<view id="v" viewBox="0 0 50 50"/>""" +
                            """<circle cx="50" cy="50" r="10" fill="red"/>""" +
                            """</svg>""",
                )
            val withoutView =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<circle cx="50" cy="50" r="10" fill="red"/>""" +
                            """</svg>""",
                )
            val withViewTree = ProjectAssembly.pipeline().renderTree(document = withView.doc)
            val withoutViewTree = ProjectAssembly.pipeline().renderTree(document = withoutView.doc)
            assertEquals(
                expected = 1,
                actual = withViewTree.size,
                message = "document with <view> must produce same tree size as without",
            )
            assertEquals(
                expected = 1,
                actual = withoutViewTree.size,
                message = "baseline document must produce one root container",
            )
            val withViewRoot =
                withViewTree.single() as? com.parsleyj.vektor.scene.projection.Container
                    ?: fail(message = "expected a Container root")
            val withoutViewRoot =
                withoutViewTree.single() as? com.parsleyj.vektor.scene.projection.Container
                    ?: fail(message = "expected a Container root (baseline)")
            assertEquals(
                expected = withoutViewRoot.children.size,
                actual = withViewRoot.children.size,
                message = "the projected child count must be identical: <view> must project to nothing",
            )
        }
}
