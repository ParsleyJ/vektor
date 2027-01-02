package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.model.ConditionalProcessing
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.document.parentOf
import com.parsleyj.vektor.parser.internal.domain.MAX_SINGLE_REMOVALS
import com.parsleyj.vektor.parser.internal.domain.applyConditionalProcessing
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val MANY_FAILING = 8_000
private const val SOME_FAILING = 100
private const val FEW_FAILING = MAX_SINGLE_REMOVALS + 1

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
 * tree (SVG conditional processing). Split from the original SwitchConditionalTest by
 * scenario; the shared parse helper lives in ConditionalTestSupport.kt.
 */
class ConditionalPruneTest {
    /** @covers SVG11.5.8.06 */
    @Test
    fun `thousands of failing siblings leave an empty drawing`() =
        runTest {
            val failing = """<rect width="1" height="1" systemLanguage="xx"/>""".repeat(n = MANY_FAILING)
            val result = parseWith(xml = "<svg>$failing</svg>")
            assertTrue(actual = result.issues.isEmpty())
            assertTrue(
                actual =
                    result.doc.root.children
                        .isEmpty(),
            )
        }

    /**
     * Indexing a document reads the children of the kept group, and so does `move` when it collects the
     * SVG ids in the group it moves: neither may happen more often when more nodes are removed.
     */
    @Test
    fun `the number of failing siblings does not change how often the tree is indexed`() {
        assertEquals(
            expected = readsOfKeptGroup(failing = FEW_FAILING),
            actual = readsOfKeptGroup(failing = SOME_FAILING),
        )
    }

    /** A removed element that a `<use>` references is gone like any other. */
    @Test
    fun `kept elements stay in document order around removed ones`() = assertKeptInOrder(failingInGroup = 1)

    /** More removed elements than [MAX_SINGLE_REMOVALS] take the other way through the pruning. */
    @Test
    fun `kept elements stay in order around many removed ones`() = assertKeptInOrder(failingInGroup = FEW_FAILING)

    // -------------------------------------------------------------------------
    // §4 — Outside-switch prune
    // -------------------------------------------------------------------------

    /**
     * T13: A bare `<rect systemLanguage="ru-RU">` (config "en") is pruned.
     * A sibling `<rect systemLanguage="en-US">` is kept.
     *
     * @covers SVG11.5.8.06
     */
    @Test
    fun `bare element with failing systemLanguage is pruned - passing sibling is kept`() =
        runTest {
            val result =
                parseWith(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<rect id="ru" x="0" y="0" width="5" height="5" systemLanguage="ru-RU"/>""" +
                            """<rect id="en" x="10" y="0" width="10" height="10" systemLanguage="en-US"/>""" +
                            """</svg>""",
                    systemLanguages = listOf(element = "en"),
                )
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message =
                    "The ru-RU rect must be pruned; only the en-US rect must survive. " +
                        "RED: prune is inert so both survive.",
            )
            val survivor =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "The survivor must be an SvgRect",
                )
            assertEquals(expected = "en", actual = survivor.id, message = "The surviving rect must be the en-US one.")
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
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<defs id="ru-defs" systemLanguage="ru-RU">""" +
                            """<rect id="g1" x="0" y="0" width="5" height="5"/>""" +
                            """</defs>""" +
                            """<rect id="body" x="0" y="0" width="10" height="10"/>""" +
                            """</svg>""",
                    systemLanguages = listOf(element = "en"),
                )
            // The defs node must SURVIVE — it is a definitional/immune node.
            val defsCount =
                result.doc.root.children
                    .count { it is SvgDefs }
            assertEquals(
                expected = 1,
                actual = defsCount,
                message =
                    "The defs element with systemLanguage='ru-RU' must SURVIVE: definitional " +
                        "nodes are immune to outside-switch conditional pruning (resvg oracle).",
            )
            // Both the defs and the body rect must be present.
            assertEquals(
                expected = 2,
                actual = result.doc.root.children.size,
                message = "Both the defs and the body rect must remain; only renderable nodes are pruned.",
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
                    xml =
                        """<svg viewBox="0 0 100 100" systemLanguage="ru-RU">""" +
                            """<rect id="child" x="0" y="0" width="10" height="10" fill="green"/>""" +
                            """</svg>""",
                    systemLanguages = listOf(element = "en"),
                )
            assertEquals(
                expected = 0,
                actual = result.doc.root.children.size,
                message =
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
     * The renderTree smoke (second assertion block) exercises expansion
     * independently of the prune assertion.
     */
    @Test
    fun `switch surviving use child is expanded and inlined after renderTree`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml =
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
                    .let(block = ::assertNotNull)
            assertEquals(
                expected = 1,
                actual = switchGroup.children.size,
                message =
                    "Switch collapse must leave only the plain <use> (no requiredExtensions). " +
                        "RED: prune is inert so both survive at scaffold.",
            )
            val useNode =
                assertIs<SvgUse>(value = switchGroup.children.single(), message = "surviving child must be SvgUse")
            assertEquals(expected = "x", actual = useNode.href, message = "The use must reference '#x'.")

            // PROJECTION phase: renderTree must expand the use.
            val tree = VektorPipeline.renderTree(document = result.doc)
            // The SVG root is the first (and normally only) Container in the top-level list.
            val svgRoot =
                tree.filterIsInstance<Container>().firstOrNull().let(block = ::assertNotNull)
            // After switch collapse + use expansion, the svgRoot must have at least one child
            // Container that wraps the inlined rect geometry — NOT a raw SvgUse renderable.
            val switchContainer =
                svgRoot.children.firstOrNull().let { it ->
                    assertNotNull(
                        actual = it,
                        message = "projected switch group must have at least one child after expansion",
                    )
                    assertIs<Container>(
                        value = it,
                        message = "the expanded use must project to a Container wrapping the inlined content",
                    )
                }
            assertTrue(
                actual = switchContainer.children.isNotEmpty(),
                message = "The expanded use container must have geometry children.",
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
     * tspan runs are NOT SvgNode descendants (they live inside SvgText.runs), so
     * the node-level prune cannot touch them regardless.
     * This is a regression guard for the deferral contract.
     */
    @Test
    fun `tspan with failing systemLanguage is not pruned - text-run conditional is deferred`() =
        runTest {
            val result =
                parseWith(
                    xml =
                        """<svg viewBox="0 0 100 100">""" +
                            """<text x="10" y="20">""" +
                            """<tspan systemLanguage="ru-RU">Russian text</tspan>""" +
                            """<tspan systemLanguage="en">English text</tspan>""" +
                            """</text>""" +
                            """</svg>""",
                    systemLanguages = listOf(element = "en"),
                )
            // The <text> must survive and carry both tspan runs (deferred, not pruned).
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "The <text> element must survive.",
            )
            val textNode =
                assertIs<com.parsleyj.vektor.document.model.SvgText>(
                    value =
                        result.doc.root.children
                            .single(),
                    message = "The single child must be SvgText.",
                )
            // Both runs must be present — tspan conditional processing is deferred.
            assertEquals(
                expected = 2,
                actual = textNode.runs.size,
                message =
                    "Both tspan runs must survive (tspan prune is deferred; this is intentional). " +
                        "GREEN-AT-SCAFFOLD: regression guard for the deferral contract.",
            )
        }
}

private fun assertKeptInOrder(failingInGroup: Int) =
    runTest {
        val failing = """<rect systemLanguage="xx"/>""".repeat(n = failingInGroup)
        val doc =
            parseWith(
                xml =
                    """<svg><rect id="a"/><rect id="gone" systemLanguage="xx"/>""" +
                        """<g id="b">$failing<rect id="b1"/><g systemLanguage="xx"><rect/></g>""" +
                        """<g id="b2"><rect id="b21"/><rect systemLanguage="xx"/></g><rect id="b3"/></g>""" +
                        """<rect systemLanguage="xx"/><use id="c" href="#gone"/>""" +
                        """<switch id="d"><rect systemLanguage="xx"/><rect id="d1"/><rect/></switch></svg>""",
            ).doc
        assertEquals(expected = listOf("a", "b", "c", "d"), actual = doc.siblingIdsOf(svgId = "a"))
        assertEquals(expected = listOf("b1", "b2", "b3"), actual = doc.siblingIdsOf(svgId = "b1"))
        assertEquals(expected = listOf(element = "b21"), actual = doc.siblingIdsOf(svgId = "b21"))
        assertEquals(expected = listOf(element = "d1"), actual = doc.siblingIdsOf(svgId = "d1"))
    }

private fun readsOfKeptGroup(failing: Int): Int {
    val probe = CountingChildren()
    val rejected = List(size = failing) { Build.rect(x = 0f, y = 0f, width = 1f, height = 1f) }
    val children = rejected + Build.g(children = probe)
    val conditions =
        ConditionalProcessing(
            requiredFeatures = null,
            requiredExtensions = null,
            systemLanguage = persistentListOf("xx"),
        )
    val result =
        applyConditionalProcessing(
            conditionalAttrs = rejected.associate { it.nodeId to conditions },
            switchGroups = emptySet(),
            systemLanguages = listOf(element = "en"),
            root = Build.svg(viewBox = null, children = children.toPersistentList()),
        )
    assertEquals<List<SvgNode>>(expected = children.drop(n = failing), actual = result.children)
    return probe.reads
}

private class CountingChildren(
    private val children: ImmutableList<SvgNode> =
        persistentListOf(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f)),
) : ImmutableList<SvgNode> by children {
    var reads: Int = 0
        private set

    override fun iterator(): Iterator<SvgNode> {
        reads++
        return children.iterator()
    }
}

/** The ids of all children of the parent of [svgId], itself included. */
private fun SvgDocument.siblingIdsOf(svgId: String): List<String?> {
    val node = getElementById(svgId = svgId).let(block = ::assertNotNull)
    val parent = parentOf(nodeId = node.nodeId).let(block = ::assertNotNull)
    return parent.children.map { it.id }
}
