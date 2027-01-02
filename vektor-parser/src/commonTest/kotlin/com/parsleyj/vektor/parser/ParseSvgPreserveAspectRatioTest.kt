package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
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
        val result = parseSvgPreserveAspectRatio(raw = "none")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.NONE, meetOrSlice = MeetOrSlice.MEET),
            actual = result,
            message = "\"none\" must parse to NONE alignment",
        )
    }

    @Test
    fun `xMidYMid without trailing token defaults to meet`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMidYMid")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMID_YMID, meetOrSlice = MeetOrSlice.MEET),
            actual = result,
            message = "omitting meetOrSlice must default to MEET per SVG spec",
        )
    }

    @Test
    fun `xMaxYMax slice parses correctly`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMaxYMax slice")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMAX_YMAX, meetOrSlice = MeetOrSlice.SLICE),
            actual = result,
        )
    }

    @Test
    fun `xMinYMin meet parses correctly`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMinYMin meet")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMIN_YMIN, meetOrSlice = MeetOrSlice.MEET),
            actual = result,
        )
    }

    @Test
    fun `xMinYMid parses to XMIN_YMID with implied MEET`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMinYMid")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMIN_YMID, meetOrSlice = MeetOrSlice.MEET),
            actual = result,
        )
    }

    @Test
    fun `xMidYMin parses to XMID_YMIN with implied MEET`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMidYMin")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMID_YMIN, meetOrSlice = MeetOrSlice.MEET),
            actual = result,
        )
    }

    @Test
    fun `xMaxYMin meet parses all nine alignment keywords`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMaxYMin meet")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMAX_YMIN, meetOrSlice = MeetOrSlice.MEET),
            actual = result,
        )
    }

    @Test
    fun `xMinYMax slice parses correctly`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMinYMax slice")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMIN_YMAX, meetOrSlice = MeetOrSlice.SLICE),
            actual = result,
        )
    }

    @Test
    fun `xMidYMax meet parses correctly`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMidYMax meet")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMID_YMAX, meetOrSlice = MeetOrSlice.MEET),
            actual = result,
        )
    }

    @Test
    fun `xMaxYMid slice parses correctly`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMaxYMid slice")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMAX_YMID, meetOrSlice = MeetOrSlice.SLICE),
            actual = result,
        )
    }

    @Test
    fun `defer xMidYMid meet is parsed successfully despite defer token`() {
        // defer is consumed silently (its semantics are for <image> only
        // and are unimplemented; a warning is expected at the SvgParser
        // level but the grammar function itself must return a value).
        val result = parseSvgPreserveAspectRatio(raw = "defer xMidYMid meet")
        assertEquals(
            expected = PreserveAspectRatio(align = ParAlignment.XMID_YMID, meetOrSlice = MeetOrSlice.MEET),
            actual = result,
            message = "defer prefix must be consumed; the align+meetOrSlice pair must be returned",
        )
    }

    // ---- invalid inputs --------------------------------------------------------

    @Test
    fun `garbage input returns null`() {
        val result = parseSvgPreserveAspectRatio(raw = "garbage")
        assertNull(actual = result, message = "unrecognised alignment keyword must return null")
    }

    @Test
    fun `xMidYMid with unrecognised meetOrSlice token returns null`() {
        val result = parseSvgPreserveAspectRatio(raw = "xMidYMid stretch")
        assertNull(actual = result, message = "\"stretch\" is not a valid meetOrSlice token — must return null")
    }

    @Test
    fun `empty string returns null`() {
        val result = parseSvgPreserveAspectRatio(raw = "")
        assertNull(actual = result, message = "empty input must return null")
    }

    @Test
    fun `blank whitespace-only string returns null`() {
        val result = parseSvgPreserveAspectRatio(raw = "   ")
        assertNull(actual = result, message = "whitespace-only input must return null")
    }

    @Test
    fun `alignment keywords are case-sensitive — lowercase xmidymid returns null`() {
        // SVG spec: align keywords are mixed-case (xMidYMid, xMinYMin, etc.)
        // The lowercase form must NOT be accepted.
        val result = parseSvgPreserveAspectRatio(raw = "xmidymid")
        assertNull(actual = result, message = "alignment keywords are case-sensitive; lowercase must be rejected")
    }

    @Test
    fun `trailing tokens after meetOrSlice return null`() {
        // The grammar is [defer] <align> [<meetOrSlice>] — nothing may follow.
        val result = parseSvgPreserveAspectRatio(raw = "xMidYMid meet extra")
        assertNull(actual = result, message = "trailing tokens after the grammar ends must invalidate the value")
    }

    @Test
    fun `alignment keywords are case-sensitive — uppercase NONE returns null`() {
        // Only the lowercase "none" is the valid SVG keyword.
        val result = parseSvgPreserveAspectRatio(raw = "NONE")
        assertNull(actual = result, message = "NONE (uppercase) is not a valid alignment keyword")
    }
}
