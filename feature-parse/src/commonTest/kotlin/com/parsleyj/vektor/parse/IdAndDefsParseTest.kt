package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for the batch foundation: the `id=` attribute on
 * every element kind and the `<defs>` definitional container.
 */
class IdAndDefsParseTest {
    /** @covers SVG11.5.2.02 */
    @Test
    fun `id attribute parses on shapes and containers`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g id="grp"><rect id="r" width="1" height="1"/></g><circle id="c" r="1"/></svg>""",
                )
            val g = assertIs<SvgG>(value = result.doc.root.children[0])
            assertEquals(expected = "grp", actual = g.id)
            assertEquals(expected = "r", actual = assertIs<SvgRect>(value = g.children.single()).id)
            assertEquals(expected = "c", actual = assertIs<SvgCircle>(value = result.doc.root.children[1]).id)
            assertTrue(actual = result.issues.isEmpty(), message = "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `getElementById resolves parsed ids`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect id="target" width="2" height="1"/></svg>""")
            assertEquals(
                expected = 2f,
                actual = assertIs<SvgRect>(value = result.doc.getElementById(svgId = "target")).width,
            )
        }

    @Test
    fun `defs parses to a definitional container`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><defs><circle id="dot" cx="1" cy="1" r="1"/></defs></svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertIs<SvgCircle>(value = defs.children.single())
            assertIs<SvgCircle>(value = result.doc.getElementById(svgId = "dot"))
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }
}
