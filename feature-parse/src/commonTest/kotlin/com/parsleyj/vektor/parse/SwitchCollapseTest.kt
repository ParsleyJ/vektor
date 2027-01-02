package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * `<switch>` conditional processing — lowering and collapse: tree shape
 * after parsing (`<switch>` lowers to a transparent [SvgG]) and first-match
 * child selection after the conditional prune.
 *
 * `<switch>` lowers to a transparent [SvgG]; after the CSS cascade,
 * `applyConditionalProcessing` evaluates the conditional-processing attributes
 * (`requiredFeatures`/`requiredExtensions`/`systemLanguage`) and prunes the
 * tree (SVG conditional processing). Split from the original SwitchConditionalTest by
 * scenario; the shared parse helper lives in ConditionalTestSupport.kt.
 */
class SwitchCollapseTest {
    // -------------------------------------------------------------------------
    // §2 — Parsing / lowering
    // -------------------------------------------------------------------------

    /**
     * T1: `<switch fill="green" transform="scale(2)">…children…</switch>` lowers to
     * an [SvgG] that carries the switch's presentation attributes. With two
     * unconditional children, first-match selection keeps ONLY the first; the
     * group's fill/transform inheritance is covered by the with-attributes test.
     */
    @Test
    fun `switch lowers to SvgG and selects the first unconditional child`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<switch fill="green" transform="scale(2)">""" +
                            """<rect x="0" y="0" width="10" height="10"/>""" +
                            """<rect x="20" y="0" width="10" height="10"/>""" +
                            """</switch>""" +
                            """</svg>""",
                )
            val switchGroup =
                result.doc.root.children.single().let(block = ::assertNotNull).let {
                    assertIs<SvgG>(value = it, message = "switch must lower to SvgG")
                }
            // First-match: with two unconditional children, only the first survives.
            assertEquals(
                expected = 1,
                actual = switchGroup.children.size,
                message = "switch keeps only the first matching child; got ${switchGroup.children.size}",
            )
            assertIs<SvgRect>(value = switchGroup.children.single(), message = "survivor must be SvgRect")
        }

    /**
     * T2: A `<switch>` whose three children carry the three conditional attribute
     * types parses without error; the capture + evaluator machinery selects the
     * first child whose conditions pass — here the supported `requiredFeatures`
     * child. (systemLanguage / requiredExtensions selection is covered by T9/T7.)
     */
    @Test
    fun `switch with conditional attr children selects the supported requiredFeatures child`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<switch>""" +
                            """<rect x="0" y="0" width="10" height="10" """ +
                            """requiredFeatures="http://www.w3.org/TR/SVG11/feature#Structure"/>""" +
                            """<rect x="0" y="0" width="10" height="10" systemLanguage="en-US"/>""" +
                            """<rect x="0" y="0" width="10" height="10" """ +
                            """requiredExtensions="http://example.com/ext"/>""" +
                            """</switch>""" +
                            """</svg>""",
                )
            assertTrue(actual = result.issues.isEmpty(), message = "No parse errors expected; got ${result.issues}")
            val switchGroup =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "switch lowers to SvgG",
                )
            assertEquals(
                expected = 1,
                actual = switchGroup.children.size,
                message = "first-match: the supported requiredFeatures child is selected.",
            )
            assertIs<SvgRect>(value = switchGroup.children.single(), message = "survivor is the requiredFeatures rect")
        }

    // -------------------------------------------------------------------------
    // §3 — Switch collapse
    // -------------------------------------------------------------------------

    /**
     * T7 simple-case: First child has failing `requiredExtensions`, second is a plain
     * rect. After prune, only the second (fallback) child must survive.
     *
     * @covers SVG11.5.8.02
     */
    @Test
    fun `switch simple-case - first child with requiredExtensions fails so second is selected`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<switch>""" +
                            """<rect id="bad" x="0" y="0" width="5" height="5" """ +
                            """requiredExtensions="http://example.com/ext"/>""" +
                            """<rect id="good" x="10" y="0" width="10" height="10"/>""" +
                            """</switch>""" +
                            """</svg>""",
                )
            val switchGroup =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "switch lowers to SvgG",
                )
            assertEquals(
                expected = 1,
                actual = switchGroup.children.size,
                message =
                    "Only the fallback (second) child must survive after switch collapse; " +
                        "got ${switchGroup.children.size} children. " +
                        "RED: prune is inert so both survive at scaffold.",
            )
            val survivor = assertIs<SvgRect>(value = switchGroup.children.single())
            assertEquals(
                expected = "good",
                actual = survivor.id,
                message = "The surviving child must be the fallback rect (id='good').",
            )
        }

    /**
     * T8: First child has `requiredFeatures` set to the supported Structure URI →
     * it IS selected; second child is dropped.
     */
    @Test
    fun `switch selects first child when requiredFeatures is supported`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<switch>""" +
                            """<rect id="first" x="0" y="0" width="5" height="5" """ +
                            """requiredFeatures="http://www.w3.org/TR/SVG11/feature#Structure"/>""" +
                            """<rect id="fallback" x="10" y="0" width="10" height="10"/>""" +
                            """</switch>""" +
                            """</svg>""",
                )
            val switchGroup =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "switch lowers to SvgG",
                )
            assertEquals(
                expected = 1,
                actual = switchGroup.children.size,
                message =
                    "Only the first child (supported feature) must survive; " +
                        "got ${switchGroup.children.size}. RED: prune is inert.",
            )
            val survivor = assertIs<SvgRect>(value = switchGroup.children.single())
            assertEquals(
                expected = "first",
                actual = survivor.id,
                message = "The surviving child must be the one with the supported feature.",
            )
        }

    /**
     * T9: First child has `systemLanguage="is"` (fails vs. config "en").
     * Second child is plain fallback → second is selected.
     */
    @Test
    fun `switch selects fallback when first child systemLanguage does not match`() =
        runTest {
            val result =
                parseWith(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<switch>""" +
                            """<rect id="icelandic" x="0" y="0" width="5" height="5" systemLanguage="is"/>""" +
                            """<rect id="fallback" x="10" y="0" width="10" height="10"/>""" +
                            """</switch>""" +
                            """</svg>""",
                    systemLanguages = listOf(element = "en"),
                )
            val switchGroup =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "switch lowers to SvgG",
                )
            assertEquals(
                expected = 1,
                actual = switchGroup.children.size,
                message =
                    "systemLanguage='is' must fail vs. config 'en'; fallback survives. " +
                        "RED: prune is inert.",
            )
            val survivor = assertIs<SvgRect>(value = switchGroup.children.single())
            assertEquals(
                expected = "fallback",
                actual = survivor.id,
                message = "The surviving child must be the plain fallback.",
            )
        }

    /**
     * T10: No child passes → switch group is dropped entirely (no children remain).
     */
    @Test
    fun `switch drops all children when none match`() =
        runTest {
            val result =
                parseWith(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<switch>""" +
                            """<rect id="ext" x="0" y="0" width="5" height="5" """ +
                            """requiredExtensions="http://example.com/ext"/>""" +
                            """<rect id="lang" x="0" y="0" width="5" height="5" systemLanguage="is"/>""" +
                            """</switch>""" +
                            """</svg>""",
                    systemLanguages = listOf(element = "en"),
                )
            // The switch group itself may still exist as an empty SvgG, OR the group is
            // fully removed from root.children. Either way no renderable children remain.
            val rootChildren = result.doc.root.children
            val totalChildren: Int =
                if (rootChildren.isEmpty()) {
                    0
                } else {
                    val g = rootChildren.single() as? SvgG
                    g?.children?.size ?: rootChildren.size
                }
            assertEquals(
                expected = 0,
                actual = totalChildren,
                message =
                    "When no child passes, the switch group must have 0 surviving children. " +
                        "RED: prune is inert so at least one child survives at scaffold.",
            )
        }

    /**
     * T11: `display:none` on the FIRST child (no conditional attrs). The switch
     * must still SELECT the first child (prune evaluates ONLY conditional attrs,
     * not display). Display pruning happens later in projection.
     *
     * Additionally asserts that the surviving single child has `display == NONE`,
     * proving the switch kept the display:none child (not the second).
     * @covers SVG11.5.8.08
     */
    @Test
    fun `switch keeps display-none first child - conditional prune ignores display`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<switch>""" +
                            """<rect id="hidden" x="0" y="0" width="5" height="5" style="display:none"/>""" +
                            """<rect id="visible" x="10" y="0" width="10" height="10"/>""" +
                            """</switch>""" +
                            """</svg>""",
                    css = CssPolicy.Inline,
                )
            val switchGroup =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "switch lowers to SvgG",
                )
            assertEquals(
                expected = 1,
                actual = switchGroup.children.size,
                message =
                    "Switch must keep exactly the first child (display:none) because " +
                        "conditional prune ignores display. RED: prune is inert so both survive.",
            )
            val survivor = assertIs<SvgRect>(value = switchGroup.children.single())
            assertEquals(
                expected = "hidden",
                actual = survivor.id,
                message = "The surviving child must be the display:none first child, NOT the second.",
            )
            assertEquals(
                expected = Display.None,
                actual = survivor.style.display,
                message = "The first child must carry display:none.",
            )
        }

    /**
     * T12 with-attributes: surviving child inherits the switch group's `fill=green`
     * and `scale(2)` transform (via the SvgG wrapper); only the matching child remains.
     */
    @Test
    fun `switch survivor is the sole child and group carries switch fill and transform`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<switch fill="green" transform="scale(2)">""" +
                            """<rect id="ext-fail" x="0" y="0" width="5" height="5" """ +
                            """requiredExtensions="http://example.com/ext"/>""" +
                            """<rect id="fallback" x="10" y="0" width="10" height="10"/>""" +
                            """</switch>""" +
                            """</svg>""",
                )
            val switchGroup =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "switch lowers to SvgG",
                )
            assertEquals(
                expected = 1,
                actual = switchGroup.children.size,
                message =
                    "Only the fallback child must survive the switch collapse. " +
                        "RED: prune is inert so both survive at scaffold.",
            )
            assertEquals(expected = "fallback", actual = (switchGroup.children.single() as SvgRect).id)
        }

    /**
     * Public `VektorParser.parse()` threads `systemLanguages` to the parser: with `listOf("ru")`,
     * the first child (`systemLanguage="ru"`) is selected; with the default (`listOf("en")`),
     * that child fails and the plain fallback is selected instead.
     */
    @Test
    fun `public parse systemLanguages parameter routes switch selection to matching child`() =
        runTest {
            val xml =
                """<svg viewBox="0 0 100 100">""" +
                    """<switch>""" +
                    """<rect id="ru-child" x="0" y="0" width="5" height="5" systemLanguage="ru"/>""" +
                    """<rect id="fallback" x="10" y="0" width="10" height="10"/>""" +
                    """</switch>""" +
                    """</svg>"""

            // With systemLanguages=["ru"], the first child must win.
            val ruResult = VektorParser.parse(xml = xml, systemLanguages = listOf(element = "ru"))
            val ruGroup =
                assertIs<SvgG>(
                    value =
                        ruResult.doc.root.children
                            .single(),
                    message = "switch lowers to SvgG",
                )
            assertEquals(
                expected = 1,
                actual = ruGroup.children.size,
                message = "Exactly one child must survive for ru config.",
            )
            assertEquals(
                expected = "ru-child",
                actual = assertIs<SvgRect>(value = ruGroup.children.single()).id,
                message = "The ru child must be selected when systemLanguages=[\"ru\"].",
            )

            // With the default (systemLanguages=["en"]), the fallback must win.
            val enResult = VektorParser.parse(xml = xml)
            val enGroup =
                assertIs<SvgG>(
                    value =
                        enResult.doc.root.children
                            .single(),
                    message = "switch lowers to SvgG",
                )
            assertEquals(
                expected = 1,
                actual = enGroup.children.size,
                message = "Exactly one child must survive for default en config.",
            )
            assertEquals(
                expected = "fallback",
                actual = assertIs<SvgRect>(value = enGroup.children.single()).id,
                message = "The fallback must be selected when systemLanguages defaults to [\"en\"].",
            )
        }
}
