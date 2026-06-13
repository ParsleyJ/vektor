package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.MeetOrSlice
import com.parsleyj.vektor.core.ParAlignment
import com.parsleyj.vektor.core.PreserveAspectRatio
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * End-to-end parser tests for the `preserveAspectRatio` attribute on the
 * `<svg>` root element, exercised through the public [parse] function.
 *
 * Covered scenarios:
 * - Explicit `xMaxYMax slice` → field set on parsed root.
 * - Attribute absent → [PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
 * - Invalid/unrecognised value → DEFAULT + a [Severity.Warning] recorded.
 *
 * Warning assertion style mirrors [BasicShapesParseTest] and [ParseTest].
 */
class PreserveAspectRatioParseTest {
    @Test
    fun `svg preserveAspectRatio attribute is parsed and stored on the root`() =
        runTest {
            val result = parse("""<svg preserveAspectRatio="xMaxYMax slice"/>""")
            assertEquals(
                PreserveAspectRatio(ParAlignment.XMAX_YMAX, MeetOrSlice.SLICE),
                result.doc.root.preserveAspectRatio,
                "parsed value must be xMaxYMax SLICE",
            )
            assertTrue(result.issues.isEmpty(), "no issues expected for a valid attribute value")
        }

    @Test
    fun `svg without preserveAspectRatio attribute defaults to xMidYMid meet`() =
        runTest {
            val result = parse("""<svg viewBox="0 0 100 100"/>""")
            assertEquals(
                PreserveAspectRatio.DEFAULT,
                result.doc.root.preserveAspectRatio,
                "absent attribute must produce the SVG spec default",
            )
        }

    @Test
    fun `svg with invalid preserveAspectRatio value falls back to DEFAULT and records a warning`() =
        runTest {
            val result = parse("""<svg preserveAspectRatio="not-a-value"/>""")
            assertEquals(
                PreserveAspectRatio.DEFAULT,
                result.doc.root.preserveAspectRatio,
                "invalid value must fall back to DEFAULT",
            )
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "preserveAspectRatio" in it.message },
                "expected a Warning mentioning preserveAspectRatio; got ${result.issues}",
            )
        }

    @Test
    fun `xMidYMid with no meet-or-slice token parses as MEET`() =
        runTest {
            // SVG spec: the meetOrSlice token is optional; omitting it defaults to meet.
            val result = parse("""<svg preserveAspectRatio="xMidYMid"/>""")
            assertEquals(
                PreserveAspectRatio(ParAlignment.XMID_YMID, MeetOrSlice.MEET),
                result.doc.root.preserveAspectRatio,
            )
        }

    @Test
    fun `xMinYMin meet is parsed correctly in a document with children`() =
        runTest {
            val result =
                parse(
                    """<svg viewBox="0 0 100 100" preserveAspectRatio="xMinYMin meet">
               <circle cx="50" cy="50" r="10"/>
            </svg>""",
                )
            assertEquals(
                PreserveAspectRatio(ParAlignment.XMIN_YMIN, MeetOrSlice.MEET),
                result.doc.root.preserveAspectRatio,
            )
            // Child parsing must be unaffected.
            assertEquals(1, result.doc.root.children.size, "one child must be parsed")
        }

    @Test
    fun `none preserveAspectRatio parses to NONE alignment`() =
        runTest {
            val result = parse("""<svg preserveAspectRatio="none"/>""")
            assertEquals(ParAlignment.NONE, result.doc.root.preserveAspectRatio.align)
        }
}
