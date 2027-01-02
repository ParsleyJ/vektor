package com.parsleyj.vektor.parse

import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.hitTest
import com.parsleyj.vektor.core.projection.spliceSlots
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.MeetOrSlice
import com.parsleyj.vektor.document.geometry.ParAlignment
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.write.writeSvg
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
            assertEquals(
                expected = emptyList(),
                actual =
                    VektorParser
                        .parse(
                            xml = """<svg><pattern id="p" width="9" height="9" viewBox="0 0 1 1"/></svg>""",
                        ).issues,
            )
            assertEquals(
                expected = emptyList(),
                actual = VektorParser.parse(xml = """<svg><pattern id="p" width="9" height="9"/></svg>""").issues,
            )
        }

    @Test
    fun `pattern viewport attributes round trip including an explicit default`() =
        runTest {
            for (par in listOf("xMaxYMin slice", "xMidYMid meet")) {
                val original =
                    VektorParser.parse(
                        xml = """<svg><pattern id="p" viewBox="1 2 3 4" preserveAspectRatio="$par"/></svg>""",
                    )
                val pattern = assertIs<SvgPattern>(value = original.doc.getElementById(svgId = "p"))
                assertEquals(expected = Rect(x = 1f, y = 2f, width = 3f, height = 4f), actual = pattern.viewBox)
                val expected =
                    if (par == "xMidYMid meet") {
                        PreserveAspectRatio.DEFAULT
                    } else {
                        PreserveAspectRatio(align = ParAlignment.XMAX_YMIN, meetOrSlice = MeetOrSlice.SLICE)
                    }
                assertEquals(expected = expected, actual = pattern.preserveAspectRatio)
                val written = writeSvg(doc = original.doc).svg
                val restored =
                    assertIs<SvgPattern>(value = VektorParser.parse(xml = written).doc.getElementById(svgId = "p"))
                assertEquals(expected = pattern.viewBox, actual = restored.viewBox)
                assertEquals(expected = pattern.preserveAspectRatio, actual = restored.preserveAspectRatio)
            }
        }

    @Test
    fun `invalid pattern viewport attributes warn and remain unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><pattern id="p" viewBox="bad" preserveAspectRatio="bad"/></svg>""",
                )
            val pattern = assertIs<SvgPattern>(value = result.doc.getElementById(svgId = "p"))
            assertNull(actual = pattern.viewBox)
            assertNull(actual = pattern.preserveAspectRatio)
            assertEquals(expected = 2, actual = result.issues.count { it.severity == Severity.Warning })
            assertTrue(actual = result.issues.any { "viewBox" in it.message })
            assertTrue(actual = result.issues.any { "preserveAspectRatio" in it.message })
        }

    @Test
    fun `a negative pattern viewBox size warns and stays unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><pattern id="p" width="9" height="9" viewBox="0 0 -10 10"/></svg>""",
                )
            val pattern = assertIs<SvgPattern>(value = result.doc.getElementById(svgId = "p"))
            assertNull(actual = pattern.viewBox)
            assertEquals(
                expected = 1,
                actual =
                    result.issues.count {
                        it.severity == Severity.Warning &&
                            "viewBox" in it.message
                    },
            )
        }

    @Test
    fun `pattern filled shape keeps hit testing and slot bounds after definition edit`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml =
                            """<svg><pattern id="p" width="1" height="1" viewBox="0 0 10 10"><rect width="10" height="10"/></pattern>""" +
                                """<rect id="shape" x="2" y="3" width="40" height="20" fill="url(#p)"/></svg>""",
                    ).doc
            val pattern = assertIs<SvgPattern>(value = doc.getElementById(svgId = "p"))
            val edited =
                doc.replace(
                    nodeId = pattern.nodeId,
                    new =
                        Build.pattern(
                            id = "p",
                            tile = pattern.tile,
                            width = pattern.width,
                            height = pattern.height,
                            viewBox = Rect(x = 0f, y = 0f, width = 20f, height = 10f),
                            preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                        ),
                )
            val shape = requireNotNull(value = edited.getElementById(svgId = "shape"))
            val tree = ProjectAssembly.pipeline().renderTree(document = edited)
            assertEquals(expected = shape.nodeId, actual = tree.hitTest(point = Point(x = 10f, y = 10f)))
            val slot = NodeId.mint()
            val replaced =
                tree.spliceSlots(
                    slots =
                        listOf(
                            element =
                                SlotSplice(
                                    markerId = slot,
                                    anchor = SpliceAnchor.Replace(target = shape.nodeId),
                                    order = 0,
                                    declarationIndex = 0,
                                    unclipped = false,
                                ),
                        ),
                )
            assertEquals(
                expected = Rect(x = 2f, y = 3f, width = 40f, height = 20f),
                actual = replaced.elementBoxes[slot],
            )
            assertEquals(expected = slot, actual = replaced.tree.hitTest(point = Point(x = 10f, y = 10f)))
        }
}
