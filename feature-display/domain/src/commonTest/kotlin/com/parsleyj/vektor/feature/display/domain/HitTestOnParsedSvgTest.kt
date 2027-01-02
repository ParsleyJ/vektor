package com.parsleyj.vektor.feature.display.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SYSTEM_LANGUAGE: String = "en"
private const val SHAPE = """<rect width="4" height="4" transform="scale(2)" transform-origin="10 5"/>"""

class HitTestOnParsedSvgTest {
    @Test
    fun `a copy with an origin is one shape and a hit finds the use`() =
        runTest {
            val doc =
                parseSvg(
                    xml =
                        """<svg viewBox="0 0 1000 1000"><defs>${SHAPE.replace(
                            oldValue = "<rect",
                            newValue = "<rect id=\"shape\"",
                        )}</defs><use id="use" href="#shape"/></svg>""",
                )
            val tree = ProjectAssembly.pipeline().renderTree(document = doc)
            assertIs<PathLike>(value = assertIs<Container>(value = tree.single()).children.single())
            assertEquals(
                expected = doc.getElementById(svgId = "use")?.nodeId,
                actual = tree.hitTest(point = Point(x = -9f, y = -4f)),
            )
        }

    @Test
    fun `pattern filled shape keeps hit testing and slot bounds after definition edit`() =
        runTest {
            val doc =
                parseSvg(
                    xml =
                        """<svg><pattern id="p" width="1" height="1" viewBox="0 0 10 10"><rect width="10" height="10"/></pattern>""" +
                            """<rect id="shape" x="2" y="3" width="40" height="20" fill="url(#p)"/></svg>""",
                )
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
                            preserveAspectRatio = com.parsleyj.vektor.document.geometry.PreserveAspectRatio.DEFAULT,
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

    @Test
    fun `nested svg clip gates hits and replacement slots in viewBox coordinates`() =
        runTest {
            val doc =
                parseSvg(
                    xml = """<svg viewBox="0 0 300 140"><defs>
                   <clipPath id="c"><rect x="10" width="10" height="20"/></clipPath></defs>
                   <svg id="frame" x="100" y="20" width="100" height="100" viewBox="0 0 50 50" clip-path="url(#c)">
                   <rect id="target" width="50" height="50" fill="red"/></svg></svg>""",
                )
            val target = doc.getElementById(svgId = "target").let(block = ::assertNotNull).nodeId
            val tree = ProjectAssembly.pipeline().renderTree(document = doc)
            assertNull(actual = tree.hitTest(point = Point(x = 115f, y = 25f)))
            assertEquals(expected = target, actual = tree.hitTest(point = Point(x = 125f, y = 25f)))
            assertNull(actual = tree.hitTest(point = Point(x = 145f, y = 25f)))
            val marker = NodeId.mint()
            val spliced =
                tree.spliceSlots(
                    slots =
                        listOf(
                            element =
                                SlotSplice(
                                    markerId = marker,
                                    anchor = SpliceAnchor.Replace(target = target),
                                    order = 0,
                                    declarationIndex = 0,
                                    unclipped = false,
                                ),
                        ),
                )
            assertTrue(actual = spliced.missingAnchors.isEmpty())
            assertNull(actual = spliced.tree.hitTest(point = Point(x = 115f, y = 25f)))
            assertEquals(expected = marker, actual = spliced.tree.hitTest(point = Point(x = 125f, y = 25f)))
            assertNull(actual = spliced.tree.hitTest(point = Point(x = 145f, y = 25f)))
            val frame = doc.getElementById(svgId = "frame").let(block = ::assertNotNull).nodeId
            val groupMarker = NodeId.mint()
            val groupSlot =
                tree.spliceSlots(
                    slots =
                        listOf(
                            element =
                                SlotSplice(
                                    markerId = groupMarker,
                                    anchor = SpliceAnchor.Replace(target = frame),
                                    order = 0,
                                    declarationIndex = 0,
                                    unclipped = false,
                                ),
                        ),
                )
            assertTrue(actual = groupSlot.missingAnchors.isEmpty())
            assertNull(actual = groupSlot.tree.hitTest(point = Point(x = 115f, y = 25f)))
            assertEquals(expected = groupMarker, actual = groupSlot.tree.hitTest(point = Point(x = 125f, y = 25f)))
            assertNull(actual = groupSlot.tree.hitTest(point = Point(x = 145f, y = 25f)))
        }

    @Test
    fun `positioned clusters hit inside their geometry box`() =
        runTest {
            val style = """font-size="24" letter-spacing="3" text-decoration="underline overline""""
            val positioned = """<text $style x="20 150 70" y="55">éB</text>"""
            val doc =
                parseSvg(
                    xml =
                        """<svg xmlns="http://www.w3.org/2000/svg" width="400" height="400">""" +
                            """<defs><path id="baseline" d="M0 50H400"/></defs>$positioned</svg>""",
                )
            val tree =
                ProjectAssembly.pipeline().toCanvas(
                    tree = ProjectAssembly.pipeline().renderTree(document = doc),
                    fit = Affine.identity(),
                )
            val root = assertIs<Container>(value = tree.single())
            val actualText = root.children.filterIsInstance<TextLike>().single()
            assertEquals(
                expected = actualText.nodeId,
                actual = listOf(element = actualText).hitTest(point = Point(x = 75f, y = 50f)),
            )
            assertNull(actual = listOf(element = actualText).hitTest(point = Point(x = 150f, y = 50f)))
        }

    private fun parseSvg(xml: String): SvgDocument =
        SvgParseAssembly
            .parserFactory()
            .create(
                xml = xml,
                strict = false,
                unknown = UnknownPolicy.Drop,
                css = CssPolicy.Inline,
                systemLanguages = listOf(element = SYSTEM_LANGUAGE),
            ).parse()
            .doc
}
