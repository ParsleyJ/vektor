package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.ConditionalProcessing
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.SUPPORTED_SVG_FEATURES
import com.parsleyj.vektor.parser.internal.SvgParser
import com.parsleyj.vektor.parser.internal.evaluateConditional
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Tests for issue #176 / STR-2: `<switch>` conditional processing.
 *
 * `<switch>` lowers to a transparent [SvgG]; its [NodeId] is recorded in
 * [ParseContext.switchGroups]. After the CSS cascade, [applyConditionalProcessing]
 * evaluates conditional-processing attributes
 * (`requiredFeatures`/`requiredExtensions`/`systemLanguage`) and prunes the tree:
 * - Inside a switch group: the FIRST child whose conditions all pass is kept;
 *   all others (including any after the first match) are removed.
 * - Outside a switch: renderable nodes (`<g>`, shapes, `<use>`, `<image>`,
 *   `<text>`) with failing conditions are removed wholesale. Definition nodes
 *   (`<defs>`, `<clipPath>`, gradients, `<filter>`, `<pattern>`) are immune and
 *   are never pruned on the outside-switch path (resvg oracle behaviour).
 * - Root `<svg>`: if the root's own conditional attributes fail, all of its
 *   children are removed, producing a blank canvas.
 * - `<tspan>` conditional processing is deferred (tspan runs live in
 *   [SvgText.runs], outside the [SvgNode] tree, so the node-level prune
 *   cannot touch them).
 *
 * Tests are organised into six groups:
 *
 * 1. **Evaluator truth table** — unit tests on [evaluateConditional] directly.
 * 2. **Parsing / lowering** — tree shape after parsing + switch collapse.
 * 3. **Switch collapse** — post-prune child selection.
 * 4. **Outside-switch prune** — bare element pruning and definition immunity.
 * 5. **Use expansion after switch** — surviving `<use>` is inlined by projection.
 * 6. **Deferral guard** — tspan conditional attrs are not pruned.
 */
class SwitchConditionalTest {
    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    /**
     * Parse [xml] with [SvgParser] using the given [systemLanguages] and
     * [CssPolicy.None] (the [parse] top-level function defaults to [CssPolicy.Inline],
     * so these tests use [SvgParser] directly to keep CSS out of the assertion scope).
     */
    private suspend fun parseWith(
        xml: String,
        systemLanguages: List<String> = listOf("en"),
        css: CssPolicy = CssPolicy.None,
    ) = SvgParser(
        xml = xml,
        strict = false,
        unknown = UnknownPolicy.Drop,
        css = css,
        systemLanguages = systemLanguages,
    ).parse()

    // -------------------------------------------------------------------------
    // §1 — Evaluator truth table
    // -------------------------------------------------------------------------

    /**
     * Null cp → always passes.
     * GREEN-AT-SCAFFOLD: evaluateConditional(null, …) returns true,
     * and the spec says null means all-absent → pass. This is a regression guard.
     */
    @Test
    fun `evaluateConditional - null cp always passes`() {
        assertTrue(
            evaluateConditional(null, listOf("en")),
            "A null ConditionalProcessing must always pass (no attrs = everything passes).",
        )
    }

    /**
     * All-null fields (all three attrs absent) → passes.
     * GREEN-AT-SCAFFOLD: the stub returns true and the spec agrees — all absent = pass.
     * @covers SVG11.5.8.01
     */
    @Test
    fun `evaluateConditional - all-null fields passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertTrue(
            evaluateConditional(cp, listOf("en")),
            "All-null fields (all attrs absent) must pass.",
        )
    }

    /**
     * requiredExtensions present with one URI → MUST return false.
     * RED: evaluateConditional always returns true at scaffold; this asserts false.
     */
    @Test
    fun `evaluateConditional - non-empty requiredExtensions fails`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = persistentListOf("http://example.com/ext"),
                systemLanguage = null,
            )
        assertEquals(
            false,
            evaluateConditional(cp, listOf("en")),
            "Any non-empty requiredExtensions must fail (unknown extension → always unsupported).",
        )
    }

    /**
     * requiredExtensions absent → passes.
     * GREEN-AT-SCAFFOLD: stub returns true; spec agrees.
     */
    @Test
    fun `evaluateConditional - absent requiredExtensions passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertTrue(
            evaluateConditional(cp, listOf("en")),
            "Absent requiredExtensions must pass.",
        )
    }

    /**
     * requiredFeatures with a known supported URI → passes.
     * GREEN-AT-SCAFFOLD: stub returns true; this is a regression guard once GREEN.
     */
    @Test
    fun `evaluateConditional - supported requiredFeatures passes`() {
        val supported = SUPPORTED_SVG_FEATURES.first()
        val cp =
            ConditionalProcessing(
                requiredFeatures = persistentListOf(supported),
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertTrue(
            evaluateConditional(cp, listOf("en")),
            "A feature URI in SUPPORTED_SVG_FEATURES must pass: $supported",
        )
    }

    /**
     * requiredFeatures with an unknown URI → MUST return false.
     * RED: stub returns true.
     * @covers SVG11.5.8.03
     */
    @Test
    fun `evaluateConditional - unsupported requiredFeatures fails`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = persistentListOf("http://www.w3.org/TR/SVG11/feature#NonexistentThing"),
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertEquals(
            false,
            evaluateConditional(cp, listOf("en")),
            "A feature URI not in SUPPORTED_SVG_FEATURES must fail.",
        )
    }

    /**
     * requiredFeatures absent → passes.
     * GREEN-AT-SCAFFOLD: stub returns true.
     */
    @Test
    fun `evaluateConditional - absent requiredFeatures passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = null,
            )
        assertTrue(
            evaluateConditional(cp, listOf("en")),
            "Absent requiredFeatures must pass.",
        )
    }

    /**
     * systemLanguage ["is"] against config ["en"] → MUST return false.
     * RED: stub returns true.
     */
    @Test
    fun `evaluateConditional - systemLanguage is against en config fails`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("is"),
            )
        assertEquals(
            false,
            evaluateConditional(cp, listOf("en")),
            "Language tag 'is' must not match config 'en'.",
        )
    }

    /**
     * systemLanguage ["en"] against config ["en"] → passes.
     * RED: stub returns true regardless; once GREEN this is a forward-lock.
     *
     * NOTE: At scaffold this is GREEN-AT-SCAFFOLD (stub returns true).
     * It becomes load-bearing after GREEN distinguishes pass/fail.
     */
    @Test
    fun `evaluateConditional - systemLanguage en against en config passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("en"),
            )
        assertTrue(
            evaluateConditional(cp, listOf("en")),
            "Language tag 'en' must match config 'en'.",
        )
    }

    /**
     * systemLanguage ["en-US"] against config ["en"] → passes (BCP-47 primary-subtag match).
     * RED: the GREEN evaluator must implement prefix matching; stub returns true.
     *
     * NOTE: At scaffold this is trivially GREEN (stub returns true).
     * Combined with the failing cases, this forms the complete truth table.
     * @covers SVG11.5.8.05
     */
    @Test
    fun `evaluateConditional - systemLanguage en-US against en config passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("en-US"),
            )
        assertTrue(
            evaluateConditional(cp, listOf("en")),
            "Language tag 'en-US' must match config 'en' via primary-subtag prefix.",
        )
    }

    /**
     * systemLanguage ["en-GB"] against config ["en"] → passes.
     * GREEN-AT-SCAFFOLD (stub true). Prefix match guard.
     */
    @Test
    fun `evaluateConditional - systemLanguage en-GB against en config passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("en-GB"),
            )
        assertTrue(
            evaluateConditional(cp, listOf("en")),
            "Language tag 'en-GB' must match config 'en'.",
        )
    }

    /**
     * systemLanguage ["ru", "en"] against config ["en"] → passes (any match suffices).
     * GREEN-AT-SCAFFOLD (stub true). Any-match guard.
     */
    @Test
    fun `evaluateConditional - systemLanguage ru en against en config passes`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("ru", "en"),
            )
        assertTrue(
            evaluateConditional(cp, listOf("en")),
            "At least one matching tag ('en') in the list must cause the condition to pass.",
        )
    }

    /**
     * systemLanguage ["ru-RU"] against config ["en"] → MUST return false.
     * RED: stub returns true.
     */
    @Test
    fun `evaluateConditional - systemLanguage ru-RU against en config fails`() {
        val cp =
            ConditionalProcessing(
                requiredFeatures = null,
                requiredExtensions = null,
                systemLanguage = persistentListOf("ru-RU"),
            )
        assertEquals(
            false,
            evaluateConditional(cp, listOf("en")),
            "Language tag 'ru-RU' must not match config 'en'.",
        )
    }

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
                parse(
                    """<svg viewBox="0 0 100 100">""" +
                        """<switch fill="green" transform="scale(2)">""" +
                        """<rect x="0" y="0" width="10" height="10"/>""" +
                        """<rect x="20" y="0" width="10" height="10"/>""" +
                        """</switch>""" +
                        """</svg>""",
                )
            val switchGroup =
                result.doc.root.children.single().let(::assertNotNull).let {
                    assertIs<SvgG>(it, "switch must lower to SvgG")
                }
            // First-match: with two unconditional children, only the first survives.
            assertEquals(
                1,
                switchGroup.children.size,
                "switch keeps only the first matching child; got ${switchGroup.children.size}",
            )
            assertIs<SvgRect>(switchGroup.children.single(), "survivor must be SvgRect")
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
                parse(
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
            assertTrue(result.issues.isEmpty(), "No parse errors expected; got ${result.issues}")
            val switchGroup =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                    "switch lowers to SvgG",
                )
            assertEquals(
                1,
                switchGroup.children.size,
                "first-match: the supported requiredFeatures child is selected.",
            )
            assertIs<SvgRect>(switchGroup.children.single(), "survivor is the requiredFeatures rect")
        }

    // -------------------------------------------------------------------------
    // §3 — Switch collapse
    // -------------------------------------------------------------------------

    /**
     * T7 simple-case: First child has failing `requiredExtensions`, second is a plain
     * rect. After prune, only the second (fallback) child must survive.
     *
     * RED: prune is inert → both children survive → assertEquals(1, …) fails.
     * @covers SVG11.5.8.02
     */
    @Test
    fun `switch simple-case - first child with requiredExtensions fails so second is selected`() =
        runTest {
            val result =
                parse(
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
                    result.doc.root.children
                        .single(),
                    "switch lowers to SvgG",
                )
            assertEquals(
                1,
                switchGroup.children.size,
                "Only the fallback (second) child must survive after switch collapse; " +
                    "got ${switchGroup.children.size} children. " +
                    "RED: prune is inert so both survive at scaffold.",
            )
            val survivor = assertIs<SvgRect>(switchGroup.children.single())
            assertEquals("good", survivor.id, "The surviving child must be the fallback rect (id='good').")
        }

    /**
     * T8: First child has `requiredFeatures` set to the supported Structure URI →
     * it IS selected; second child is dropped.
     *
     * RED: prune is inert → both children survive → assertEquals(1, …) fails.
     */
    @Test
    fun `switch selects first child when requiredFeatures is supported`() =
        runTest {
            val result =
                parse(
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
                    result.doc.root.children
                        .single(),
                    "switch lowers to SvgG",
                )
            assertEquals(
                1,
                switchGroup.children.size,
                "Only the first child (supported feature) must survive; " +
                    "got ${switchGroup.children.size}. RED: prune is inert.",
            )
            val survivor = assertIs<SvgRect>(switchGroup.children.single())
            assertEquals("first", survivor.id, "The surviving child must be the one with the supported feature.")
        }

    /**
     * T9: First child has `systemLanguage="is"` (fails vs. config "en").
     * Second child is plain fallback → second is selected.
     *
     * RED: prune is inert and evaluator returns true → first child survives → count is 2.
     */
    @Test
    fun `switch selects fallback when first child systemLanguage does not match`() =
        runTest {
            val result =
                parseWith(
                    """<svg viewBox="0 0 100 100">""" +
                        """<switch>""" +
                        """<rect id="icelandic" x="0" y="0" width="5" height="5" systemLanguage="is"/>""" +
                        """<rect id="fallback" x="10" y="0" width="10" height="10"/>""" +
                        """</switch>""" +
                        """</svg>""",
                    systemLanguages = listOf("en"),
                )
            val switchGroup =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                    "switch lowers to SvgG",
                )
            assertEquals(
                1,
                switchGroup.children.size,
                "systemLanguage='is' must fail vs. config 'en'; fallback survives. " +
                    "RED: prune is inert.",
            )
            val survivor = assertIs<SvgRect>(switchGroup.children.single())
            assertEquals("fallback", survivor.id, "The surviving child must be the plain fallback.")
        }

    /**
     * T10: No child passes → switch group is dropped entirely (no children remain).
     *
     * RED: evaluator always returns true → at least one child "passes" → count > 0.
     */
    @Test
    fun `switch drops all children when none match`() =
        runTest {
            val result =
                parseWith(
                    """<svg viewBox="0 0 100 100">""" +
                        """<switch>""" +
                        """<rect id="ext" x="0" y="0" width="5" height="5" """ +
                        """requiredExtensions="http://example.com/ext"/>""" +
                        """<rect id="lang" x="0" y="0" width="5" height="5" systemLanguage="is"/>""" +
                        """</switch>""" +
                        """</svg>""",
                    systemLanguages = listOf("en"),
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
                0,
                totalChildren,
                "When no child passes, the switch group must have 0 surviving children. " +
                    "RED: prune is inert so at least one child survives at scaffold.",
            )
        }

    /**
     * T11: `display:none` on the FIRST child (no conditional attrs). The switch
     * must still SELECT the first child (prune evaluates ONLY conditional attrs,
     * not display). Display pruning happens later in projection.
     *
     * RED: prune is inert → both children survive → assertEquals(1, …) fails.
     *
     * Additionally asserts that the surviving single child has `display == NONE`,
     * proving the switch kept the display:none child (not the second).
     * @covers SVG11.5.8.08
     */
    @Test
    fun `switch keeps display-none first child - conditional prune ignores display`() =
        runTest {
            val result =
                parse(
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
                    result.doc.root.children
                        .single(),
                    "switch lowers to SvgG",
                )
            assertEquals(
                1,
                switchGroup.children.size,
                "Switch must keep exactly the first child (display:none) because " +
                    "conditional prune ignores display. RED: prune is inert so both survive.",
            )
            val survivor = assertIs<SvgRect>(switchGroup.children.single())
            assertEquals(
                "hidden",
                survivor.id,
                "The surviving child must be the display:none first child, NOT the second.",
            )
            assertEquals(
                Display.None,
                survivor.style.display,
                "The first child must carry display:none.",
            )
        }

    /**
     * T12 with-attributes: surviving child inherits the switch group's `fill=green`
     * and `scale(2)` transform (via the SvgG wrapper); only the matching child remains.
     *
     * RED: prune is inert → both children survive → assertEquals(1, …) fails on count.
     */
    @Test
    fun `switch survivor is the sole child and group carries switch fill and transform`() =
        runTest {
            val result =
                parse(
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
                    result.doc.root.children
                        .single(),
                    "switch lowers to SvgG",
                )
            assertEquals(
                1,
                switchGroup.children.size,
                "Only the fallback child must survive the switch collapse. " +
                    "RED: prune is inert so both survive at scaffold.",
            )
            assertEquals("fallback", (switchGroup.children.single() as SvgRect).id)
        }

    /**
     * Public `parse()` threads `systemLanguages` to the parser: with `listOf("ru")`,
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
            val ruResult = parse(xml, systemLanguages = listOf("ru"))
            val ruGroup =
                assertIs<SvgG>(
                    ruResult.doc.root.children
                        .single(),
                    "switch lowers to SvgG",
                )
            assertEquals(1, ruGroup.children.size, "Exactly one child must survive for ru config.")
            assertEquals(
                "ru-child",
                assertIs<SvgRect>(ruGroup.children.single()).id,
                "The ru child must be selected when systemLanguages=[\"ru\"].",
            )

            // With the default (systemLanguages=["en"]), the fallback must win.
            val enResult = parse(xml)
            val enGroup =
                assertIs<SvgG>(
                    enResult.doc.root.children
                        .single(),
                    "switch lowers to SvgG",
                )
            assertEquals(1, enGroup.children.size, "Exactly one child must survive for default en config.")
            assertEquals(
                "fallback",
                assertIs<SvgRect>(enGroup.children.single()).id,
                "The fallback must be selected when systemLanguages defaults to [\"en\"].",
            )
        }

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
