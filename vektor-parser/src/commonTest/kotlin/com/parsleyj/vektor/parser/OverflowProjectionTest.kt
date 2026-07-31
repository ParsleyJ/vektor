package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

/**
 * Parse-driven projection tests for `overflow` on `<symbol>` (PAI-8 #183).
 *
 * These tests run the full `parse(xml)` → `doc.renderTree()` pipeline and
 * inspect whether the symbol viewport clip was synthesized or suppressed,
 * as controlled by the `overflow` attribute.
 *
 * The [InliningExpandUses] gate (ExpandUses.kt ~line 250) is:
 * `if (box != null && target.style.overflow != Overflow.VISIBLE)` → synthesize clip.
 *
 * When [parseSvgOverflow] is a stub returning `null`, a `<symbol overflow="visible">`
 * arrives at the gate with `style.overflow == null` → `null != VISIBLE` is true →
 * the clip IS synthesized. The "no-clip" assertion therefore FAILS for the right reason.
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
     * **RED at scaffold:** [parseSvgOverflow] returns null → `style.overflow == null`
     * → `null != VISIBLE` → clip IS synthesized → `useWrapper.clip != null` →
     * the `assertNull` fails for the right reason.
     * @covers SVG11.14.3.05
     */
    @Test
    fun `symbol parsed with overflow visible attribute suppresses the viewport clip`() =
        runTest {
            val result =
                parse(
                    """<svg viewBox="0 0 100 100">""" +
                        """<symbol id="s" viewBox="0 0 10 10" overflow="visible">""" +
                        """<circle cx="5" cy="5" r="5"/>""" +
                        """</symbol>""" +
                        """<use href="#s" x="0" y="0" width="20" height="20"/>""" +
                        """</svg>""",
                )
            val tree = result.doc.renderTree()
            val svgRoot =
                assertIs<Container>(
                    tree.single(),
                    "SVG root must project to a Container",
                )
            // After projection: symbol is definitional (skipped), so the single child
            // of the svg root is the Container produced by expanding the <use>.
            val useWrapper =
                svgRoot.children.single().let { child ->
                    child as? Container
                        ?: fail("the <use> expansion must project to a Container; got ${child::class.simpleName}")
                }
            // overflow:visible → gate is false → no clipPath synthesized → clip == null.
            // At scaffold (parseSvgOverflow returns null): clip IS synthesized → clip != null → FAILS.
            assertNull(
                useWrapper.clip,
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
     * GREEN-AT-SCAFFOLD: null != VISIBLE → clip IS synthesized → `useWrapper.clip != null`.
     * Regression guard — must stay GREEN after implementation.
     * @covers SVG11.14.3.02
     */
    @Test
    fun `symbol parsed without overflow attribute clips the viewport by default`() =
        runTest {
            val result =
                parse(
                    """<svg viewBox="0 0 100 100">""" +
                        """<symbol id="s" viewBox="0 0 10 10">""" +
                        """<circle cx="5" cy="5" r="5"/>""" +
                        """</symbol>""" +
                        """<use href="#s" x="0" y="0" width="20" height="20"/>""" +
                        """</svg>""",
                )
            val tree = result.doc.renderTree()
            val svgRoot =
                assertIs<Container>(
                    tree.single(),
                    "SVG root must project to a Container",
                )
            val useWrapper =
                svgRoot.children.single().let { child ->
                    child as? Container
                        ?: fail("the <use> expansion must project to a Container; got ${child::class.simpleName}")
                }
            // null overflow → null != VISIBLE → clip IS synthesized → clip != null.
            // GREEN-AT-SCAFFOLD: regression guard.
            assertNotNull(
                useWrapper.clip,
                "symbol without overflow must synthesize the viewport clip (SVG UA default=HIDDEN); " +
                    "expected useWrapper.clip != null; got null",
            )
        }
}
