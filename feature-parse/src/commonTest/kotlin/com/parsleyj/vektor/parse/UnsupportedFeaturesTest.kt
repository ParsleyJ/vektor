package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests for [ParseResult.unsupportedFeatures].
 *
 * The tests call the real [parse] entry point so that the issues they
 * assert on are produced by the actual parser. Only the test about the
 * message text builds its issues by hand, because no document can produce them.
 *
 * Expected feature strings follow the stable vocabulary defined in the
 * implementation plan (§3):
 *   - `"element:<tag>"` — unknown / unsupported element by tag name
 *   - `"element:svg-nested"` — nested <svg> (deduplicated with any
 *     follow-on generic "skipping" entry emitted by handleUnknownStart)
 */
class UnsupportedFeaturesTest {
    // -----------------------------------------------------------------------
    // Aggregates distinct unsupported features
    // -----------------------------------------------------------------------

    /**
     * A document containing two distinct unsupported elements:
     * - <foreignObject> → unknown element → "element:foreignObject"
     * - <script> → unknown element → "element:script"
     *
     * A nested <svg> was the second feature here historically
     * ("element:svg-nested"); it is SUPPORTED and no
     * longer contributes an entry, so the fixture pins two still-unknown
     * elements instead.
     */
    @Test
    fun `aggregates distinct unsupported features into a set`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><foreignObject/><script></script></svg>""")
            assertEquals(
                expected = setOf("element:foreignObject", "element:script"),
                actual = result.unsupportedFeatures(),
            )
        }

    /**
     * A nested <svg> is supported: it contributes NO
     * scope-gap entry — the historical "element:svg-nested" string is
     * retired from live emission.
     */
    @Test
    fun `nested svg is no longer an unsupported feature`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><svg></svg></svg>""")
            assertEquals(expected = emptySet(), actual = result.unsupportedFeatures())
        }

    // -----------------------------------------------------------------------
    // Deduplication
    // -----------------------------------------------------------------------

    /**
     * The same unknown element appearing twice contributes only one entry.
     */
    @Test
    fun `same feature twice yields one entry`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><foreignObject/><foreignObject/></svg>""")
            assertEquals(
                expected = setOf(element = "element:foreignObject"),
                actual = result.unsupportedFeatures(),
            )
        }

    // -----------------------------------------------------------------------
    // Empty set when no unsupported features (two fixtures)
    // -----------------------------------------------------------------------

    /**
     * A minimal self-closing <svg> has no children and no issues at all —
     * the set must be empty.
     */
    @Test
    fun `self-closing empty svg yields empty set`() =
        runTest {
            val result = VektorParser.parse(xml = "<svg/>")
            assertEquals(expected = emptySet(), actual = result.unsupportedFeatures())
        }

    /**
     * An <svg> with a fully-supported circle child has no unsupported
     * features; the set must be empty.
     */
    @Test
    fun `svg with only supported elements yields empty set`() =
        runTest {
            val result = VektorParser.parse(xml = "<svg><circle cx='0' cy='0' r='1'/></svg>")
            assertEquals(expected = emptySet(), actual = result.unsupportedFeatures())
        }

    // -----------------------------------------------------------------------
    // Bad-value warnings are excluded
    // -----------------------------------------------------------------------

    /**
     * An unknown style property produces a Warning issue but is NOT an
     * unsupported feature — it is a bad/unknown value, not a scope gap.
     * The set must be empty even though issues is non-empty.
     *
     * The fixture uses an unknown CSS property name ("frobnicate") to
     * trigger the "unknown style property '…'; skipped" warning path.
     */
    @Test
    fun `bad-value warning is not an unsupported feature`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg style="frobnicate:7"><circle cx='0' cy='0' r='1'/></svg>""",
                )
            // Confirm the fixture actually records at least one issue so
            // the test is genuinely discriminating (it is NOT testing an
            // empty-issues document).
            assertTrue(
                actual = result.issues.isNotEmpty(),
                message = "expected at least one issue from bad style property; got ${result.issues}",
            )
            assertEquals(expected = emptySet(), actual = result.unsupportedFeatures())
        }

    // -----------------------------------------------------------------------
    // paint arm — url() fallback is a supported feature
    // -----------------------------------------------------------------------

    /**
     * A fill of "url(#missing) red" captures the `red` fallback on the
     * [com.parsleyj.vektor.document.paint.Paint.Ref] and honors it at paint
     * resolution, so it is no longer a scope gap: `unsupportedFeatures()`
     * must not contain "paint:url-fallback".
     */
    @Test
    fun `url paint fallback is no longer an unsupported feature`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width='1' height='1' fill="url(#missing) red"/></svg>""",
                )
            assertEquals(
                expected = emptySet(),
                actual = result.unsupportedFeatures(),
                message =
                    "url() fallback is supported now; unsupportedFeatures() should be empty; " +
                        "got ${result.unsupportedFeatures()} with issues ${result.issues}",
            )
        }

    // -----------------------------------------------------------------------
    // The name is a field of the issue, not part of its message
    // -----------------------------------------------------------------------

    /** Every place in the parser that skips an unsupported element names it in the issue. */
    @Test
    fun `the issue of every skipped element carries its feature name`() =
        runTest {
            val places =
                mapOf(
                    "<widget/>" to "",
                    "<g><widget/></g>" to "",
                    "<linearGradient><widget/></linearGradient>" to " inside <linearGradient>",
                    "<radialGradient><widget/></radialGradient>" to " inside <radialGradient>",
                    "<filter><feComponentTransfer><widget/></feComponentTransfer></filter>" to
                        " inside <feComponentTransfer>",
                    "<filter><feMerge><widget/></feMerge></filter>" to " inside <feMerge>",
                )
            for (entry in places) {
                val issue = VektorParser.parse(xml = "<svg>${entry.key}</svg>").issues.single()
                assertEquals(expected = "skipping unsupported element <widget>${entry.value}", actual = issue.message)
                assertEquals(expected = "element:widget", actual = issue.unsupportedFeature, message = entry.key)
            }
            val style = VektorParser.parse(xml = "<svg><style/></svg>", css = CssPolicy.None).issues.single()
            assertEquals(expected = "element:style", actual = style.unsupportedFeature)
        }

    /** The wording of a message neither adds a feature nor hides one. */
    @Test
    fun `the message text plays no part in the result`() =
        runTest {
            val issues =
                listOf(
                    SvgIssue(severity = Severity.Info, message = "skipping unsupported element <fake>", source = null),
                    SvgIssue(
                        severity = Severity.Info,
                        message = "reworded",
                        source = null,
                        unsupportedFeature = "element:real",
                    ),
                )
            val result = VektorParser.parse(xml = "<svg/>").copy(issues = issues)
            assertEquals(expected = setOf(element = "element:real"), actual = result.unsupportedFeatures())
        }

    /** A value of the file that a message quotes cannot pass for the parser's own wording. */
    @Test
    fun `a value that imitates a skipped element adds no feature`() =
        runTest {
            val wording = "skipping unsupported element &lt;fake>"
            val shapes =
                listOf("width", "transform", "fill").map { """<rect $it="$wording"/>""" } +
                    listOf("fill:$wording", "$wording:red", "filter:$wording(1)").map { """<rect style="$it"/>""" } +
                    "<style>rect { $wording: red }</style><rect/>"
            for (shape in shapes) {
                val result = VektorParser.parse(xml = "<svg>$shape</svg>")
                assertTrue(
                    actual =
                        result.issues.any {
                            "skipping unsupported element <fake>" in it.message
                        },
                    message = "$shape gave ${result.issues}",
                )
                assertEquals(expected = emptySet(), actual = result.unsupportedFeatures(), message = shape)
            }
        }
}
