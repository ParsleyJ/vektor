package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ArgbColor
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.raster.height
import com.parsleyj.vektor.raster.toRasterPixelMap
import com.parsleyj.vektor.raster.width
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests for `rasterizeSvg(xml, size, …)` one-call parse + rasterize.
 *
 * All tests run headlessly via Skiko `runBlocking`; no Compose runtime.
 * Mirrors [RasterizeResultTest] style: `runBlocking`, file-level private
 * fixtures, no local functions, no `!!`.
 *
 * ## What is under test
 *
 * `rasterizeSvg` folds `VektorParser.parse(xml, …)` + `rasterize(doc, …)` into a single
 * call. The contract being tested:
 *  - parse issues PREPEND render issues in `result.issues` (causal order)
 *  - `onIssue` co-fires for BOTH parse and render issues, in causal order
 *  - the bitmap is correctly rendered (same quality as the doc-based path)
 *  - clean SVG → empty issues (no false positives from the prepend)
 *
 * ## Flags for GREEN
 *
 * Pixel thresholds: use the same eps=0.15 as [RenderTestSupport.DEFAULT_EPS].
 * The centre-pixel green assertion (`green > 0.5f`) and corner-white assertion
 * (`> 0.95f`) match [RasterizeResultTest.T2] — confirm empirically during GREEN
 * if the Skia premultiple lands outside these thresholds.
 */
class RasterizeSvgTest {
    // ------------------------------------------------------------------
    // Valid SVG string → correct pixels
    // ------------------------------------------------------------------

    /**
     * A green-circle SVG string parsed and rasterized via [VektorRasterizer.rasterizeSvg]
     * produces a correctly-sized bitmap with the expected pixel content.
     *
     * Proves that the parse + rasterize fold is end-to-end wired: the
     * XML is parsed, the resulting doc is rendered, and the bitmap is the
     * same as if the caller had called `parse` then `rasterize` manually.
     *
     * FLAG FOR GREEN: centre pixel green threshold `green > 0.5f` and corner
     * white threshold `> 0.95f` match [RasterizeResultTest] T2; adjust if
     * Skia premultiplied rounding lands outside these bounds.
     */
    @Test
    fun `rasterizeSvg valid svg string produces correctly sized bitmap with expected pixels`() {
        val result =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml = GREEN_CIRCLE_SVG,
                    size = PixelSize(width = 100, height = 100),
                    background = ArgbColor.WHITE,
                )
            }

        assertEquals(expected = 100, actual = result.bitmap.width, message = "bitmap width mismatch")
        assertEquals(expected = 100, actual = result.bitmap.height, message = "bitmap height mismatch")

        val pixels = result.bitmap.toRasterPixelMap()
        val centre = pixels[50, 50]
        assertTrue(
            actual = centre.green > 0.5f && centre.red < 0.2f && centre.blue < 0.2f,
            message = "expected green at circle centre (50, 50), got $centre",
        )
        val corner = pixels[5, 5]
        assertTrue(
            actual = corner.red > 0.95f && corner.green > 0.95f && corner.blue > 0.95f,
            message = "expected white background at corner (5, 5), got $corner",
        )
    }

    // ------------------------------------------------------------------
    // Clean SVG → empty issues (no false positives from prepend)
    // ------------------------------------------------------------------

    /**
     * A clean green-circle SVG string (no unknown elements, no unresolvable
     * references) produces an empty `result.issues`.
     *
     * Pins the no-false-positives contract: the parse-issue prepend in
     * `rasterizeSvg` must NOT invent issues when both parse and render are
     * clean.
     */
    @Test
    fun `rasterizeSvg clean svg string yields empty issues`() {
        val result =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml = GREEN_CIRCLE_SVG,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                )
            }
        assertTrue(
            actual = result.issues.isEmpty(),
            message = "expected no issues for a clean SVG string; got ${result.issues}",
        )
    }

    // ------------------------------------------------------------------
    // SVG with unknown element → parse Info issue surfaces in result
    // ------------------------------------------------------------------

    /**
     * An SVG string containing an unsupported/unknown element under the
     * default [UnknownPolicy.Drop] policy produces an `Info`-severity issue
     * (mentioning the unknown element name) in `result.issues`.
     *
     * Mirrors the parser's own contract tested in `ParseTest`: `<foreignObject>`
     * is the canonical element outside the supported set (the parser table's
     * `"foreignObject"` key is absent), so it is silently dropped with an `Info`
     * issue whose message contains `"foreignObject"`.
     *
     * The parse issue must appear BEFORE any render issue in `result.issues`
     * (causal order: parse happens first). Because the SVG here is otherwise
     * clean for rendering, any issue present is a parse issue.
     */
    @Test
    fun `rasterizeSvg svg with unknown element produces parse Info issue in result`() {
        val result =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml = SVG_WITH_UNKNOWN_FOREIGNOBJECT,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                )
            }
        val parseInfoIssue =
            result.issues.firstOrNull {
                it.severity == Severity.Info && "foreignObject" in it.message
            }
        assertTrue(
            actual = parseInfoIssue != null,
            message = "expected an Info issue mentioning 'foreignObject' in result.issues; got ${result.issues}",
        )
    }

    // ------------------------------------------------------------------
    // Parse-before-render causal order: parse issue is FIRST
    // ------------------------------------------------------------------

    /**
     * When both a parse issue AND a render issue are present (an SVG with an
     * unknown element AND an unresolvable `<image>` href), the parse issue
     * appears BEFORE the render issue in `result.issues`.
     *
     * This is the causal-order contract of `rasterizeSvg`: parse issues are
     * prepended to render issues — `parsed.issues + rendered.issues`.
     *
     * Uses [SvgWithUnknownElementAndUnresolvableImage] and [NullResolverForSvgTest]
     * to reliably produce both issue types. The exact indices being compared are
     * not pinned (there may be more than one issue of each type), but the FIRST
     * parse issue must appear at an index less than the FIRST render issue.
     *
     * FLAG FOR GREEN: confirm via [NullResolverForSvgTest] that the render path
     * actually produces a "did not resolve" Warning for an unresolvable image in
     * the non-null background path.
     */
    @Test
    fun `rasterizeSvg parse issues appear before render issues in causal order`() {
        val result =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml = SVG_WITH_UNKNOWN_ELEMENT_AND_IMAGE,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                    assetResolver = NullResolverForSvgTest,
                )
            }

        val firstParseIssueIndex =
            result.issues.indexOfFirst {
                it.severity == Severity.Info && "foreignObject" in it.message
            }
        val firstRenderIssueIndex =
            result.issues.indexOfFirst {
                it.severity == Severity.Warning && "did not resolve" in it.message
            }

        assertTrue(
            actual = firstParseIssueIndex >= 0,
            message = "expected a parse Info issue for unknown <foreignObject>; got ${result.issues}",
        )
        assertTrue(
            actual = firstRenderIssueIndex >= 0,
            message = "expected a render Warning for unresolved image href; got ${result.issues}",
        )
        assertTrue(
            actual = firstParseIssueIndex < firstRenderIssueIndex,
            message =
                "parse issue (index $firstParseIssueIndex) must appear BEFORE render issue " +
                    "(index $firstRenderIssueIndex) in causal order; got ${result.issues}",
        )
    }

    // ------------------------------------------------------------------
    // onIssue co-fires for parse issues (same count, parse-first)
    // ------------------------------------------------------------------

    /**
     * When a parse issue is emitted (an SVG with an unknown element), the
     * caller-supplied `onIssue` callback AND `result.issues` BOTH receive
     * the parse Info issue, and they agree on count.
     *
     * Verifies that `rasterizeSvg` replays parse issues into `onIssue`
     * BEFORE calling `rasterize` (so the callback sees them in causal order),
     * and that the parse issues land in BOTH channels without double-counting.
     *
     * The callback list and the result issues list must contain the same number
     * of Info-severity issues mentioning `"foreignObject"`.
     */
    @Test
    fun `rasterizeSvg onIssue co-fires for parse issues alongside result issues`() {
        val callbackIssues = mutableListOf<SvgIssue>()
        val result =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml = SVG_WITH_UNKNOWN_FOREIGNOBJECT,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                    onIssue = { callbackIssues += it },
                )
            }

        // Both channels must have the parse Info issue
        assertTrue(
            actual = callbackIssues.any { it.severity == Severity.Info && "foreignObject" in it.message },
            message = "onIssue callback must receive the parse Info issue; got $callbackIssues",
        )
        assertTrue(
            actual = result.issues.any { it.severity == Severity.Info && "foreignObject" in it.message },
            message = "result.issues must contain the parse Info issue; got ${result.issues}",
        )

        // Same count — no double-reporting
        val callbackForeignObjectIssues =
            callbackIssues.filter {
                it.severity == Severity.Info &&
                    "foreignObject" in it.message
            }
        val resultForeignObjectIssues =
            result.issues.filter {
                it.severity == Severity.Info &&
                    "foreignObject" in it.message
            }
        assertEquals(
            expected = callbackForeignObjectIssues.size,
            actual = resultForeignObjectIssues.size,
            message =
                "onIssue and result.issues must see the same number of 'foreignObject' Info issues; " +
                    "callback=$callbackForeignObjectIssues result=$resultForeignObjectIssues",
        )
    }

    // ------------------------------------------------------------------
    // onIssue fires for parse issues BEFORE render issues (causal)
    // ------------------------------------------------------------------

    /**
     * The callback receives parse issues BEFORE render issues in the sequence
     * of `onIssue` calls — causal order is preserved in the callback stream too,
     * not just in `result.issues`.
     *
     * Uses the same combined SVG + [NullResolverForSvgTest] as the parse-before-render result test. The first
     * `onIssue` call whose message mentions `"foreignObject"` must appear at a lower
     * callback-list index than the first call whose message contains
     * `"did not resolve"`.
     */
    @Test
    fun `rasterizeSvg onIssue receives parse issues before render issues in causal order`() {
        val callbackIssues = mutableListOf<SvgIssue>()
        runBlocking {
            VektorRasterizer.rasterizeSvg(
                xml = SVG_WITH_UNKNOWN_ELEMENT_AND_IMAGE,
                size = PixelSize(width = 64, height = 64),
                background = ArgbColor.WHITE,
                assetResolver = NullResolverForSvgTest,
                onIssue = { callbackIssues += it },
            )
        }

        val firstParseCallbackIndex =
            callbackIssues.indexOfFirst {
                it.severity == Severity.Info && "foreignObject" in it.message
            }
        val firstRenderCallbackIndex =
            callbackIssues.indexOfFirst {
                it.severity == Severity.Warning && "did not resolve" in it.message
            }

        assertTrue(
            actual = firstParseCallbackIndex >= 0,
            message = "onIssue must receive a parse Info issue mentioning 'foreignObject'; got $callbackIssues",
        )
        assertTrue(
            actual = firstRenderCallbackIndex >= 0,
            message = "onIssue must receive a render Warning mentioning 'did not resolve'; got $callbackIssues",
        )
        assertTrue(
            actual = firstParseCallbackIndex < firstRenderCallbackIndex,
            message =
                "parse issue (callback index $firstParseCallbackIndex) must fire BEFORE render issue " +
                    "(callback index $firstRenderCallbackIndex); got $callbackIssues",
        )
    }

    // ------------------------------------------------------------------
    // Pure parse determinism (precondition for memoization)
    // ------------------------------------------------------------------

    /**
     * Parsing the same SVG string twice (non-strict, default policy) produces
     * structurally identical documents: same root viewBox, same children count,
     * and same issues count.
     *
     * This is the precondition that the `Vektor(svg)` memoization relies on:
     * `produceState` re-keys on string identity, and two calls with the same
     * string must yield equivalent `ParseResult`s so the memoized doc is
     * semantically correct. The memoization itself is asserted in the
     * composition test (M1/M2); this test pins the parser's determinism.
     *
     * Uses the public `rasterizeSvg` as the parse vehicle (two calls with the
     * same string) and compares `result.issues` size as a proxy for parse
     * determinism — if the parser were non-deterministic, issue counts would
     * diverge. Pixel dimensions are compared as a structural proxy for the doc.
     */
    @Test
    fun `rasterizeSvg same svg string produces structurally identical results on repeated calls`() {
        val result1 =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml = GREEN_CIRCLE_SVG,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                )
            }
        val result2 =
            runBlocking {
                VektorRasterizer.rasterizeSvg(
                    xml = GREEN_CIRCLE_SVG,
                    size = PixelSize(width = 64, height = 64),
                    background = ArgbColor.WHITE,
                )
            }

        assertEquals(
            expected = result1.bitmap.width,
            actual = result2.bitmap.width,
            message = "repeated rasterizeSvg calls must produce bitmaps of the same width",
        )
        assertEquals(
            expected = result1.bitmap.height,
            actual = result2.bitmap.height,
            message = "repeated rasterizeSvg calls must produce bitmaps of the same height",
        )
        assertEquals(
            expected = result1.issues.size,
            actual = result2.issues.size,
            message =
                "repeated rasterizeSvg calls on the same string must produce the same issue count " +
                    "(parse determinism); got ${result1.issues} vs ${result2.issues}",
        )
    }
}

// ---------------------------------------------------------------------------
// Fixtures — file-level private vals/objects (house rules: no local functions)
// ---------------------------------------------------------------------------

/**
 * A green-circle SVG string: viewBox 0 0 100 100, circle cx=50 cy=50 r=30
 * (fill #00ff00). Used by the valid SVG, clean SVG and parse determinism tests. Matches the pixel assertion thresholds
 * in [RasterizeResultTest.T2].
 */
private val GREEN_CIRCLE_SVG: String =
    """<svg viewBox="0 0 100 100"><circle cx="50" cy="50" r="30" fill="#00ff00"/></svg>"""

/**
 * An SVG string containing a `<foreignObject>` element — the canonical unknown
 * element outside the supported set. Under [UnknownPolicy.Drop] (the default),
 * the parser emits an Info issue mentioning `"foreignObject"`. The outer circle
 * is valid and renders normally. Used by the unknown-element and issue-callback tests.
 */
private val SVG_WITH_UNKNOWN_FOREIGNOBJECT: String =
    """<svg viewBox="0 0 100 100">""" +
        """<foreignObject id="m"><circle cx="9" cy="9" r="1"/></foreignObject>""" +
        """<circle cx="50" cy="50" r="30" fill="#00ff00"/>""" +
        """</svg>"""

/**
 * An SVG string combining both an unknown `<foreignObject>` element AND an `<image>`
 * element with a `test://` href that [NullResolverForSvgTest] cannot resolve.
 * Produces an Info parse issue AND a Warning render issue, so the result and callback ordering tests can
 * assert causal (parse-before-render) ordering in both `result.issues` and the
 * `onIssue` callback stream.
 */
private val SVG_WITH_UNKNOWN_ELEMENT_AND_IMAGE: String =
    """<svg viewBox="0 0 100 100">""" +
        """<foreignObject id="m"><circle cx="9" cy="9" r="1"/></foreignObject>""" +
        """<image href="test://unresolved" x="0" y="0" width="50" height="50"/>""" +
        """<circle cx="70" cy="70" r="20" fill="#00ff00"/>""" +
        """</svg>"""

/**
 * An [AssetResolver] that always returns `null` — every href is unresolved.
 * Causes `loadAssets` to emit a "did not resolve" Warning via `onIssue`.
 * Named to avoid a clash with [NullResolver] in [RasterizeResultTest] (which is
 * `private` to that file). A singleton object, per house rules.
 */
private object NullResolverForSvgTest : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? = null
}
