package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.headless.RenderTestSupport.rasterizeToPixels
import com.parsleyj.vektor.write.writeSvg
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
        val outcomes =
            deepDocuments().mapValues { (_, body) ->
                outcome(body = body, unknown = UnknownPolicy.RecurseChildren)
            }
        assertEquals(expected = deepDocuments().mapValues { "1 error" }, actual = outcomes)
    }

    @Test
    fun `a dropped unknown element may be nested to any depth`() {
        assertEquals(
            expected = "0 error",
            actual =
                outcome(
                    body = nested(open = "<unknown>", close = "</unknown>", levels = LEVELS),
                    unknown = UnknownPolicy.Drop,
                ),
        )
    }

    @Test
    fun `definitions that refer to each other are drawn or left out with one error`() {
        val outcomes =
            chainedDefinitions().mapValues { (_, body) ->
                outcome(body = body, unknown = UnknownPolicy.Drop)
            }
        assertEquals(expected = chainedDefinitions().mapValues { "1 error" }, actual = outcomes)
    }

    @Test
    fun `the longest chain of definitions within the levels is drawn`() {
        val outcomes =
            USERS.mapValues { (element, user) ->
                listOf(LONGEST_CHAIN, LONGEST_CHAIN + 1).map {
                    outcome(
                        body = chained(element = element, user = user, length = it, levels = 0),
                        unknown = UnknownPolicy.Drop,
                    )
                }
            }
        assertEquals(expected = USERS.mapValues { listOf("0 error", "1 error") }, actual = outcomes)
    }

    @Test
    fun `a chain of masks with every effect around each is drawn`() {
        val user = { id: String -> EFFECT_GROUP + USERS.getValue(key = "mask")(id) + "</g>" }
        // each link takes three levels here: the mask, the group and the shape in it
        val chain = chained(element = "mask", user = user, length = LONGEST_CHAIN * 2 / 3 - 1, levels = 0)
        assertEquals(expected = "0 error", actual = outcome(body = EFFECTS + chain, unknown = UnknownPolicy.Drop))
    }

    @Test
    fun `the deepest tree is read on a part of that stack`() {
        val svg = """<svg xmlns="http://www.w3.org/2000/svg">${nested(
            open = "<g>",
            close = "</g>",
            levels =
                MAX_LEVELS - 2,
        )}</svg>"""
        assertEquals(
            expected = "0 issues",
            actual =
                onStackOf(bytes = READING_STACK_BYTES) {
                    "${runBlocking { VektorParser.parse(xml = svg) }.issues.size} issues"
                },
        )
    }

    @Test
    fun `the deepest tree the parser accepts draws with every effect on each level`() {
        assertEquals(
            expected = "0 error",
            actual =
                outcome(
                    body =
                        EFFECTS + nested(open = EFFECT_GROUP, close = "</g>", levels = MAX_LEVELS - 2),
                    unknown = UnknownPolicy.Drop,
                ),
        )
    }
}

/** Files whose definitions refer to each other: three with 250 groups each, and 300 with none. */
private fun chainedDefinitions(): Map<String, String> {
    val groups =
        USERS.mapValues { (element, user) ->
            chained(element = element, user = user, length = 3, levels = 250)
        }
    val links = USERS.mapValues { (element, user) -> chained(element = element, user = user, length = 300, levels = 0) }
    return groups.mapKeys { "groups in ${it.key}" } + links
}

private fun chained(
    element: String,
    user: (String) -> String,
    length: Int,
    levels: Int,
): String =
    (0..length).joinToString(separator = "") { index ->
        val content =
            if (index == 0) {
                RECT
            } else {
                user("d${index - 1}")
            }
        """<$element id="d$index" width="1" height="1">${nested(
            open = "<g>",
            close = "</g>",
            levels = levels,
            content = content,
        )}</$element>"""
    } + user("d$length")

/** One file per element that can hold itself, and one for style sheet blocks. */
private fun deepDocuments(): Map<String, String> {
    val containers =
        listOf("g", "a", "switch", "defs", "symbol", "unknown", "svg").associateWith {
            nested(open = "<$it>", close = "</$it>", levels = LEVELS)
        }
    val viewports = nested(open = """<svg width="9" height="9" viewBox="0 0 9 9">""", close = "</svg>", levels = LEVELS)
    val referenced =
        mapOf(
            "marker" to """<path d="M0 0h9v9" marker-mid="url(#d)"/>""",
            "pattern" to """<rect width="9" height="9" fill="url(#d)"/>""",
            "mask" to """<rect width="9" height="9" mask="url(#d)"/>""",
            "clipPath" to """<rect width="9" height="9" clip-path="url(#d)"/>""",
        ).mapValues { (element, user) ->
            nested(open = """<$element id="d" width="1" height="1">""", close = "</$element>", levels = LEVELS) + user
        }
    val textRuns =
        listOf("tspan", "a", "textPath").associate {
            "text $it" to
                "<text>${nested(open = "<$it>", close = "</$it>", levels = LEVELS, content = "x")}</text>"
        }
    val css = "<style>${nested(
        open = "@media screen{",
        close = "}",
        levels = LEVELS,
        content = "rect{fill:red}",
    )}</style>$RECT"
    return containers + referenced + textRuns + mapOf("sized svg" to viewports, "css" to css)
}

private fun nested(
    open: String,
    close: String,
    levels: Int,
    content: String = RECT,
): String = open.repeat(n = levels) + content + close.repeat(n = levels)

/** Reads, draws and writes [body] on a small stack; the number of errors reported, or what was thrown. */
private fun outcome(
    body: String,
    unknown: UnknownPolicy,
): String = onStackOf(bytes = SMALL_STACK_BYTES) { "${errorsOf(body = body, unknown = unknown).size} error" }

/** The result of [work] on a thread with a stack of [bytes], or what it threw. */
private fun onStackOf(
    bytes: Long,
    work: () -> String,
): String {
    var outcome = ""
    val thread =
        Thread(
            null,
            { outcome = runCatching(block = work).getOrElse { it::class.simpleName.orEmpty() } },
            "small-stack",
            bytes,
        )
    thread.start()
    thread.join()
    return outcome
}

private fun errorsOf(
    body: String,
    unknown: UnknownPolicy,
): List<SvgIssue> {
    val svg = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">$body</svg>"""
    val parsed = runBlocking { VektorParser.parse(xml = svg, unknown = unknown) }
    val drawing = mutableListOf<SvgIssue>()
    rasterizeToPixels(doc = parsed.doc, onIssue = drawing::add)
    writeSvg(doc = parsed.doc)
    return (parsed.issues + drawing).filter { it.severity == Severity.Error }
}
