package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Parser coverage for the `<g>` container: recursion into
 * children, `transform`/presentation attributes on the group, nesting,
 * and the self-closing/empty forms.
 */
class GroupParseTest {
    /** @covers SVG11.5.2.01 */
    @Test
    fun `g parses with transform style and children in order`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                <g transform="translate(10)" fill="#f00">
                    <circle r="1"/>
                    <rect width="1" height="1"/>
                </g>
            </svg>""",
                )
            val g =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = Affine.translate(tx = 10f, ty = 0f), actual = g.transform)
            assertEquals<Paint?>(
                expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
                actual = g.style.fill,
            )
            assertEquals(expected = 2, actual = g.children.size)
            assertIs<SvgCircle>(value = g.children[0])
            assertIs<SvgRect>(value = g.children[1])
        }

    /** @covers SVG11.5.2.03 */
    @Test
    fun `nested g parses recursively`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g transform="translate(10)"><g transform="translate(20)"><circle r="1"/></g></g></svg>""",
                )
            val outer =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val inner = assertIs<SvgG>(value = outer.children.single())
            assertEquals(expected = Affine.translate(tx = 20f, ty = 0f), actual = inner.transform)
            assertIs<SvgCircle>(value = inner.children.single())
        }

    @Test
    fun `self-closing and empty g parse with no children`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><g/><g></g></svg>""")
            assertEquals(expected = 2, actual = result.doc.root.children.size)
            assertEquals(expected = 0, actual = assertIs<SvgG>(value = result.doc.root.children[0]).children.size)
            assertEquals(expected = 0, actual = assertIs<SvgG>(value = result.doc.root.children[1]).children.size)
        }

    @Test
    fun `unknown elements inside g are skipped while siblings survive`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><g><foo/><circle r="1"/></g></svg>""")
            val g =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertIs<SvgCircle>(value = g.children.single())
        }

    @Test
    fun `a11y children parse inside g`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><g><title>label</title><circle r="1"/></g></svg>""")
            val g =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 2, actual = g.children.size)
            assertEquals(expected = "label", actual = assertIs<SvgTitle>(value = g.children[0]).text)
            assertIs<SvgCircle>(value = g.children[1])
        }
}
