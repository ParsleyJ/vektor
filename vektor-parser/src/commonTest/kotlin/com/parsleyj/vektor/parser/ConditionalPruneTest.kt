package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * `<switch>` conditional processing — pruning outside `<switch>` and its
 * boundaries: bare renderable elements with failing conditions are removed,
 * definitional nodes are immune, a failing root `<svg>` empties the document,
 * a surviving `<use>` is still expanded by projection, and `<tspan>`
 * conditional processing stays deferred.
 *
 * `<switch>` lowers to a transparent [SvgG]; after the CSS cascade,
 * `applyConditionalProcessing` evaluates the conditional-processing attributes
 * (`requiredFeatures`/`requiredExtensions`/`systemLanguage`) and prunes the
 * tree (issue #176 / STR-2). Split from the original SwitchConditionalTest by
 * scenario; the shared parse helper lives in ConditionalTestSupport.kt.
 */
class ConditionalPruneTest {
    // -------------------------------------------------------------------------
    // §4 — Outside-switch prune
    // -------------------------------------------------------------------------

    /**
     * T13: A bare `<rect systemLanguage="ru-RU">` (config "en") is pruned.
     * A sibling `<rect systemLanguage="en-US">` is kept.
     *
     * RED: prune is inert → both siblings survive → assertEquals(1, …) fails.
     * @covers SVG11.5.8.06
     */
    @Test
    fun `bare element with failing systemLanguage is pruned - passing sibling is kept`() =
        runTest {
            val result =
                parseWith(
                    """<svg viewBox="0 0 100 100">""" +
                        """<rect id="ru" x="0" y="0" width="5" height="5" systemLanguage="ru-RU"/>""" +
                        """<rect id="en" x="10" y="0" width="10" height="10" systemLanguage="en-US"/>""" +
                        """</svg>""",
                    systemLanguages = listOf("en"),
                )
            assertEquals(
                1,
                result.doc.root.children.size,
                "The ru-RU rect must be pruned; only the en-US rect must survive. " +
                    "RED: prune is inert so both survive.",
            )
            val survivor =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                    "The survivor must be an SvgRect",
                )
            assertEquals("en", survivor.id, "The surviving rect must be the en-US one.")
        }

    /**
     * T14: `systemLanguage="ru-RU"` on a `<defs>` child → the defs node is IMMUNE to
     * outside-switch conditional pruning and SURVIVES regardless of the failing language.
     *
     * Oracle (resvg --languages en on-defs.svg): the rect whose `fill="url(#lg1)"` is
     * fully filled by the gradient defined inside the `<defs systemLanguage="ru-RU">` —
     * resvg keeps the defs unconditionally. Only renderable, directly-rendered nodes are
     * subject to outside-switch pruning; definitional nodes (`<defs>`, `<clipPath>`,
     * gradients, etc.) are immune per the resvg-oracle rule.
     */
    @Test
    fun `defs element with failing systemLanguage is immune and survives`() =
        runTest {
            val result =
                parseWith(
                    """<svg viewBox="0 0 100 100">""" +
                        """<defs id="ru-defs" systemLanguage="ru-RU">""" +
                        """<rect id="g1" x="0" y="0" width="5" height="5"/>""" +
                        """</defs>""" +
                        """<rect id="body" x="0" y="0" width="10" height="10"/>""" +
                        """</svg>""",
                    systemLanguages = listOf("en"),
                )
            // The defs node must SURVIVE — it is a definitional/immune node.
            val defsCount =
                result.doc.root.children
                    .count { it is SvgDefs }
            assertEquals(
                1,
                defsCount,
                "The defs element with systemLanguage='ru-RU' must SURVIVE: definitional " +
                    "nodes are immune to outside-switch conditional pruning (resvg oracle).",
            )
            // Both the defs and the body rect must be present.
            assertEquals(
                2,
                result.doc.root.children.size,
                "Both the defs and the body rect must remain; only renderable nodes are pruned.",
            )
        }

    /**
     * T15: Root `<svg systemLanguage="ru-RU">` (config `["en"]`) — the root fails its
     * own conditional attribute, so [applyConditionalProcessing] empties its children list.
     * The rendered result is a blank canvas with no surviving graphic children.
     *
     * Oracle (resvg --languages en on-svg.svg): resvg renders a COMPLETELY EMPTY canvas —
     * the root `<svg>` with `systemLanguage="ru-RU"` is pruned at the root level.
     * VeKTor matches this by emptying the root's children when the root's own conditional
     * attrs fail, rather than exempting the root.
     */
    @Test
    fun `root svg with failing systemLanguage yields empty document`() =
        runTest {
            val result =
                parseWith(
                    """<svg viewBox="0 0 100 100" systemLanguage="ru-RU">""" +
                        """<rect id="child" x="0" y="0" width="10" height="10" fill="green"/>""" +
                        """</svg>""",
                    systemLanguages = listOf("en"),
                )
            assertEquals(
                0,
                result.doc.root.children.size,
                "A root <svg> with failing systemLanguage must yield an empty document " +
                    "(blank canvas, no surviving children) — matching the resvg oracle.",
            )
        }

    // -------------------------------------------------------------------------
    // §5 — Use expansion after switch
    // -------------------------------------------------------------------------

    /**
     * T16: A `<switch>` whose surviving child is `<use href="#x">` — after `renderTree()`
     * the use is expanded (resolved geometry present inside the projected subtree).
     *
     * The parse step asserts the SvgUse node is present inside the switch group; after
     * renderTree() the use must be inlined (no raw SvgUse should be in the projected tree
     * — its expansion products appear as geometry nodes).
     *
     * RED for the prune part: both children survive at scaffold → count != 1.
     * The renderTree smoke (second assertion block) may pass independently of prune.
     */
    @Test
    fun `switch surviving use child is expanded and inlined after renderTree`() =
        runTest {
            val result =
                parse(
                    """<svg viewBox="0 0 100 100">""" +
                        """<defs>""" +
                        """<rect id="x" x="5" y="5" width="20" height="20"/>""" +
                        """</defs>""" +
                        """<switch>""" +
                        """<use href="#x" """ +
                        """requiredExtensions="http://example.com/ext"/>""" +
                        """<use id="good-use" href="#x"/>""" +
                        """</switch>""" +
                        """</svg>""",
                )

            // PARSE phase: the switch group (SvgG) must contain exactly ONE use after prune.
            // The doc root has <defs> + <switch>; we find the switch group by type+children.
            val switchGroup =
                result.doc.root.children
                    .filterIsInstance<SvgG>()
                    .firstOrNull()
                    .let(::assertNotNull)
            assertEquals(
                1,
                switchGroup.children.size,
                "Switch collapse must leave only the plain <use> (no requiredExtensions). " +
                    "RED: prune is inert so both survive at scaffold.",
            )
            val useNode = assertIs<SvgUse>(switchGroup.children.single(), "surviving child must be SvgUse")
            assertEquals("x", useNode.href, "The use must reference '#x'.")

            // PROJECTION phase: renderTree must expand the use.
            val tree = result.doc.renderTree()
            // The SVG root is the first (and normally only) Container in the top-level list.
            val svgRoot =
                tree.filterIsInstance<Container>().firstOrNull().let(::assertNotNull)
            // After switch collapse + use expansion, the svgRoot must have at least one child
            // Container that wraps the inlined rect geometry — NOT a raw SvgUse renderable.
            val switchContainer =
                svgRoot.children.firstOrNull().let { it ->
                    assertNotNull(it, "projected switch group must have at least one child after expansion")
                    assertIs<Container>(it, "the expanded use must project to a Container wrapping the inlined content")
                }
            assertTrue(
                switchContainer.children.isNotEmpty(),
                "The expanded use container must have geometry children.",
            )
        }

    // -------------------------------------------------------------------------
    // §6 — Deferral guard (tspan)
    // -------------------------------------------------------------------------

    /**
     * T17 optional deferral guard: A `<tspan systemLanguage="ru-RU">` is NOT pruned
     * by this feature (text-run conditional processing is deferred). Asserting it
     * SURVIVES makes the deferral explicit.
     *
     * GREEN-AT-SCAFFOLD: tspan runs are NOT SvgNode descendants (they live inside
     * SvgText.runs), so the node-level prune cannot touch them regardless.
     * This is a regression guard for the deferral contract.
     */
    @Test
    fun `tspan with failing systemLanguage is not pruned - text-run conditional is deferred`() =
        runTest {
            val result =
                parseWith(
                    """<svg viewBox="0 0 100 100">""" +
                        """<text x="10" y="20">""" +
                        """<tspan systemLanguage="ru-RU">Russian text</tspan>""" +
                        """<tspan systemLanguage="en">English text</tspan>""" +
                        """</text>""" +
                        """</svg>""",
                    systemLanguages = listOf("en"),
                )
            // The <text> must survive and carry both tspan runs (deferred, not pruned).
            assertEquals(
                1,
                result.doc.root.children.size,
                "The <text> element must survive.",
            )
            val textNode =
                assertIs<com.parsleyj.vektor.core.model.SvgText>(
                    result.doc.root.children
                        .single(),
                    "The single child must be SvgText.",
                )
            // Both runs must be present — tspan conditional processing is deferred.
            assertEquals(
                2,
                textNode.runs.size,
                "Both tspan runs must survive (tspan prune is deferred; this is intentional). " +
                    "GREEN-AT-SCAFFOLD: regression guard for the deferral contract.",
            )
        }
}
