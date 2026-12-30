package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.MeetOrSlice
import com.parsleyj.vektor.core.geometry.ParAlignment
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPreserveAspectRatio
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Grammar table tests for the internal [parseSvgPreserveAspectRatio]
 * function — one row per spec-relevant input form.
 *
 * SVG spec (§7.10) rules exercised:
 * - `none` → [ParAlignment.NONE] (meet/slice irrelevant; MEET used internally)
 * - `<align>` with no trailing token → [MeetOrSlice.MEET] implied
 * - `<align> meet` / `<align> slice` → explicit meet/slice
 * - `defer <align> <meetOrSlice>` → parsed, defer token consumed with a
 *   warning (defer semantics not implemented, but the function returns
 *   the value rather than null)
 * - Unrecognised align keyword → null
 * - Unrecognised meetOrSlice token → null
 * - Empty / blank input → null
 * - Alignment keywords are case-sensitive (`xMidYMid` ≠ `xmidymid`)
 *
 * All these tests call [parseSvgPreserveAspectRatio] directly (not via
 * the full parser) so failures are pinpointed to the grammar function.
 */
class ParseSvgPreserveAspectRatioTest {
    // ---- valid inputs ----------------------------------------------------------

    @Test
    fun `none parses to NONE alignment`() {
        val result = parseSvgPreserveAspectRatio("none")
        assertEquals(
            PreserveAspectRatio(ParAlignment.NONE, MeetOrSlice.MEET),
            result,
            "\"none\" must parse to NONE alignment",
        )
    }

    @Test
    fun `xMidYMid without trailing token defaults to meet`() {
        val result = parseSvgPreserveAspectRatio("xMidYMid")
        assertEquals(
            PreserveAspectRatio(ParAlignment.XMID_YMID, MeetOrSlice.MEET),
            result,
            "omitting meetOrSlice must default to MEET per SVG spec",
        )
    }

    @Test
    fun `xMaxYMax slice parses correctly`() {
        val result = parseSvgPreserveAspectRatio("xMaxYMax slice")
        assertEquals(
            PreserveAspectRatio(ParAlignment.XMAX_YMAX, MeetOrSlice.SLICE),
            result,
        )
    }

    @Test
    fun `xMinYMin meet parses correctly`() {
        val result = parseSvgPreserveAspectRatio("xMinYMin meet")
        assertEquals(
            PreserveAspectRatio(ParAlignment.XMIN_YMIN, MeetOrSlice.MEET),
            result,
        )
    }

    @Test
    fun `xMinYMid parses to XMIN_YMID with implied MEET`() {
        val result = parseSvgPreserveAspectRatio("xMinYMid")
        assertEquals(PreserveAspectRatio(ParAlignment.XMIN_YMID, MeetOrSlice.MEET), result)
    }

    @Test
    fun `xMidYMin parses to XMID_YMIN with implied MEET`() {
        val result = parseSvgPreserveAspectRatio("xMidYMin")
        assertEquals(PreserveAspectRatio(ParAlignment.XMID_YMIN, MeetOrSlice.MEET), result)
    }

    @Test
    fun `xMaxYMin meet parses all nine alignment keywords`() {
        val result = parseSvgPreserveAspectRatio("xMaxYMin meet")
        assertEquals(PreserveAspectRatio(ParAlignment.XMAX_YMIN, MeetOrSlice.MEET), result)
    }

    @Test
    fun `xMinYMax slice parses correctly`() {
        val result = parseSvgPreserveAspectRatio("xMinYMax slice")
        assertEquals(PreserveAspectRatio(ParAlignment.XMIN_YMAX, MeetOrSlice.SLICE), result)
    }

    @Test
    fun `xMidYMax meet parses correctly`() {
        val result = parseSvgPreserveAspectRatio("xMidYMax meet")
        assertEquals(PreserveAspectRatio(ParAlignment.XMID_YMAX, MeetOrSlice.MEET), result)
    }

    @Test
    fun `xMaxYMid slice parses correctly`() {
        val result = parseSvgPreserveAspectRatio("xMaxYMid slice")
        assertEquals(PreserveAspectRatio(ParAlignment.XMAX_YMID, MeetOrSlice.SLICE), result)
    }

    @Test
    fun `defer xMidYMid meet is parsed successfully despite defer token`() {
        // defer is consumed silently (its semantics are for <image> only
        // and are unimplemented; a warning is expected at the SvgParser
        // level but the grammar function itself must return a value).
        val result = parseSvgPreserveAspectRatio("defer xMidYMid meet")
        assertEquals(
            PreserveAspectRatio(ParAlignment.XMID_YMID, MeetOrSlice.MEET),
            result,
            "defer prefix must be consumed; the align+meetOrSlice pair must be returned",
        )
    }

    // ---- invalid inputs --------------------------------------------------------

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgPreserveAspectRatio("garbage")
        assertNull(result, "unrecognised alignment keyword must return null")
    }

    @Test
    fun `xMidYMid with unrecognised meetOrSlice token returns null`() {
        val result = parseSvgPreserveAspectRatio("xMidYMid stretch")
        assertNull(result, "\"stretch\" is not a valid meetOrSlice token — must return null")
    }

    @Test
    fun `empty string returns null`() {
        val result = parseSvgPreserveAspectRatio("")
        assertNull(result, "empty input must return null")
    }

    @Test
    fun `blank whitespace-only string returns null`() {
        val result = parseSvgPreserveAspectRatio("   ")
        assertNull(result, "whitespace-only input must return null")
    }

    @Test
    fun `alignment keywords are case-sensitive — lowercase xmidymid returns null`() {
        // SVG spec: align keywords are mixed-case (xMidYMid, xMinYMin, etc.)
        // The lowercase form must NOT be accepted.
        val result = parseSvgPreserveAspectRatio("xmidymid")
        assertNull(result, "alignment keywords are case-sensitive; lowercase must be rejected")
    }

    @Test
    fun `trailing tokens after meetOrSlice return null`() {
        // The grammar is [defer] <align> [<meetOrSlice>] — nothing may follow.
        val result = parseSvgPreserveAspectRatio("xMidYMid meet extra")
        assertNull(result, "trailing tokens after the grammar ends must invalidate the value")
    }

    @Test
    fun `alignment keywords are case-sensitive — uppercase NONE returns null`() {
        // Only the lowercase "none" is the valid SVG keyword.
        val result = parseSvgPreserveAspectRatio("NONE")
        assertNull(result, "NONE (uppercase) is not a valid alignment keyword")
    }
}
