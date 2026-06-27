package com.parsleyj.vektor.parser

import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * RED-phase tests for [ParseResult.unsupportedFeatures].
 *
 * All tests call the real [parse] entry point so that the issues they
 * assert on are produced by the actual parser — no hand-crafted
 * [ParseResult] construction.
 *
 * Expected feature strings follow the stable vocabulary defined in the
 * implementation plan (§3):
 *   - `"element:<tag>"` — unknown / unsupported element by tag name
 *   - `"element:svg-nested"` — nested <svg> (deduplicated with any
 *     follow-on generic "skipping" entry emitted by handleUnknownStart)
 *   - `"paint:url-fallback"` — url() paint with fallback, pre-paint-servers
 *
 * Tests marked "GREEN must verify" pin exact strings that depend on
 * the actual messages emitted by the parser; the GREEN implementor
 * must confirm the match before removing the comment.
 */
class UnsupportedFeaturesTest {
    // -----------------------------------------------------------------------
    // AC2 — aggregates distinct unsupported features
    // -----------------------------------------------------------------------

    /**
     * A document containing two distinct unsupported features:
     * - <foreignObject> → unknown element → "element:foreignObject"
     * - nested <svg> → "element:svg-nested"
     *
     * GREEN must verify: handleNestedSvg emits TWO issues
     * ("nested <svg> not yet supported; treating as unknown" AND
     * "skipping unsupported element <svg>" from handleUnknownStart).
     * The expected set here pins "element:svg-nested" as the
     * canonical entry; if the GREEN impl maps "skipping unsupported
     * element <svg>" to a SEPARATE "element:svg" entry, expand the
     * expected set accordingly before removing this comment.
     */
    @Test
    fun `aggregates distinct unsupported features into a set`() =
        runTest {
            val result = parse("""<svg><foreignObject/><svg></svg></svg>""")
            assertEquals(
                setOf("element:foreignObject", "element:svg-nested"),
                result.unsupportedFeatures(),
            )
        }

    // -----------------------------------------------------------------------
    // AC3 — deduplication
    // -----------------------------------------------------------------------

    /**
     * The same unknown element appearing twice contributes only one entry.
     */
    @Test
    fun `same feature twice yields one entry`() =
        runTest {
            val result = parse("""<svg><foreignObject/><foreignObject/></svg>""")
            assertEquals(
                setOf("element:foreignObject"),
                result.unsupportedFeatures(),
            )
        }

    // -----------------------------------------------------------------------
    // AC4 — empty set when no unsupported features (two fixtures)
    // -----------------------------------------------------------------------

    /**
     * A minimal self-closing <svg> has no children and no issues at all —
     * the set must be empty.
     */
    @Test
    fun `self-closing empty svg yields empty set`() =
        runTest {
            val result = parse("<svg/>")
            assertEquals(emptySet(), result.unsupportedFeatures())
        }

    /**
     * An <svg> with a fully-supported circle child has no unsupported
     * features; the set must be empty.
     */
    @Test
    fun `svg with only supported elements yields empty set`() =
        runTest {
            val result = parse("<svg><circle cx='0' cy='0' r='1'/></svg>")
            assertEquals(emptySet(), result.unsupportedFeatures())
        }

    // -----------------------------------------------------------------------
    // AC4 / AC5 — bad-value warnings are excluded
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
                parse(
                    """<svg style="frobnicate:7"><circle cx='0' cy='0' r='1'/></svg>""",
                )
            // Confirm the fixture actually records at least one issue so
            // the test is genuinely discriminating (it is NOT testing an
            // empty-issues document).
            assertTrue(
                result.issues.isNotEmpty(),
                "expected at least one issue from bad style property; got ${result.issues}",
            )
            assertEquals(emptySet(), result.unsupportedFeatures())
        }

    // -----------------------------------------------------------------------
    // AC2 (paint arm) — url() fallback is reported
    // -----------------------------------------------------------------------

    /**
     * A fill of "url(#missing) red" triggers the url()-fallback warning
     * path in StyleAttributeReader (parseSvgPaint → ignoredFallback == true).
     * The result must contain "paint:url-fallback".
     *
     * GREEN must verify: the exact SVG paint string "url(#missing) red"
     * causes parseSvgPaint to set ignoredFallback = true and emit the
     * "ignoring url() fallback in …; unsupported until paint servers land"
     * Warning. Adjust the fill string if a different syntax is required.
     */
    @Test
    fun `url paint fallback is reported as paint url-fallback`() =
        runTest {
            val result =
                parse(
                    """<svg><rect width='1' height='1' fill="url(#missing) red"/></svg>""",
                )
            assertTrue(
                "paint:url-fallback" in result.unsupportedFeatures(),
                "expected 'paint:url-fallback' in unsupportedFeatures(); " +
                    "got ${result.unsupportedFeatures()} with issues ${result.issues}",
            )
        }
}
