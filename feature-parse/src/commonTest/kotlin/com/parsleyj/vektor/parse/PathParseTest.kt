package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Wiring coverage for the `<path>` element: the `d` attribute feeds
 * `parseSvgPathData`, an incomplete parse keeps the valid prefix with
 * a warning (SVG §9.5.4), and the shared attribute surface (style,
 * transform) applies.
 */
class PathParseTest {
    @Test
    fun `path element parses d into commands`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><path d="M 0 0 L 10 0 Z"/></svg>""")
            val path =
                assertIs<SvgPath>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected =
                    persistentListOf(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 10f, y = 0f),
                        PathCommand.Close,
                    ),
                actual = path.d.commands,
            )
            assertTrue(actual = result.issues.isEmpty(), message = "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `malformed d keeps the valid prefix and warns`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><path d="M 0 0 L 10 0 L oops"/></svg>""")
            val path =
                assertIs<SvgPath>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(
                expected =
                    persistentListOf<PathCommand>(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 10f, y = 0f),
                    ),
                actual = path.d.commands,
                message = "valid prefix must survive per SVG 9.5.4",
            )
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning && "path data" in it.message },
                message = "expected a path-data warning; got ${result.issues}",
            )
        }

    @Test
    fun `missing d parses to an empty path without warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><path/></svg>""")
            val path =
                assertIs<SvgPath>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = 0, actual = path.d.commands.size)
            assertTrue(actual = result.issues.isEmpty(), message = "missing d is valid; got ${result.issues}")
        }

    @Test
    fun `path takes style and transform attributes`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><path d="M 0 0 L 1 1" fill="none" transform="translate(5)"/></svg>""",
                )
            val path =
                assertIs<SvgPath>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = com.parsleyj.vektor.document.paint.Paint.None, actual = path.style.fill)
            assertEquals(expected = Affine.translate(tx = 5f, ty = 0f), actual = path.transform)
        }

    @Test
    fun `path inside g parses`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><g><path d="M 0 0 H 5"/></g></svg>""")
            val g =
                assertIs<com.parsleyj.vektor.document.model.SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val path = assertIs<SvgPath>(value = g.children.single())
            assertEquals(
                expected =
                    persistentListOf<PathCommand>(
                        PathCommand.MoveTo(x = 0f, y = 0f),
                        PathCommand.LineTo(x = 5f, y = 0f),
                    ),
                actual = path.d.commands,
            )
        }
}
