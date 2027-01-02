package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Tests for `viewport-fill` / `viewport-fill-opacity` parse wiring.
 *
 * The parse wiring lives in [StyleAttributeReader] (`paintProp` registration for
 * both attributes); these tests are regression locks over it.
 *
 * The render behavior (T9) is covered in [ViewportFillRenderTest] (jvmTest);
 * the parse-side tests here confirm the data reaches the [Style] before projection.
 */
class ViewportFillParseTest {
    // -------------------------------------------------------------------------
    // T8a — viewport-fill presentation attribute parses into Style.viewportFill
    // -------------------------------------------------------------------------

    /**
     * `viewport-fill="blue"` on a `<rect>` must set `style.viewportFill` to
     * `Paint.Solid(Color.Resolved(0,0,1,1))`.
     *
     * Included as a regression lock over the `paintProp("viewport-fill", ...)`
     * registration.
     */
    @Test
    fun `viewport-fill presentation attribute parses onto Style viewportFill`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" viewport-fill="blue"/></svg>""",
                )
            val rect =
                result.doc.root.children
                    .single() as?
                    SvgRect
                    ?: fail(message = "expected SvgRect")
            val fill = assertIs<Paint.Solid>(value = rect.style.viewportFill)
            val color = assertIs<Color.Resolved>(value = fill.color)
            assertEquals(expected = 0f, actual = color.r, message = "viewport-fill=blue: r must be 0")
            assertEquals(expected = 0f, actual = color.g, message = "viewport-fill=blue: g must be 0")
            assertEquals(expected = 1f, actual = color.b, message = "viewport-fill=blue: b must be 1")
        }

    // -------------------------------------------------------------------------
    // T8b — viewport-fill-opacity presentation attribute parses correctly
    // -------------------------------------------------------------------------

    /**
     * `viewport-fill-opacity="0.5"` on a `<rect>` must set `style.viewportFillOpacity = 0.5`.
     *
     * Included as a regression lock over the registration.
     */
    @Test
    fun `viewport-fill-opacity presentation attribute parses onto Style viewportFillOpacity`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" viewport-fill-opacity="0.5"/></svg>""",
                )
            val rect =
                result.doc.root.children
                    .single() as?
                    SvgRect
                    ?: fail(message = "expected SvgRect")
            assertEquals(
                expected = 0.5f,
                actual = rect.style.viewportFillOpacity,
                message = "viewport-fill-opacity=0.5 must parse to 0.5",
            )
        }

    // -------------------------------------------------------------------------
    // T8c — viewport-fill via style="" attribute is also read
    // -------------------------------------------------------------------------

    /**
     * `style="viewport-fill:blue"` must set the same `Style.viewportFill` as the
     * presentation-attribute form.
     *
     * The CSS-style-property path reuses the same registration as the
     * presentation-attribute path. Included as a regression lock.
     */
    @Test
    fun `viewport-fill in style attribute sets viewportFill identically to presentation attr`() =
        runTest {
            val presentationResult =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" viewport-fill="blue"/></svg>""",
                )
            val styleResult =
                VektorParser.parse(
                    xml = """<svg><rect width="10" height="10" style="viewport-fill:blue"/></svg>""",
                )
            val presentationRect =
                presentationResult.doc.root.children
                    .single() as?
                    SvgRect
                    ?: fail(message = "expected SvgRect (presentation)")
            val styleRect =
                styleResult.doc.root.children
                    .single() as?
                    SvgRect
                    ?: fail(message = "expected SvgRect (style)")
            assertEquals(
                expected = presentationRect.style.viewportFill,
                actual = styleRect.style.viewportFill,
                message = "viewport-fill via style= must produce the same Paint as the presentation-attribute form",
            )
        }

    // -------------------------------------------------------------------------
    // T8d — absent viewport-fill stays null (initial = none)
    // -------------------------------------------------------------------------

    /**
     * When `viewport-fill` is not authored, `style.viewportFill` must be `null`
     * (the `none` initial value encoded as null-by-design, per the Style KDoc).
     *
     * Confirms the initial-null contract is upheld.
     */
    @Test
    fun `absent viewport-fill leaves viewportFill null`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect width="10" height="10"/></svg>""")
            val rect =
                result.doc.root.children
                    .single() as?
                    SvgRect
                    ?: fail(message = "expected SvgRect")
            assertNull(
                actual = rect.style.viewportFill,
                message = "unset viewport-fill must leave Style.viewportFill null (initial = none)",
            )
        }

    // -------------------------------------------------------------------------
    // T8e — viewport-fill="currentColor" resolves to the element's color (not black)
    // -------------------------------------------------------------------------

    /**
     * `<svg viewport-fill="currentColor" color="blue">` must project a root
     * [Container] whose [Container.viewportFill] is a [ResolvedPaint.Solid] with
     * blue (r=0, g=0, b=1), not the initial black.
     *
     * The pre-fix cascade passed `viewportFill` through raw without calling
     * [rewriteCurrentColor], so [resolveViewportFill] hit its [Paint.CurrentColor]
     * defensive arm and returned [SvgInitialValues.COLOR] (black).
     */
    @Test
    fun `viewport-fill currentColor resolves to the element color not black`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100" viewport-fill="currentColor" color="blue">""" +
                            """<rect x="10" y="10" width="10" height="10" fill="red"/>""" +
                            """</svg>""",
                )
            val root = extractViewportFillRoot(tree = ProjectAssembly.pipeline().renderTree(document = result.doc))
            val vf =
                when (val v = root.viewportFill) {
                    is ResolvedPaint.Solid -> v

                    null,
                    ResolvedPaint.None,
                    is ResolvedPaint.Linear,
                    is ResolvedPaint.Radial,
                    is ResolvedPaint.Pattern,
                    -> fail(message = "expected ResolvedPaint.Solid for viewport-fill=currentColor(blue), got $v")
                }
            assertEquals(expected = 0f, actual = vf.color.r, message = "viewport-fill currentColor=blue: r must be 0")
            assertEquals(expected = 0f, actual = vf.color.g, message = "viewport-fill currentColor=blue: g must be 0")
            assertEquals(expected = 1f, actual = vf.color.b, message = "viewport-fill currentColor=blue: b must be 1")
        }
}

// ---------------------------------------------------------------------------
// Private helpers (file-level per no-local-fun rule)
// ---------------------------------------------------------------------------

private fun extractViewportFillRoot(tree: List<Renderable>): Container =
    when (val root = tree.single()) {
        is Container -> root

        is PathLike,
        is ImageLike,
        is TextLike,
        is SlotMarker,
        -> fail(message = "expected a Container at the root, got ${root::class.simpleName}")
    }
