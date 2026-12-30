package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.style.FontKerning
import com.parsleyj.vektor.core.style.FontStretch
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.FontVariant
import com.parsleyj.vektor.core.style.Style
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The `font` shorthand sets each font property, the ones it doesn't name to their initial value, or none of them. */
class FontShorthandParseTest {
    private val plain =
        Style(
            fontFamily = "x",
            fontSize = 12f,
            fontWeight = 400,
            fontStyle = FontStyle.NORMAL,
            fontVariant = FontVariant.NORMAL,
            fontStretch = FontStretch.Normal,
            fontKerning = FontKerning.AUTO,
        )

    @Test
    fun `a readable value sets every font property`() =
        runTest {
            val expected =
                mapOf(
                    "12px x" to plain,
                    "12PX x" to plain,
                    "normal normal normal normal 12px x" to plain,
                    "12px/1.5 x" to plain,
                    "12px / 14px x" to plain,
                    "12px/normal x" to plain,
                    "20px/1.5 serif" to plain.copy(fontFamily = "serif", fontSize = 20f),
                    "20px/normal serif" to plain.copy(fontFamily = "serif", fontSize = 20f),
                    "20px/150% serif" to plain.copy(fontFamily = "serif", fontSize = 20f),
                    "20px / 24px serif" to plain.copy(fontFamily = "serif", fontSize = 20f),
                    "20px/0 serif" to plain.copy(fontFamily = "serif", fontSize = 20f),
                    "bold 12px x" to plain.copy(fontWeight = 700),
                    "BOLD 12px x" to plain.copy(fontWeight = 700),
                    "300 12px x" to plain.copy(fontWeight = 300),
                    "oblique 12px x" to plain.copy(fontStyle = FontStyle.ITALIC),
                    "italic small-caps bold condensed 16px/2 'A B', serif" to
                        plain.copy(
                            fontFamily = "'A B', serif",
                            fontSize = 16f,
                            fontWeight = 700,
                            fontStyle = FontStyle.ITALIC,
                            fontVariant = FontVariant.SMALL_CAPS,
                            fontStretch = FontStretch.Condensed,
                        ),
                    "condensed 12px bold serif" to plain.copy(fontFamily = "bold serif", fontStretch = FontStretch.Condensed),
                    "1.5em x" to plain.copy(fontSize = 30f),
                    "50% x" to plain.copy(fontSize = 10f),
                    "12px x; font-size: 30px" to plain.copy(fontSize = 30f),
                    "12px x; font-weight: 600" to plain.copy(fontWeight = 600),
                )
            for (entry in expected) {
                assertEquals(Reading(entry.value, emptyList()), readingOf("font: ${entry.key}"), entry.key)
            }
        }

    @Test
    fun `an unreadable value changes nothing and gives one warning`() =
        runTest {
            val unreadable =
                listOf(
                    "12px",
                    "bold x",
                    "italic italic 12px x",
                    "bold 300 12px x",
                    "normal normal normal normal normal 12px x",
                    "75% 12px x",
                    "-5px x",
                    "12px/ ",
                    "1001px",
                    "caption",
                    "",
                )
            for (value in unreadable) {
                val reading = readingOf("font-weight: 200; font: $value")
                assertEquals(Style(fontWeight = 200), reading.style, value)
                assertEquals(1, reading.messages.size, "$value: ${reading.messages}")
                assertTrue(reading.messages.single().startsWith("could not parse font: ${value.trim()};"), reading.messages.single())
            }
        }

    @Test
    fun `an invalid line height leaves the prior font unchanged and gives one warning`() =
        runTest {
            val invalidLineHeights =
                listOf(
                    "20px/garbage serif",
                    "20px/-2 serif",
                    "20px/-10% serif",
                )
            for (value in invalidLineHeights) {
                val reading = readingOf("font-size: 12px; font: $value")
                assertEquals(Style(fontSize = 12f), reading.style, value)
                assertEquals(1, reading.messages.size, "$value: ${reading.messages}")
                assertTrue(
                    reading.messages.single().startsWith("could not parse font: ${value.trim()};"),
                    reading.messages.single(),
                )
            }
        }

    @Test
    fun `inherit unsets every font property`() =
        runTest {
            assertEquals(Reading(Style(), emptyList()), readingOf("font-weight: 200; font-style: italic; font: inherit"))
        }

    @Test
    fun `an important shorthand wins over a later longhand and the attribute is no property`() =
        runTest {
            assertEquals(Reading(plain, emptyList()), readingOf("font: 12px x !important; font-size: 30px"))
            assertEquals(Style(), textOf("""<text font="12px x">a</text>""").style)
        }

    @Test
    fun `a rule with the shorthand sets the size that em is measured with`() =
        runTest {
            val text = textOf("""<text class="a" letter-spacing="2em">a</text>""", rules = ".a { font: 30px x }")
            assertEquals(30f, text.style.fontSize)
            assertEquals(60f, text.style.letterSpacing)
        }

    private data class Reading(
        val style: Style,
        val messages: List<String>,
    )

    private suspend fun readingOf(declarations: String): Reading {
        val result = VektorParser.parse(svg("""<text style="$declarations">a</text>"""))
        return Reading(
            assertIs<SvgText>(
                result.doc.root.children
                    .last(),
            ).style,
            result.issues.map { it.message },
        )
    }

    private suspend fun textOf(
        text: String,
        rules: String = "",
    ): SvgText =
        assertIs<SvgText>(
            VektorParser
                .parse(svg("<style>$rules</style>$text"))
                .doc.root.children
                .last(),
        )

    private fun svg(content: String): String = """<svg xmlns="http://www.w3.org/2000/svg" font-size="20">$content</svg>"""
}
