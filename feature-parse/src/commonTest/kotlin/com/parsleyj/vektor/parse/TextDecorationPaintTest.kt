package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.TextLinePaint
import com.parsleyj.vektor.scene.projection.forEachNode
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Each line of a `text-decoration` has the paints of the element that declares it.
 *
 * @covers SVG11.10.12.02
 */
class TextDecorationPaintTest {
    @Test
    fun `a line keeps the paints of the element that declares it`() =
        checkLines(
            content = """<text text-decoration="underline" fill="#ff0000">A<tspan fill="#0000ff">B</tspan></text>""",
            "A: underline #ff0000",
            "B: underline #ff0000",
        )

    @Test
    fun `lines of several elements add up`() =
        checkLines(
            content = """<text text-decoration="underline" fill="#ff0000">A<tspan fill="#0000ff" text-decoration="overline line-through">B</tspan></text>""",
            "A: underline #ff0000",
            "B: underline #ff0000, overline #0000ff, line-through #0000ff",
        )

    @Test
    fun `the nearest element that declares a line paints it`() =
        checkLines(
            content = """<text text-decoration="line-through" fill="#ff0000"><tspan fill="#0000ff" text-decoration="line-through">A<tspan
                fill="#00ff00">B</tspan></tspan></text>""",
            "A: line-through #0000ff",
            "B: line-through #0000ff",
        )

    @Test
    fun `none on a part does not end the line of the text around it`() =
        checkLines(
            content = """<text text-decoration="underline" fill="#ff0000">A<tspan fill="#0000ff" text-decoration="none">B</tspan></text>""",
            "A: underline #ff0000",
            "B: underline #ff0000",
        )

    @Test
    fun `a group around the text paints its line`() =
        checkLines(
            content = """<g text-decoration="underline" fill="#00ff00"><g><text fill="#ff0000">A</text></g></g>
                <g text-decoration="underline" fill="#00ff00"><text fill="#ff0000" text-decoration="overline">B</text></g>""",
            "A: underline #00ff00",
            "B: underline #00ff00, overline #ff0000",
        )

    @Test
    fun `a line has the outline and the colour keyword of its element`() =
        checkLines(
            content = """<text text-decoration="underline" fill="none" stroke="#ff0000" stroke-width="2">A<tspan fill="#0000ff"
                stroke="none">B</tspan></text>
                <text text-decoration="underline" fill="currentColor" color="#ff0000">C<tspan color="#0000ff">D</tspan></text>""",
            "A: underline none outline #ff0000 2",
            "B: underline none outline #ff0000 2",
            "C: underline #ff0000",
            "D: underline #ff0000",
        )

    @Test
    fun `a line in a copy and in a marker has the paint of the place`() =
        checkLines(
            content = """<defs><text id="t" text-decoration="underline" fill="context-fill">A<tspan fill="#0000ff">B</tspan></text>
                <marker id="m"><text text-decoration="underline" fill="context-stroke">C<tspan fill="#0000ff">D</tspan></text></marker></defs>
                <use href="#t" fill="#ff0000"/>
                <path d="M0 0L9 9" stroke="#00ff00" marker-end="url(#m)"/>""",
            "A: underline #ff0000",
            "B: underline #ff0000",
            "C: underline #00ff00",
            "D: underline #00ff00",
        )

    @Test
    fun `a line around a copy is painted by the element that declares it`() =
        checkLines(
            content = """<defs><text id="t" fill="#0000ff">A</text><g id="g" fill="#0000ff"><text>B</text></g>
                <symbol id="s"><text fill="#0000ff" text-decoration="overline">C</text></symbol></defs>
                <use href="#t" text-decoration="underline" fill="#ff0000"/>
                <use href="#g" text-decoration="underline" fill="#ff0000"/>
                <g text-decoration="underline" fill="#00ff00"><use href="#s" fill="#ff0000"/><use href="#t" fill="#ff0000"/></g>""",
            "A: underline #ff0000",
            "B: underline #ff0000",
            "C: underline #00ff00, overline #0000ff",
            "A: underline #00ff00",
        )

    @Test
    fun `an outline of a line makes room in the bounds`() =
        runTest {
            val wide =
                texts(
                    content = """<text text-decoration="underline" stroke="red" stroke-width="20">A<tspan stroke="none">B</tspan></text>""",
                )
            val narrow =
                texts(
                    content = """<g text-decoration="underline" stroke="red" stroke-width="20"><text stroke="none">AB</text></g>""",
                )

            assertEquals(
                expected = rounded(box = wide.single().localBounds),
                actual = rounded(box = narrow.single().localBounds),
            )
        }

    private fun checkLines(
        content: String,
        vararg expected: String,
    ) = runTest {
        val runs = texts(content = content).flatMap { it.runs }
        assertEquals(
            expected = expected.toList(),
            actual =
                runs.map { run ->
                    val lines = run.style.textDecoration
                    val named =
                        listOfNotNull(
                            lines.underline?.let { "underline ${describe(paint = it)}" },
                            lines.overline?.let { "overline ${describe(paint = it)}" },
                            lines.lineThrough?.let { "line-through ${describe(paint = it)}" },
                        )
                    "${run.content}: ${named.joinToString()}"
                },
        )
    }

    private suspend fun texts(content: String): List<TextLike> {
        val found = mutableListOf<TextLike>()
        val doc = VektorParser.parse(xml = """<svg viewBox="0 0 100 100">$content</svg>""").doc
        ProjectAssembly.pipeline().renderTree(document = doc).forEachNode(descendMaskContent = true) { node ->
            (node as? TextLike)?.let { found += it }
        }
        return found
    }
}

private fun describe(paint: TextLinePaint): String {
    val outline =
        paint.stroke
            ?.let {
                " outline ${describe(paint = it.paint)} ${it.width.toString().removeSuffix(suffix = ".0")}"
            }.orEmpty()
    return describe(paint = paint.fill) + outline
}

private fun describe(paint: ResolvedPaint): String =
    when (paint) {
        ResolvedPaint.None -> {
            "none"
        }

        is ResolvedPaint.Solid -> {
            "#" +
                listOf(paint.color.r, paint.color.g, paint.color.b).joinToString(separator = "") {
                    (it * 255).toInt().toString(radix = 16).padStart(length = 2, padChar = '0')
                }
        }

        is ResolvedPaint.Linear,
        is ResolvedPaint.Radial,
        is ResolvedPaint.Pattern,
        -> {
            paint::class.simpleName.orEmpty()
        }
    }

private fun rounded(box: Rect): List<Int> = listOf(box.x, box.y, box.width, box.height).map { it.toInt() }
