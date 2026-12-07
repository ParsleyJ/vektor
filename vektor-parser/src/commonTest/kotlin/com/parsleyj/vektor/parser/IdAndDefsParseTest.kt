package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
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
                    """<svg><g id="grp"><rect id="r" width="1" height="1"/></g><circle id="c" r="1"/></svg>""",
                )
            val g = assertIs<SvgG>(result.doc.root.children[0])
            assertEquals("grp", g.id)
            assertEquals("r", assertIs<SvgRect>(g.children.single()).id)
            assertEquals("c", assertIs<SvgCircle>(result.doc.root.children[1]).id)
            assertTrue(result.issues.isEmpty(), "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `getElementById resolves parsed ids`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect id="target" width="2" height="1"/></svg>""")
            assertEquals(2f, assertIs<SvgRect>(result.doc.getElementById("target")).width)
        }

    @Test
    fun `defs parses to a definitional container`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><defs><circle id="dot" cx="1" cy="1" r="1"/></defs></svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    result.doc.root.children
                        .single(),
                )
            assertIs<SvgCircle>(defs.children.single())
            assertIs<SvgCircle>(result.doc.getElementById("dot"))
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }
}
