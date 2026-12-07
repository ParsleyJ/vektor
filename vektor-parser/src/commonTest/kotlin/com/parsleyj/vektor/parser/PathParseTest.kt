package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.path.PathCommand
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
            val result = VektorParser.parse("""<svg><path d="M 0 0 L 10 0 Z"/></svg>""")
            val path =
                assertIs<SvgPath>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(
                persistentListOf(
                    PathCommand.MoveTo(0f, 0f),
                    PathCommand.LineTo(10f, 0f),
                    PathCommand.Close,
                ),
                path.d.commands,
            )
            assertTrue(result.issues.isEmpty(), "clean parse must not warn; got ${result.issues}")
        }

    @Test
    fun `malformed d keeps the valid prefix and warns`() =
        runTest {
            val result = VektorParser.parse("""<svg><path d="M 0 0 L 10 0 L oops"/></svg>""")
            val path =
                assertIs<SvgPath>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(
                persistentListOf<PathCommand>(
                    PathCommand.MoveTo(0f, 0f),
                    PathCommand.LineTo(10f, 0f),
                ),
                path.d.commands,
                "valid prefix must survive per SVG 9.5.4",
            )
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "path data" in it.message },
                "expected a path-data warning; got ${result.issues}",
            )
        }

    @Test
    fun `missing d parses to an empty path without warning`() =
        runTest {
            val result = VektorParser.parse("""<svg><path/></svg>""")
            val path =
                assertIs<SvgPath>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(0, path.d.commands.size)
            assertTrue(result.issues.isEmpty(), "missing d is valid; got ${result.issues}")
        }

    @Test
    fun `path takes style and transform attributes`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><path d="M 0 0 L 1 1" fill="none" transform="translate(5)"/></svg>""",
                )
            val path =
                assertIs<SvgPath>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(com.parsleyj.vektor.core.paint.Paint.None, path.style.fill)
            assertEquals(Affine.translate(5f, 0f), path.transform)
        }

    @Test
    fun `path inside g parses`() =
        runTest {
            val result = VektorParser.parse("""<svg><g><path d="M 0 0 H 5"/></g></svg>""")
            val g =
                assertIs<com.parsleyj.vektor.core.model.SvgG>(
                    result.doc.root.children
                        .single(),
                )
            val path = assertIs<SvgPath>(g.children.single())
            assertEquals(
                persistentListOf<PathCommand>(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(5f, 0f)),
                path.d.commands,
            )
        }
}
