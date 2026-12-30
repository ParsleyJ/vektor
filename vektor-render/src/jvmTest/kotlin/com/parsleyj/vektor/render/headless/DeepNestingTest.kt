package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.parser.UnknownPolicy
import com.parsleyj.vektor.render.headless.RenderTestSupport.rasterizeToPixels
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

private const val LEVELS = 5_000
private const val MAX_LEVELS = 256
private const val SMALL_STACK_BYTES = 1L shl 20
private const val READING_STACK_BYTES = 640L shl 10
private const val RECT = """<rect width="9" height="9"/>"""
private const val EFFECTS =
    """<clipPath id="c">$RECT</clipPath><mask id="m">$RECT</mask><filter id="f"><feOffset dx="0"/></filter>"""
private const val EFFECT_GROUP = """<g opacity=".9" clip-path="url(#c)" mask="url(#m)" filter="url(#f)">"""

/** Each definition and its content are two levels, below the root and the shape that refers to the first. */
private const val LONGEST_CHAIN = (MAX_LEVELS - 2) / 2 - 1

/** An element that refers to a definition of each kind. */
private val USERS =
    mapOf<String, (String) -> String>(
        "marker" to { """<path d="M0 0h1" marker-start="url(#$it)"/>""" },
        "pattern" to { """<rect width="9" height="9" fill="url(#$it)"/>""" },
        "mask" to { """<rect width="9" height="9" mask="url(#$it)"/>""" },
        "clipPath" to { """<rect width="9" height="9" clip-path="url(#$it)"/>""" },
    )

/**
 * Reading, drawing and writing recurse over the tree, so a file nested deeply
 * enough used to overflow the stack. Each case runs on a thread with the 1 MB
 * stack that pool threads commonly get.
 */
internal class DeepNestingTest {
    @Test
    fun `five thousand levels of any element are read drawn and written with one error`() {
        val outcomes = deepDocuments().mapValues { (_, body) -> outcome(body, UnknownPolicy.RecurseChildren) }
        assertEquals(deepDocuments().mapValues { "1 error" }, outcomes)
    }

    @Test
    fun `a dropped unknown element may be nested to any depth`() {
        assertEquals("0 error", outcome(nested("<unknown>", "</unknown>", LEVELS), UnknownPolicy.Drop))
    }

    @Test
    fun `definitions that refer to each other are drawn or left out with one error`() {
        val outcomes = chainedDefinitions().mapValues { (_, body) -> outcome(body, UnknownPolicy.Drop) }
        assertEquals(chainedDefinitions().mapValues { "1 error" }, outcomes)
    }

    @Test
    fun `the longest chain of definitions within the levels is drawn`() {
        val outcomes =
            USERS.mapValues { (element, user) ->
                listOf(LONGEST_CHAIN, LONGEST_CHAIN + 1).map { outcome(chained(element, user, it, levels = 0), UnknownPolicy.Drop) }
            }
        assertEquals(USERS.mapValues { listOf("0 error", "1 error") }, outcomes)
    }

    @Test
    fun `a chain of masks with every effect around each is drawn`() {
        val user = { id: String -> EFFECT_GROUP + USERS.getValue("mask")(id) + "</g>" }
        // each link takes three levels here: the mask, the group and the shape in it
        val chain = chained("mask", user, length = LONGEST_CHAIN * 2 / 3 - 1, levels = 0)
        assertEquals("0 error", outcome(EFFECTS + chain, UnknownPolicy.Drop))
    }

    @Test
    fun `the deepest tree is read on a part of that stack`() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg">${nested("<g>", "</g>", MAX_LEVELS - 2)}</svg>"""
        assertEquals("0 issues", onStackOf(READING_STACK_BYTES) { "${runBlocking { VektorParser.parse(svg) }.issues.size} issues" })
    }

    @Test
    fun `the deepest tree the parser accepts draws with every effect on each level`() {
        assertEquals("0 error", outcome(EFFECTS + nested(EFFECT_GROUP, "</g>", MAX_LEVELS - 2), UnknownPolicy.Drop))
    }
}

/** Files whose definitions refer to each other: three with 250 groups each, and 300 with none. */
private fun chainedDefinitions(): Map<String, String> {
    val groups = USERS.mapValues { (element, user) -> chained(element, user, length = 3, levels = 250) }
    val links = USERS.mapValues { (element, user) -> chained(element, user, length = 300, levels = 0) }
    return groups.mapKeys { "groups in ${it.key}" } + links
}

private fun chained(
    element: String,
    user: (String) -> String,
    length: Int,
    levels: Int,
): String =
    (0..length).joinToString("") { index ->
        val content =
            if (index == 0) {
                RECT
            } else {
                user("d${index - 1}")
            }
        """<$element id="d$index" width="1" height="1">${nested("<g>", "</g>", levels, content)}</$element>"""
    } + user("d$length")

/** One file per element that can hold itself, and one for style sheet blocks. */
private fun deepDocuments(): Map<String, String> {
    val containers =
        listOf("g", "a", "switch", "defs", "symbol", "unknown", "svg").associateWith { nested("<$it>", "</$it>", LEVELS) }
    val viewports = nested("""<svg width="9" height="9" viewBox="0 0 9 9">""", "</svg>", LEVELS)
    val referenced =
        mapOf(
            "marker" to """<path d="M0 0h9v9" marker-mid="url(#d)"/>""",
            "pattern" to """<rect width="9" height="9" fill="url(#d)"/>""",
            "mask" to """<rect width="9" height="9" mask="url(#d)"/>""",
            "clipPath" to """<rect width="9" height="9" clip-path="url(#d)"/>""",
        ).mapValues { (element, user) ->
            nested("""<$element id="d" width="1" height="1">""", "</$element>", LEVELS) + user
        }
    val textRuns =
        listOf("tspan", "a", "textPath").associate { "text $it" to "<text>${nested("<$it>", "</$it>", LEVELS, "x")}</text>" }
    val css = "<style>${nested("@media screen{", "}", LEVELS, "rect{fill:red}")}</style>$RECT"
    return containers + referenced + textRuns + mapOf("sized svg" to viewports, "css" to css)
}

private fun nested(
    open: String,
    close: String,
    levels: Int,
    content: String = RECT,
): String = open.repeat(levels) + content + close.repeat(levels)

/** Reads, draws and writes [body] on a small stack; the number of errors reported, or what was thrown. */
private fun outcome(
    body: String,
    unknown: UnknownPolicy,
): String = onStackOf(SMALL_STACK_BYTES) { "${errorsOf(body, unknown).size} error" }

/** The result of [work] on a thread with a stack of [bytes], or what it threw. */
private fun onStackOf(
    bytes: Long,
    work: () -> String,
): String {
    var outcome = ""
    val thread =
        Thread(null, { outcome = runCatching(work).getOrElse { it::class.simpleName.orEmpty() } }, "small-stack", bytes)
    thread.start()
    thread.join()
    return outcome
}

private fun errorsOf(
    body: String,
    unknown: UnknownPolicy,
): List<SvgIssue> {
    val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">$body</svg>"""
    val parsed = runBlocking { VektorParser.parse(svg, unknown = unknown) }
    val drawing = mutableListOf<SvgIssue>()
    rasterizeToPixels(parsed.doc, onIssue = drawing::add)
    writeSvg(parsed.doc)
    return (parsed.issues + drawing).filter { it.severity == Severity.Error }
}
