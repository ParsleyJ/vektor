package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.ContainerScope
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.core.projection.internal.domain.Expansion
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.remove
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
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
        val created = InliningExpandUses()(doc = doc, onIssue = issues).allNodes().size - doc.allNodes().size
        issues.assertSingleError(messagePart = ELEMENT_ERROR)
        assertTrue(actual = created in DEFAULT_LIMIT / 2..DEFAULT_LIMIT, message = "created $created elements")
    }

    @Test
    fun `a large group is counted before it is copied`() {
        val doc =
            svgDoc {
                defs { g(id = "large") { repeat(times = 2_000) { unitRect() } } }
                repeat(times = 10) { use(href = "#large") }
            }
        val issues = IssueRecorder()
        val out = InliningExpandUses()(doc = doc, onIssue = issues)
        issues.assertSingleError(messagePart = ELEMENT_ERROR)
        assertEquals(expected = 9, actual = out.root.children.size - 1, message = "the tenth copy does not fit")
    }

    @Test
    fun `references that lead nowhere count as well`() {
        val issues = IssueRecorder()
        val doc = fanOut(levels = 6, hasTarget = false)
        InliningExpandUses()(doc = doc, onIssue = issues)
        issues.assertAny(severity = Severity.Error, messageContains = ELEMENT_ERROR)
        assertTrue(actual = issues.issues.size <= DEFAULT_LIMIT, message = "reported ${issues.issues.size} issues")
    }

    @Test
    fun `a page of 6600 letters that are references is expanded whole`() {
        val doc =
            svgDoc {
                defs { symbol(id = "glyph", style = Style(overflow = Overflow.VISIBLE)) { unitRect() } }
                repeat(times = LETTERS) { use(href = "#glyph", x = it.toFloat()) }
            }
        val issues = IssueRecorder()
        InliningExpandUses()(doc = doc, onIssue = issues)
        issues.assertNone()
    }

    @Test
    fun `a reference is charged for each element it creates`() {
        val group =
            svgDoc {
                defs { g(id = "roads") { repeat(times = SHEET_SHAPES) { unitRect() } } }
                repeat(times = 2) { use(href = "#roads") }
            }
        assertCreates(doc = group, elements = 2 * (SHEET_SHAPES + 2))
        assertCreates(
            doc = symbolSheet(style = Style(overflow = Overflow.VISIBLE)),
            elements =
                SHEET_USES * (SHEET_SHAPES + 2),
        )
        // with the clip path for the viewport of each and the rectangle in it
        assertCreates(doc = symbolSheet(style = Style()), elements = SHEET_USES * (SHEET_SHAPES + 4))
        // and a group for that clip inside the filter
        assertCreates(
            doc = symbolSheet(style = Style(filter = FilterValue.Ref(id = "f"))),
            elements =
                SHEET_USES * (SHEET_SHAPES + 5),
        )
    }

    @Test
    fun `a caller sets the limit for drawing and for measuring`() {
        val doc =
            svgDoc {
                defs { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "mark") }
                repeat(times = 3) { use(href = "#mark", x = it.toFloat()) }
            }
        val issues = IssueRecorder()
        assertEquals(
            expected = 2,
            actual =
                paths(
                    tree = VektorPipeline.renderTree(document = doc, maxCreatedElements = 2, onIssue = issues::report),
                ),
        )
        issues.assertSingleError(messagePart = "more than 2 elements (maxCreatedElements)")
        assertEquals(
            expected = 2f,
            actual = VektorPipeline.intrinsicBounds(document = doc, maxCreatedElements = 2).width,
        )
        assertEquals(expected = 3f, actual = VektorPipeline.intrinsicBounds(document = doc).width)
        assertFailsWith<IllegalArgumentException> { VektorPipeline.renderTree(document = doc, maxCreatedElements = -1) }
    }

    @Test
    fun `nested groups that reach deeper through references stop at the depth limit`() {
        val doc =
            svgDoc {
                defs {
                    repeat(
                        times = 3,
                    ) { step -> g(id = "s$step") { nested(levels = 200) { use(href = "#s${step + 1}") } } }
                    g(id = "s3") { unitRect() }
                }
                use(href = "#s0")
                use(href = "#s1")
                use(href = "#s3", id = "shallow")
            }
        val issues = IssueRecorder()
        val out = InliningExpandUses()(doc = doc, onIssue = issues)
        issues.assertSingleError(messagePart = "$MAX_LEVELS")
        assertTrue(
            actual = depth(node = out.root) <= MAX_LEVELS,
            message = "the expanded tree is ${depth(node = out.root)} levels deep",
        )
        assertIs<SvgG>(value = out.node(svgId = "shallow"), message = "a later reference that fits is expanded")
    }

    @Test
    fun `symbols with filters in each other stop at the depth limit`() {
        val filtered = Style(filter = FilterValue.Ref(id = "f"))
        val doc =
            svgDoc {
                defs {
                    repeat(times = 25) { step ->
                        symbol(id = "s$step", style = filtered) {
                            nested(levels = 10) { use(href = "#s${step + 1}", width = 1f, height = 1f) }
                        }
                    }
                    g(id = "s25") { unitRect() }
                }
                use(href = "#s0", width = 1f, height = 1f)
            }
        val issues = IssueRecorder()
        val out = InliningExpandUses()(doc = doc, onIssue = issues)
        issues.assertSingleError(messagePart = "$MAX_LEVELS")
        assertTrue(
            actual = depth(node = out.root) <= MAX_LEVELS,
            message = "the expanded tree is ${depth(node = out.root)} levels deep",
        )
    }

    @Test
    fun `a long chain of references is left out without overflowing the stack`() {
        val doc =
            svgDoc {
                defs {
                    repeat(times = 5_000) { use(href = "#u${it + 1}", id = "u$it") }
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "u5000")
                }
                use(href = "#u0")
            }
        val issues = IssueRecorder()
        InliningExpandUses()(doc = doc, onIssue = issues)
        issues.assertCount(count = 2, message = "each limit is reported once")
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
                    g(id = "lost") { repeat(times = 1_000) { use(href = "#missing") } }
                    repeat(times = 100) { use(href = "#lost") }
                }
                use(href = "#small")
            }
        val first = IssueRecorder()
        val second = IssueRecorder()
        assertEquals(
            expected = 1,
            actual = paths(tree = VektorPipeline.renderTree(document = doc, onIssue = first::report)),
        )
        assertEquals(
            expected = 1,
            actual = paths(tree = VektorPipeline.renderTree(document = doc, onIssue = second::report)),
        )
        first.assertAny(severity = Severity.Error, messageContains = ELEMENT_ERROR)
        assertEquals(expected = first.issues, actual = second.issues)

        val afterEdit = IssueRecorder()
        val edited = doc.remove(nodeId = doc.node(svgId = "bulk").nodeId)
        assertEquals(
            expected = 2,
            actual = paths(tree = VektorPipeline.renderTree(document = edited, onIssue = afterEdit::report)),
        )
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
            repeat(
                times = levels,
            ) { level -> g(id = "u$level") { repeat(times = FAN_OUT) { use(href = "#u${level + 1}") } } }
            if (hasTarget) {
                rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "u$levels")
            }
        }
        use(href = "#u0")
    }

/** [SHEET_USES] references to a symbol of [SHEET_SHAPES] shapes. */
private fun symbolSheet(style: Style): SvgDocument =
    svgDoc {
        defs { symbol(id = "icon", style = style) { repeat(times = SHEET_SHAPES) { unitRect() } } }
        repeat(times = SHEET_USES) { use(href = "#icon", width = 1f, height = 1f) }
    }

private const val ELEMENT_ERROR = "more than $DEFAULT_LIMIT elements"

/** The references of [doc] create [elements] elements: it is expanded whole with that limit, and not with one less. */
private fun assertCreates(
    doc: SvgDocument,
    elements: Int,
) {
    val issues = IssueRecorder()
    val out =
        InliningExpandUses().expand(
            expansion =
                Expansion(
                    doc = doc,
                    onIssue = IssueSink(function = issues::report),
                    budget = CreationBudget(maxCreatedElements = elements),
                ),
        )
    issues.assertNone()
    val created =
        out.root.children
            .drop(n = 1)
            .sumOf { it.subtree().size }
    assertEquals(expected = elements, actual = created)
    InliningExpandUses().expand(
        expansion =
            Expansion(
                doc = doc,
                onIssue = IssueSink(function = issues::report),
                budget =
                    CreationBudget(
                        maxCreatedElements =
                            elements - 1,
                    ),
            ),
    )
    issues.assertSingleError(messagePart = "more than ${elements - 1} elements")
}

private fun IssueRecorder.assertSingleError(messagePart: String) {
    assertCount(count = 1)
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
        g { nested(levels = levels - 1, content = content) }
    }
}

private fun depth(node: SvgNode): Int =
    when (node) {
        is SvgContainer -> 1 + (node.children.maxOfOrNull(selector = ::depth) ?: 0)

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
            is Container -> paths(tree = node.children)

            is PathLike -> 1

            is TextLike,
            is ImageLike,
            is SlotMarker,
            -> 0
        }
    }
