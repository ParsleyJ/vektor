package com.parsleyj.vektor.parse

import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * Parse-driven projection tests for `overflow` on `<symbol>`.
 *
 * These tests run the full `VektorParser.parse(xml)` → `ProjectAssembly.pipeline().renderTree(doc)` pipeline and
 * inspect whether the symbol viewport clip was synthesized or suppressed,
 * as controlled by the `overflow` attribute.
 *
 * The [InliningExpandUses] gate (ExpandUses.kt ~line 250) is:
 * `if (box != null && target.style.overflow != Overflow.VISIBLE)` → synthesize clip.
 *
 * **Structure after expansion + projection:**
 * `<svg>` → `<symbol>` (definitional, skipped in rendering) + `<use>` →
 * expanded `<g>` wrapper (with or without a synthetic clipPath).
 * After `renderTree()`, `svgRoot.children.single()` is the `Container` for the
 * expanded wrapper. Its `clip` field is non-null when a viewport clipPath was
 * synthesized; null when overflow:visible suppressed it.
 */
class OverflowProjectionTest {
    /**
     * Parse a `<symbol overflow="visible">` and run the full expand + cascade + project
     * pipeline. When the parser correctly maps `"visible"` to [Overflow.VISIBLE], the
     * gate `target.style.overflow != Overflow.VISIBLE` is false → no viewport clip →
     * the projected wrapper Container has `clip == null`.
     *
     * @covers SVG11.14.3.05
     */
    @Test
    fun `symbol parsed with overflow visible attribute suppresses the viewport clip`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<symbol id="s" viewBox="0 0 10 10" overflow="visible">""" +
                            """<circle cx="5" cy="5" r="5"/>""" +
                            """</symbol>""" +
                            """<use href="#s" x="0" y="0" width="20" height="20"/>""" +
                            """</svg>""",
                )
            val tree = ProjectAssembly.pipeline().renderTree(document = result.doc)
            val svgRoot =
                assertIs<Container>(
                    value = tree.single(),
                    message = "SVG root must project to a Container",
                )
            // After projection: symbol is definitional (skipped), so the single child
            // of the svg root is the Container produced by expanding the <use>.
            val useWrapper =
                svgRoot.children.single().let { child ->
                    child as? Container
                        ?: fail(
                            message = "the <use> expansion must project to a Container; got ${child::class.simpleName}",
                        )
                }
            // overflow:visible → gate is false → no clipPath synthesized → clip == null.
            assertNull(
                actual = useWrapper.clip,
                message =
                    "overflow:visible must suppress the symbol viewport clip; " +
                        "expected useWrapper.clip == null; " +
                        "got ${useWrapper.clip}. " +
                        "At scaffold parseSvgOverflow returns null so style.overflow stays null " +
                        "and the gate (null != VISIBLE) fires, synthesizing a clip.",
            )
        }

    /**
     * Parse a `<symbol>` with NO overflow attribute (omitted → null → HIDDEN by default).
     * The viewport clip MUST be synthesized.
     *
     * @covers SVG11.14.3.02
     */
    @Test
    fun `symbol parsed without overflow attribute clips the viewport by default`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<symbol id="s" viewBox="0 0 10 10">""" +
                            """<circle cx="5" cy="5" r="5"/>""" +
                            """</symbol>""" +
                            """<use href="#s" x="0" y="0" width="20" height="20"/>""" +
                            """</svg>""",
                )
            val tree = ProjectAssembly.pipeline().renderTree(document = result.doc)
            val svgRoot =
                assertIs<Container>(
                    value = tree.single(),
                    message = "SVG root must project to a Container",
                )
            val useWrapper =
                svgRoot.children.single().let { child ->
                    child as? Container
                        ?: fail(
                            message = "the <use> expansion must project to a Container; got ${child::class.simpleName}",
                        )
                }
            // null overflow → null != VISIBLE → clip IS synthesized → clip != null.
            assertNotNull(
                actual = useWrapper.clip,
                message =
                    "symbol without overflow must synthesize the viewport clip (SVG UA default=HIDDEN); " +
                        "expected useWrapper.clip != null; got null",
            )
        }
}
