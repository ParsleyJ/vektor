package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.testsupport.IssueRecorder
import com.parsleyj.vektor.testsupport.allNodes
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.subtree
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val BASE_LIMIT = 75_000
private const val MAX_LEVELS = 256
private const val FAN_OUT = 10
private const val SHEET_USES = 775
private const val SHEET_SHAPES = 100

/**
 * A few hundred bytes of `<use>` can ask for more elements, or for a deeper
 * tree, than a device can hold. [InliningExpandUses] stops at a depth and at a
 * number of created elements that grows with the document, says so once, and
 * keeps what it has.
 */
class UseExpansionLimitsTest {
    @Test
    fun `references that multiply stop at the element limit with one error`() {
        val doc = fanOut(levels = 5)
        val issues = IssueRecorder()
        val created = InliningExpandUses()(doc, issues).allNodes().size - doc.allNodes().size
        issues.assertSingleError("${limitOf(doc)}")
        assertTrue(created in BASE_LIMIT / 2..limitOf(doc), "created $created elements")
    }

    @Test
    fun `a large group is counted before it is copied`() {
        val doc =
            svgDoc {
                defs { g(id = "large") { repeat(10_000) { unitRect() } } }
                repeat(10) { use(href = "#large") }
            }
        val issues = IssueRecorder()
        val out = InliningExpandUses()(doc, issues)
        issues.assertSingleError("${limitOf(doc)}")
        assertEquals(9, out.root.children.size - 1, "the tenth copy does not fit")
    }

    @Test
    fun `references that lead nowhere count as well`() {
        val issues = IssueRecorder()
        val doc = fanOut(levels = 6, hasTarget = false)
        InliningExpandUses()(doc, issues)
        issues.assertAny(severity = Severity.Error, messageContains = "${limitOf(doc)}")
        assertTrue(issues.issues.size <= limitOf(doc), "reported ${issues.issues.size} issues")
    }

    @Test
    fun `an icon sheet with thousands of references is expanded whole`() {
        val uses = BASE_LIMIT / 12 + 1
        val doc =
            svgDoc {
                defs { symbol(id = "icon") { repeat(8) { unitRect() } } }
                repeat(uses) { use(href = "#icon", x = it.toFloat(), width = 1f, height = 1f) }
            }
        assertWhole(doc, created = uses * 12)
    }

    @Test
    fun `a plot with one reference per data point is expanded whole`() {
        val doc =
            svgDoc {
                defs { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "mark") }
                repeat(BASE_LIMIT + 1) { use(href = "#mark") }
            }
        assertWhole(doc, created = BASE_LIMIT + 1)
    }

    @Test
    fun `a large group drawn twice is expanded whole`() {
        val roads = BASE_LIMIT / 2
        val doc =
            svgDoc {
                defs { g(id = "roads") { repeat(roads) { unitRect() } } }
                repeat(2) { use(href = "#roads") }
            }
        assertWhole(doc, created = 2 * (roads + 2))
    }

    @Test
    fun `a symbol is charged for a viewport clip only when it has one`() {
        assertWhole(symbolSheet(Style(overflow = Overflow.VISIBLE)), created = SHEET_USES * (SHEET_SHAPES + 2))
        val clipped = symbolSheet(Style())
        val issues = IssueRecorder()
        InliningExpandUses()(clipped, issues)
        issues.assertSingleError("${limitOf(clipped)}")
    }

    @Test
    fun `nested groups that reach deeper through references stop at the depth limit`() {
        val doc =
            svgDoc {
                defs {
                    repeat(3) { step -> g(id = "s$step") { nested(levels = 200) { use(href = "#s${step + 1}") } } }
                    g(id = "s3") { unitRect() }
                }
                use(href = "#s0")
                use(href = "#s1")
                use(href = "#s3", id = "shallow")
            }
        val issues = IssueRecorder()
        val out = InliningExpandUses()(doc, issues)
        issues.assertSingleError("$MAX_LEVELS")
        assertTrue(depth(out.root) <= MAX_LEVELS, "the expanded tree is ${depth(out.root)} levels deep")
        assertIs<SvgG>(out.node("shallow"), "a later reference that fits is expanded")
    }

    @Test
    fun `a long chain of references is left out without overflowing the stack`() {
        val doc =
            svgDoc {
                defs {
                    repeat(5_000) { use(href = "#u${it + 1}", id = "u$it") }
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "u5000")
                }
                use(href = "#u0")
            }
        val issues = IssueRecorder()
        InliningExpandUses()(doc, issues)
        issues.assertCount(2, "each limit is reported once")
        issues.assertAny(severity = Severity.Error, messageContains = "$MAX_LEVELS")
        issues.assertAny(severity = Severity.Error, messageContains = "${limitOf(doc)}")
    }

    @Test
    fun `a document over the limit projects the same each time and whole once it is edited`() {
        // references without a target spend the limit and leave little to project
        val doc =
            svgDoc {
                defs { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "small") }
                use(href = "#small")
                g(id = "bulk") {
                    g(id = "lost") { repeat(1_000) { use(href = "#missing") } }
                    repeat(100) { use(href = "#lost") }
                }
                use(href = "#small")
            }
        val first = IssueRecorder()
        val second = IssueRecorder()
        assertEquals(1, paths(VektorPipeline.renderTree(doc, onIssue = first::report)))
        assertEquals(1, paths(VektorPipeline.renderTree(doc, onIssue = second::report)))
        first.assertAny(severity = Severity.Error, messageContains = "${limitOf(doc)}")
        assertEquals(first.issues, second.issues)

        val afterEdit = IssueRecorder()
        val edited = doc.remove(doc.node("bulk").nodeId)
        assertEquals(2, paths(VektorPipeline.renderTree(edited, onIssue = afterEdit::report)))
        afterEdit.assertNone()
    }
}

/** [levels] groups, each referencing the next one [FAN_OUT] times, over one rectangle or nothing. */
private fun fanOut(
    levels: Int,
    hasTarget: Boolean = true,
): SvgDocument =
    svgDoc {
        defs {
            repeat(levels) { level -> g(id = "u$level") { repeat(FAN_OUT) { use(href = "#u${level + 1}") } } }
            if (hasTarget) {
                rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "u$levels")
            }
        }
        use(href = "#u0")
    }

/** [SHEET_USES] references to a symbol that fit into the limit without a viewport clip each, and not with one. */
private fun symbolSheet(style: Style): SvgDocument =
    svgDoc {
        defs { symbol(id = "icon", style = style) { repeat(SHEET_SHAPES) { unitRect() } } }
        repeat(SHEET_USES) { use(href = "#icon", width = 1f, height = 1f) }
    }

/** The documented limit: a base, four per written reference and two per element of the source. */
private fun limitOf(doc: SvgDocument): Int {
    val nodes = doc.allNodes()
    return BASE_LIMIT + 4 * nodes.filterIsInstance<SvgUse>().size + 2 * nodes.size
}

/** Expands [doc], whose references create [created] elements, more than [BASE_LIMIT], without an issue. */
private fun assertWhole(
    doc: SvgDocument,
    created: Int,
) {
    val issues = IssueRecorder()
    val out = InliningExpandUses()(doc, issues)
    issues.assertNone()
    assertEquals(
        created,
        out.root.children
            .drop(1)
            .sumOf { it.subtree().size },
    )
    assertTrue(created > BASE_LIMIT)
}

private fun IssueRecorder.assertSingleError(messagePart: String) {
    assertCount(1)
    assertAny(severity = Severity.Error, messageContains = messagePart)
}

context(scope: ContainerScope)
private fun unitRect() {
    rect(x = 0f, y = 0f, width = 1f, height = 1f)
}

context(scope: ContainerScope)
private fun nested(
    levels: Int,
    content: context(ContainerScope) () -> Unit,
) {
    if (levels == 0) {
        content()
    } else {
        g { nested(levels - 1, content) }
    }
}

private fun depth(node: SvgNode): Int =
    when (node) {
        is SvgContainer -> 1 + (node.children.maxOfOrNull(::depth) ?: 0)

        is SvgGraphic,
        is SvgUse,
        is SvgGradient,
        is SvgPattern,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> 1
    }

private fun paths(tree: List<Renderable>): Int =
    tree.sumOf { node ->
        when (node) {
            is Container -> paths(node.children)

            is PathLike -> 1

            is TextLike,
            is ImageLike,
            is SlotMarker,
            -> 0
        }
    }
