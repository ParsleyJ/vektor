package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.CreationBudget
import com.parsleyj.vektor.core.IssueSink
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
import com.parsleyj.vektor.core.projection.internal.domain.Expansion
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.style.FilterValue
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
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val DEFAULT_LIMIT = 20_000
private const val MAX_LEVELS = 256
private const val FAN_OUT = 10
private const val LETTERS = 6_600
private const val SHEET_USES = 20
private const val SHEET_SHAPES = 8

/**
 * A few hundred bytes of `<use>` can ask for more elements, or for a deeper
 * tree, than a device can hold. [InliningExpandUses] stops at a depth and at
 * the number of created elements the caller allows, says so once, and keeps what
 * it has.
 */
class UseExpansionLimitsTest {
    @Test
    fun `references that multiply stop at the element limit with one error`() {
        val doc = fanOut(levels = 5)
        val issues = IssueRecorder()
        val created = InliningExpandUses()(doc, issues).allNodes().size - doc.allNodes().size
        issues.assertSingleError(ELEMENT_ERROR)
        assertTrue(created in DEFAULT_LIMIT / 2..DEFAULT_LIMIT, "created $created elements")
    }

    @Test
    fun `a large group is counted before it is copied`() {
        val doc =
            svgDoc {
                defs { g(id = "large") { repeat(2_000) { unitRect() } } }
                repeat(10) { use(href = "#large") }
            }
        val issues = IssueRecorder()
        val out = InliningExpandUses()(doc, issues)
        issues.assertSingleError(ELEMENT_ERROR)
        assertEquals(9, out.root.children.size - 1, "the tenth copy does not fit")
    }

    @Test
    fun `references that lead nowhere count as well`() {
        val issues = IssueRecorder()
        val doc = fanOut(levels = 6, hasTarget = false)
        InliningExpandUses()(doc, issues)
        issues.assertAny(severity = Severity.Error, messageContains = ELEMENT_ERROR)
        assertTrue(issues.issues.size <= DEFAULT_LIMIT, "reported ${issues.issues.size} issues")
    }

    @Test
    fun `a page of 6600 letters that are references is expanded whole`() {
        val doc =
            svgDoc {
                defs { symbol(id = "glyph", style = Style(overflow = Overflow.VISIBLE)) { unitRect() } }
                repeat(LETTERS) { use(href = "#glyph", x = it.toFloat()) }
            }
        val issues = IssueRecorder()
        InliningExpandUses()(doc, issues)
        issues.assertNone()
    }

    @Test
    fun `a reference is charged for each element it creates`() {
        val group =
            svgDoc {
                defs { g(id = "roads") { repeat(SHEET_SHAPES) { unitRect() } } }
                repeat(2) { use(href = "#roads") }
            }
        assertCreates(group, elements = 2 * (SHEET_SHAPES + 2))
        assertCreates(symbolSheet(Style(overflow = Overflow.VISIBLE)), elements = SHEET_USES * (SHEET_SHAPES + 2))
        // with the clip path for the viewport of each and the rectangle in it
        assertCreates(symbolSheet(Style()), elements = SHEET_USES * (SHEET_SHAPES + 4))
        // and a group for that clip inside the filter
        assertCreates(symbolSheet(Style(filter = FilterValue.Ref("f"))), elements = SHEET_USES * (SHEET_SHAPES + 5))
    }

    @Test
    fun `a caller sets the limit for drawing and for measuring`() {
        val doc =
            svgDoc {
                defs { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "mark") }
                repeat(3) { use(href = "#mark", x = it.toFloat()) }
            }
        val issues = IssueRecorder()
        assertEquals(2, paths(VektorPipeline.renderTree(doc, maxCreatedElements = 2, onIssue = issues::report)))
        issues.assertSingleError("more than 2 elements (maxCreatedElements)")
        assertEquals(2f, VektorPipeline.intrinsicBounds(doc, maxCreatedElements = 2).width)
        assertEquals(3f, VektorPipeline.intrinsicBounds(doc).width)
        assertFailsWith<IllegalArgumentException> { VektorPipeline.renderTree(doc, maxCreatedElements = -1) }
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
    fun `symbols with filters in each other stop at the depth limit`() {
        val filtered = Style(filter = FilterValue.Ref("f"))
        val doc =
            svgDoc {
                defs {
                    repeat(25) { step ->
                        symbol(id = "s$step", style = filtered) {
                            nested(levels = 10) { use(href = "#s${step + 1}", width = 1f, height = 1f) }
                        }
                    }
                    g(id = "s25") { unitRect() }
                }
                use(href = "#s0", width = 1f, height = 1f)
            }
        val issues = IssueRecorder()
        val out = InliningExpandUses()(doc, issues)
        issues.assertSingleError("$MAX_LEVELS")
        assertTrue(depth(out.root) <= MAX_LEVELS, "the expanded tree is ${depth(out.root)} levels deep")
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
        issues.assertAny(severity = Severity.Error, messageContains = ELEMENT_ERROR)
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
        first.assertAny(severity = Severity.Error, messageContains = ELEMENT_ERROR)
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

/** [SHEET_USES] references to a symbol of [SHEET_SHAPES] shapes. */
private fun symbolSheet(style: Style): SvgDocument =
    svgDoc {
        defs { symbol(id = "icon", style = style) { repeat(SHEET_SHAPES) { unitRect() } } }
        repeat(SHEET_USES) { use(href = "#icon", width = 1f, height = 1f) }
    }

private const val ELEMENT_ERROR = "more than $DEFAULT_LIMIT elements"

/** The references of [doc] create [elements] elements: it is expanded whole with that limit, and not with one less. */
private fun assertCreates(
    doc: SvgDocument,
    elements: Int,
) {
    val issues = IssueRecorder()
    val out = InliningExpandUses().expand(Expansion(doc, IssueSink(issues::report), CreationBudget(elements)))
    issues.assertNone()
    val created =
        out.root.children
            .drop(1)
            .sumOf { it.subtree().size }
    assertEquals(elements, created)
    InliningExpandUses().expand(Expansion(doc, IssueSink(issues::report), CreationBudget(elements - 1)))
    issues.assertSingleError("more than ${elements - 1} elements")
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
