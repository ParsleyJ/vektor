package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.WritingMode
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Unit contracts for the per-character flattening mode of
 * [TextFlattening.flatten]: coordinate-list splitting,
 * innermost-wins lookup, rotate last-value persistence, and the whole-run
 * fast path when no list engages.
 */
class PerCharacterFlatteningTest {
    @Test
    fun `no lists anywhere keeps whole-run flattening`() {
        val text =
            Build.text(
                x = 10f,
                y = 20f,
                runs =
                    persistentListOf(
                        SvgTextRun.Text(content = "office AV 😀 e\u0301"),
                        SvgTextRun.Tspan(x = 50f, runs = persistentListOf(SvgTextRun.Text(content = "de"))),
                    ),
            )
        val runs = TextFlattening.flatten(text = text, doc = doc(text = text), onIssue = NoopIssueSink).runs
        assertEquals(
            expected = 2,
            actual = runs.size,
            message = "scalar-only content must flatten to whole runs, not characters",
        )
        assertEquals(expected = "office AV 😀 e\u0301", actual = runs[0].content)
        assertEquals(expected = "de", actual = runs[1].content)
        assertEquals(expected = 50f, actual = runs[1].x)
    }

    /** @covers SVG11.10.4.02 */
    @Test
    fun `text x list positions each character absolutely`() {
        val text =
            Build.text(
                x = 10f,
                y = 20f,
                runs = persistentListOf(SvgTextRun.Text(content = "abc")),
                xList = persistentListOf(10f, 30f, 55f),
            )
        val runs = flatten(text = text).runs
        assertEquals(
            expected = 3,
            actual = runs.size,
            message = "a 3-entry x list over 3 characters must emit 3 single-char runs",
        )
        assertEquals(expected = listOf("a", "b", "c"), actual = runs.map { it.content })
        assertEquals(expected = listOf(10f, 30f, 55f), actual = runs.map { it.x })
        runs.forEach { assertNull(actual = it.rotate, message = "no rotate list → no rotation") }
    }

    /** @covers SVG11.10.5.02 */
    @Test
    fun `x list shorter than content leaves trailing characters flowing`() {
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text(content = "abcd")),
                xList = persistentListOf(10f, 30f),
            )
        val runs = flatten(text = text).runs
        assertEquals(expected = 4, actual = runs.size)
        assertEquals(expected = 30f, actual = runs[1].x)
        assertNull(actual = runs[2].x, message = "characters beyond the list get no absolute reset")
        assertNull(actual = runs[3].x)
    }

    /** @covers SVG11.10.4.04, SVG11.10.5.03 */
    @Test
    fun `rotate last value persists for trailing characters`() {
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text(content = "abcd")),
                rotate = persistentListOf(10f, 20f),
            )
        val runs = flatten(text = text).runs
        assertEquals(
            expected = listOf(10f, 20f, 20f, 20f),
            actual =
                runs.map {
                    it.rotate
                },
            message = "rotate persists its LAST value (SVG §10.5)",
        )
    }

    @Test
    fun `dx list distributes per character without persisting`() {
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text(content = "abc")),
                dxList = persistentListOf(5f, 7f),
                rotate = persistentListOf(0f),
            )
        val runs = flatten(text = text).runs
        assertEquals(
            expected = listOf(5f, 7f, 0f),
            actual =
                runs.map {
                    it.dx
                },
            message = "dx does NOT persist beyond the list",
        )
    }

    @Test
    fun `nested tspan list wins over the outer text list for its characters`() {
        // text x list covers 5 chars; the tspan (chars 3..4 in document order)
        // declares its own 2-entry x list, which must win for its characters
        // while the outer counter still advances past them.
        val text =
            Build.text(
                runs =
                    persistentListOf(
                        SvgTextRun.Text(content = "ab"),
                        SvgTextRun.Tspan(
                            runs = persistentListOf(SvgTextRun.Text(content = "cd")),
                            xList = persistentListOf(100f, 110f),
                            x = 100f,
                        ),
                        SvgTextRun.Text(content = "e"),
                    ),
                xList = persistentListOf(10f, 20f, 30f, 40f, 50f),
            )
        val runs = flatten(text = text).runs
        assertEquals(expected = listOf("a", "b", "c", "d", "e"), actual = runs.map { it.content })
        assertEquals(
            expected = listOf(10f, 20f, 100f, 110f, 50f),
            actual = runs.map { it.x },
            message = "inner tspan x list overrides chars 3-4; the outer list resumes at index 4 for 'e'",
        )
    }

    @Test
    fun `textLength on text engages per-character mode and groups every character`() {
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text(content = "abc")),
                textLength = Length(value = 150f, unit = LengthUnit.USER),
            )
        val flattened = flatten(text = text)
        assertEquals(
            expected = 3,
            actual = flattened.runs.size,
            message = "textLength alone must engage per-character mode",
        )
        assertEquals(expected = 1, actual = flattened.lengthGroups.size)
        assertEquals(expected = 150f, actual = flattened.lengthGroups[0].targetLength)
        assertEquals(
            expected =
                List(size = 3) {
                    0
                },
            actual = flattened.runs.map { it.lengthGroup },
            message = "every character indexes the element's group",
        )
    }

    /** @covers SVG11.10.5.05 */
    @Test
    fun `tspan textLength opens an innermost group for its own characters only`() {
        val text =
            Build.text(
                runs =
                    persistentListOf(
                        SvgTextRun.Text(content = "ab"),
                        SvgTextRun.Tspan(
                            runs = persistentListOf(SvgTextRun.Text(content = "cd")),
                            textLength = Length(value = 60f, unit = LengthUnit.USER),
                        ),
                        SvgTextRun.Text(content = "e"),
                    ),
                textLength = Length(value = 200f, unit = LengthUnit.USER),
            )
        val flattened = flatten(text = text)
        assertEquals(
            expected = 2,
            actual = flattened.lengthGroups.size,
            message = "text and tspan each declare a group",
        )
        assertEquals(
            expected = listOf(0, 0, 1, 1, 0),
            actual = flattened.runs.map { it.lengthGroup },
            message = "the tspan's characters use its innermost group; siblings stay on the text's group",
        )
        assertEquals(expected = 60f, actual = flattened.lengthGroups[1].targetLength)
    }

    @Test
    fun `scalar tspan inside per-character mode keeps its reset semantics`() {
        // The rotate list on <text> engages per-character mode; the scalar-x
        // tspan must still absolutely position its FIRST character only.
        val text =
            Build.text(
                runs =
                    persistentListOf(
                        SvgTextRun.Text(content = "ab"),
                        SvgTextRun.Tspan(x = 70f, runs = persistentListOf(SvgTextRun.Text(content = "cd"))),
                    ),
                rotate = persistentListOf(15f),
            )
        val runs = flatten(text = text).runs
        assertEquals(expected = 4, actual = runs.size)
        assertEquals(
            expected = 70f,
            actual = runs[2].x,
            message = "the tspan's scalar x must reset its first character",
        )
        assertNull(actual = runs[3].x, message = "the tspan's second character flows from the pen")
        assertEquals(
            expected =
                List(size = 4) {
                    15f
                },
            actual = runs.map { it.rotate },
            message = "single rotate value persists across all chars",
        )
    }

    /** @covers SVG11.10.5.02, SVG11.10.5.03 */
    @Test
    fun `a space between two tspans takes a place in every list`() {
        val runs = persistentListOf(line(content = "ab"), SvgTextRun.Text(content = " "), line(content = "cd"))
        val text =
            Build.text(
                runs = runs,
                dxList = persistentListOf(1f, 2f, 3f, 4f),
                rotate = persistentListOf(10f, 20f, 30f, 40f),
            )
        val placed = flatten(text = text).runs

        assertEquals(expected = listOf("a", "b", " ", "c", "d"), actual = placed.map { it.content })
        assertEquals(expected = listOf(1f, 2f, 3f, 4f, 0f), actual = placed.map { it.dx })
        assertEquals(expected = listOf(10f, 20f, 30f, 40f, 40f), actual = placed.map { it.rotate })

        val byX = Build.text(runs = runs, xList = persistentListOf(0f, 50f, 100f, 150f))
        val c = flatten(text = byX).runs.single { it.content == "c" }

        assertEquals(expected = 150f, actual = c.x)
    }

    @Test
    fun `a space between two lines is left out`() {
        val lines =
            persistentListOf(
                line(content = "ab", x = 10f, y = 20f),
                SvgTextRun.Text(content = " "),
                line(content = "cd", x = 10f, y = 40f),
                SvgTextRun.Text(content = " "),
                line(content = "ef", y = 60f),
            )
        val horizontal = Build.text(runs = lines)
        val turned = Build.text(runs = lines, rotate = persistentListOf(0f))
        val vertical = Build.text(runs = lines, style = Style(writingMode = WritingMode.VERTICAL_RL))

        assertEquals(expected = "abcd ef", actual = contentOf(text = horizontal))
        assertEquals(expected = "abcd ef", actual = contentOf(text = turned))
        assertEquals(expected = "abcdef", actual = contentOf(text = vertical))
    }

    @Test
    fun `a space inside a piece of text stays`() {
        val runs = persistentListOf(SvgTextRun.Text(content = "ab "), line(content = "cd", x = 10f))

        assertEquals(expected = "ab cd", actual = contentOf(text = Build.text(runs = runs)))
        assertEquals(
            expected = "ab cd",
            actual = contentOf(text = Build.text(runs = runs, rotate = persistentListOf(0f))),
        )
        assertEquals(
            expected = "a b",
            actual =
                contentOf(
                    text =
                        Build.text(
                            runs = persistentListOf(SvgTextRun.Text(content = "a b")),
                            xList = persistentListOf(0f, 10f, 20f),
                        ),
                ),
        )
    }

    @Test
    fun `an empty line keeps its height`() {
        val empty = SvgTextRun.Tspan(x = 0f, dy = 20f, runs = persistentListOf(SvgTextRun.Text(content = " ")))
        val text =
            Build.text(
                runs =
                    persistentListOf(
                        line(content = "ab", x = 0f),
                        empty,
                        SvgTextRun.Tspan(x = 0f, runs = persistentListOf(line(content = "cd"))),
                    ),
            )
        val runs = flatten(text = text).runs

        assertEquals(expected = listOf("ab" to 0f, "" to 20f, "cd" to 0f), actual = runs.map { it.content to it.dy })
    }

    @Test
    fun `dx and dy of the text move its first run`() {
        val text =
            Build.text(
                runs = persistentListOf(line(content = "ab"), SvgTextRun.Text(content = "cd")),
                dxList = persistentListOf(10f),
                dyList = persistentListOf(20f),
            )
        val runs = flatten(text = text).runs

        assertEquals(expected = listOf(10f, 0f), actual = runs.map { it.dx })
        assertEquals(expected = listOf(20f, 0f), actual = runs.map { it.dy })
    }

    private fun line(
        content: String,
        x: Float? = null,
        y: Float? = null,
    ): SvgTextRun.Tspan = SvgTextRun.Tspan(x = x, y = y, runs = persistentListOf(SvgTextRun.Text(content = content)))

    private fun contentOf(text: SvgText): String = flatten(text = text).runs.joinToString(separator = "") { it.content }

    private fun flatten(text: SvgText) =
        TextFlattening.flatten(text = text, doc = doc(text = text), onIssue = NoopIssueSink)

    private fun doc(text: SvgText) = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(text)))
}
