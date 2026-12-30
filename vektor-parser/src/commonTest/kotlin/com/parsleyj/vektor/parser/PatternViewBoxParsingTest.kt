package com.parsleyj.vektor.parser

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.MeetOrSlice
import com.parsleyj.vektor.core.geometry.ParAlignment
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.hitTest
import com.parsleyj.vektor.core.projection.spliceSlots
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.replace
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PatternViewBoxParsingTest {
    @Test
    fun `a pattern with a viewBox is accepted`() =
        runTest {
            assertEquals(emptyList(), VektorParser.parse("""<svg><pattern id="p" width="9" height="9" viewBox="0 0 1 1"/></svg>""").issues)
            assertEquals(emptyList(), VektorParser.parse("""<svg><pattern id="p" width="9" height="9"/></svg>""").issues)
        }

    @Test
    fun `pattern viewport attributes round trip including an explicit default`() =
        runTest {
            for (par in listOf("xMaxYMin slice", "xMidYMid meet")) {
                val original = VektorParser.parse("""<svg><pattern id="p" viewBox="1 2 3 4" preserveAspectRatio="$par"/></svg>""")
                val pattern = assertIs<SvgPattern>(original.doc.getElementById("p"))
                assertEquals(Rect(1f, 2f, 3f, 4f), pattern.viewBox)
                val expected =
                    if (par == "xMidYMid meet") {
                        PreserveAspectRatio.DEFAULT
                    } else {
                        PreserveAspectRatio(ParAlignment.XMAX_YMIN, MeetOrSlice.SLICE)
                    }
                assertEquals(expected, pattern.preserveAspectRatio)
                val written = writeSvg(original.doc).svg
                val restored = assertIs<SvgPattern>(VektorParser.parse(written).doc.getElementById("p"))
                assertEquals(pattern.viewBox, restored.viewBox)
                assertEquals(pattern.preserveAspectRatio, restored.preserveAspectRatio)
            }
        }

    @Test
    fun `invalid pattern viewport attributes warn and remain unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><pattern id="p" viewBox="bad" preserveAspectRatio="bad"/></svg>""")
            val pattern = assertIs<SvgPattern>(result.doc.getElementById("p"))
            assertNull(pattern.viewBox)
            assertNull(pattern.preserveAspectRatio)
            assertEquals(2, result.issues.count { it.severity == Severity.Warning })
            assertTrue(result.issues.any { "viewBox" in it.message })
            assertTrue(result.issues.any { "preserveAspectRatio" in it.message })
        }

    @Test
    fun `a negative pattern viewBox size warns and stays unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><pattern id="p" width="9" height="9" viewBox="0 0 -10 10"/></svg>""")
            val pattern = assertIs<SvgPattern>(result.doc.getElementById("p"))
            assertNull(pattern.viewBox)
            assertEquals(1, result.issues.count { it.severity == Severity.Warning && "viewBox" in it.message })
        }

    @Test
    fun `pattern filled shape keeps hit testing and slot bounds after definition edit`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        """<svg><pattern id="p" width="1" height="1" viewBox="0 0 10 10"><rect width="10" height="10"/></pattern>""" +
                            """<rect id="shape" x="2" y="3" width="40" height="20" fill="url(#p)"/></svg>""",
                    ).doc
            val pattern = assertIs<SvgPattern>(doc.getElementById("p"))
            val edited =
                doc.replace(
                    pattern.nodeId,
                    Build.pattern(
                        id = "p",
                        tile = pattern.tile,
                        width = pattern.width,
                        height = pattern.height,
                        viewBox = Rect(0f, 0f, 20f, 10f),
                        preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                    ),
                )
            val shape = requireNotNull(edited.getElementById("shape"))
            val tree = VektorPipeline.renderTree(edited)
            assertEquals(shape.nodeId, tree.hitTest(Point(10f, 10f)))
            val slot = NodeId.mint()
            val replaced = tree.spliceSlots(listOf(SlotSplice(slot, SpliceAnchor.Replace(shape.nodeId), 0, 0, unclipped = false)))
            assertEquals(Rect(2f, 3f, 40f, 20f), replaced.elementBoxes[slot])
            assertEquals(slot, replaced.tree.hitTest(Point(10f, 10f)))
        }
}
