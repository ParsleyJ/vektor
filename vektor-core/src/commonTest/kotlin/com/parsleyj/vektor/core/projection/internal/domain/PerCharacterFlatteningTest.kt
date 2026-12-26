package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.WritingMode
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
                        SvgTextRun.Text("abc"),
                        SvgTextRun.Tspan(x = 50f, runs = persistentListOf(SvgTextRun.Text("de"))),
                    ),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs
        assertEquals(2, runs.size, "scalar-only content must flatten to whole runs, not characters")
        assertEquals("abc", runs[0].content)
        assertEquals("de", runs[1].content)
        assertEquals(50f, runs[1].x)
    }

    /** @covers SVG11.10.4.02 */
    @Test
    fun `text x list positions each character absolutely`() {
        val text =
            Build.text(
                x = 10f,
                y = 20f,
                runs = persistentListOf(SvgTextRun.Text("abc")),
                xList = persistentListOf(10f, 30f, 55f),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs
        assertEquals(3, runs.size, "a 3-entry x list over 3 characters must emit 3 single-char runs")
        assertEquals(listOf("a", "b", "c"), runs.map { it.content })
        assertEquals(listOf(10f, 30f, 55f), runs.map { it.x })
        runs.forEach { assertNull(it.rotate, "no rotate list → no rotation") }
    }

    /** @covers SVG11.10.5.02 */
    @Test
    fun `x list shorter than content leaves trailing characters flowing`() {
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text("abcd")),
                xList = persistentListOf(10f, 30f),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs
        assertEquals(4, runs.size)
        assertEquals(30f, runs[1].x)
        assertNull(runs[2].x, "characters beyond the list get no absolute reset")
        assertNull(runs[3].x)
    }

    /** @covers SVG11.10.4.04, SVG11.10.5.03 */
    @Test
    fun `rotate last value persists for trailing characters`() {
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text("abcd")),
                rotate = persistentListOf(10f, 20f),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs
        assertEquals(listOf(10f, 20f, 20f, 20f), runs.map { it.rotate }, "rotate persists its LAST value (SVG §10.5)")
    }

    @Test
    fun `dx list distributes per character without persisting`() {
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text("abc")),
                dxList = persistentListOf(5f, 7f),
                rotate = persistentListOf(0f),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs
        assertEquals(listOf(5f, 7f, 0f), runs.map { it.dx }, "dx does NOT persist beyond the list")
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
                        SvgTextRun.Text("ab"),
                        SvgTextRun.Tspan(
                            runs = persistentListOf(SvgTextRun.Text("cd")),
                            xList = persistentListOf(100f, 110f),
                            x = 100f,
                        ),
                        SvgTextRun.Text("e"),
                    ),
                xList = persistentListOf(10f, 20f, 30f, 40f, 50f),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs
        assertEquals(listOf("a", "b", "c", "d", "e"), runs.map { it.content })
        assertEquals(
            listOf(10f, 20f, 100f, 110f, 50f),
            runs.map { it.x },
            "inner tspan x list overrides chars 3-4; the outer list resumes at index 4 for 'e'",
        )
    }

    @Test
    fun `textLength on text engages per-character mode and groups every character`() {
        val text =
            Build.text(
                runs = persistentListOf(SvgTextRun.Text("abc")),
                textLength = Length(150f, LengthUnit.USER),
            )
        val flattened = TextFlattening.flatten(text, doc(text), NoopIssueSink)
        assertEquals(3, flattened.runs.size, "textLength alone must engage per-character mode")
        assertEquals(1, flattened.lengthGroups.size)
        assertEquals(150f, flattened.lengthGroups[0].targetLength)
        assertEquals(List(3) { 0 }, flattened.runs.map { it.lengthGroup }, "every character indexes the element's group")
    }

    /** @covers SVG11.10.5.05 */
    @Test
    fun `tspan textLength opens an innermost group for its own characters only`() {
        val text =
            Build.text(
                runs =
                    persistentListOf(
                        SvgTextRun.Text("ab"),
                        SvgTextRun.Tspan(
                            runs = persistentListOf(SvgTextRun.Text("cd")),
                            textLength = Length(60f, LengthUnit.USER),
                        ),
                        SvgTextRun.Text("e"),
                    ),
                textLength = Length(200f, LengthUnit.USER),
            )
        val flattened = TextFlattening.flatten(text, doc(text), NoopIssueSink)
        assertEquals(2, flattened.lengthGroups.size, "text and tspan each declare a group")
        assertEquals(
            listOf(0, 0, 1, 1, 0),
            flattened.runs.map { it.lengthGroup },
            "the tspan's characters use its innermost group; siblings stay on the text's group",
        )
        assertEquals(60f, flattened.lengthGroups[1].targetLength)
    }

    @Test
    fun `scalar tspan inside per-character mode keeps its reset semantics`() {
        // The rotate list on <text> engages per-character mode; the scalar-x
        // tspan must still absolutely position its FIRST character only.
        val text =
            Build.text(
                runs =
                    persistentListOf(
                        SvgTextRun.Text("ab"),
                        SvgTextRun.Tspan(x = 70f, runs = persistentListOf(SvgTextRun.Text("cd"))),
                    ),
                rotate = persistentListOf(15f),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs
        assertEquals(4, runs.size)
        assertEquals(70f, runs[2].x, "the tspan's scalar x must reset its first character")
        assertNull(runs[3].x, "the tspan's second character flows from the pen")
        assertEquals(List(4) { 15f }, runs.map { it.rotate }, "single rotate value persists across all chars")
    }

    /** @covers SVG11.10.5.02, SVG11.10.5.03 */
    @Test
    fun `a space between two tspans takes a place in every list`() {
        val runs = persistentListOf(line("ab"), SvgTextRun.Text(" "), line("cd"))
        val text =
            Build.text(
                runs = runs,
                dxList = persistentListOf(1f, 2f, 3f, 4f),
                rotate = persistentListOf(10f, 20f, 30f, 40f),
            )
        val placed = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs

        assertEquals(listOf("a", "b", " ", "c", "d"), placed.map { it.content })
        assertEquals(listOf(1f, 2f, 3f, 4f, 0f), placed.map { it.dx })
        assertEquals(listOf(10f, 20f, 30f, 40f, 40f), placed.map { it.rotate })

        val byX = Build.text(runs = runs, xList = persistentListOf(0f, 50f, 100f, 150f))
        val c = TextFlattening.flatten(byX, doc(byX), NoopIssueSink).runs.single { it.content == "c" }

        assertEquals(150f, c.x)
    }

    @Test
    fun `a space between two lines is left out`() {
        val lines =
            persistentListOf(
                line("ab", x = 10f, y = 20f),
                SvgTextRun.Text(" "),
                line("cd", x = 10f, y = 40f),
                SvgTextRun.Text(" "),
                line("ef", y = 60f),
            )
        val horizontal = Build.text(runs = lines)
        val turned = Build.text(runs = lines, rotate = persistentListOf(0f))
        val vertical = Build.text(runs = lines, style = Style(writingMode = WritingMode.VERTICAL_RL))

        assertEquals("abcd ef", contentOf(horizontal))
        assertEquals("abcd ef", contentOf(turned))
        assertEquals("abcdef", contentOf(vertical))
    }

    @Test
    fun `a space inside a piece of text stays`() {
        val runs = persistentListOf(SvgTextRun.Text("ab "), line("cd", x = 10f))

        assertEquals("ab cd", contentOf(Build.text(runs = runs)))
        assertEquals("ab cd", contentOf(Build.text(runs = runs, rotate = persistentListOf(0f))))
        assertEquals("a b", contentOf(Build.text(runs = persistentListOf(SvgTextRun.Text("a b")), xList = persistentListOf(0f, 10f, 20f))))
    }

    @Test
    fun `an empty line keeps its height`() {
        val empty = SvgTextRun.Tspan(x = 0f, dy = 20f, runs = persistentListOf(SvgTextRun.Text(" ")))
        val text =
            Build.text(
                runs = persistentListOf(line("ab", x = 0f), empty, SvgTextRun.Tspan(x = 0f, runs = persistentListOf(line("cd")))),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs

        assertEquals(listOf("ab" to 0f, "" to 20f, "cd" to 0f), runs.map { it.content to it.dy })
    }

    @Test
    fun `dx and dy of the text move its first run`() {
        val text =
            Build.text(
                runs = persistentListOf(line("ab"), SvgTextRun.Text("cd")),
                dxList = persistentListOf(10f),
                dyList = persistentListOf(20f),
            )
        val runs = TextFlattening.flatten(text, doc(text), NoopIssueSink).runs

        assertEquals(listOf(10f, 0f), runs.map { it.dx })
        assertEquals(listOf(20f, 0f), runs.map { it.dy })
    }

    private fun line(
        content: String,
        x: Float? = null,
        y: Float? = null,
    ): SvgTextRun.Tspan = SvgTextRun.Tspan(x = x, y = y, runs = persistentListOf(SvgTextRun.Text(content)))

    private fun contentOf(text: SvgText): String =
        TextFlattening.flatten(text, doc(text), NoopIssueSink).runs.joinToString("") { it.content }

    private fun doc(text: com.parsleyj.vektor.core.model.SvgText) =
        Build.document(Build.svg(viewBox = null, children = persistentListOf(text)))
}
