package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Where a rule, an at-rule and a sheet end. */
class CssAtRuleTest {
    @Test
    fun `an at-rule without a block ends at its semicolon`() =
        runTest {
            val rules =
                listOf(
                    "@import url(fonts.css);",
                    "@import url(https://x/css?family=A;B);",
                    "@import 'a;b{c}';",
                    "@charset \"utf-8\";",
                    "@namespace svg url(http://www.w3.org/2000/svg);",
                    "@layer a, b;",
                    "@import 'a';@charset 'b';",
                )
            for (rule in rules) {
                assertRed(sheet = "$rule.a{fill:red}")
                assertRed(sheet = "@media screen{$rule.a{fill:red}}")
            }
            assertRed(sheet = ".a{fill:red}@import 'a'")
        }

    @Test
    fun `an at-rule with a block ends at its closing brace`() =
        runTest {
            for (rule in listOf(
                "@font-face{font-family:x}",
                "@keyframes x{from{fill:blue}to{fill:blue}}",
                "@media print{.a{fill:blue}}",
            )) {
                assertRed(sheet = "$rule.a{fill:red}")
            }
        }

    @Test
    fun `the end of the sheet closes the open blocks`() =
        runTest {
            for (sheet in listOf(
                "@media screen{.a{fill:red}",
                "@media screen{.a{fill:red",
                "@media screen{",
                "@media screen{.a{",
                ".a{fill:red",
                ".a{fill:red;",
            )) {
                assertRed(sheet = ".a{fill:red}$sheet")
            }
            assertRed(sheet = ".a{fill:red")
            assertRed(sheet = "@media screen{.a{fill:red}")
            assertRed(sheet = "@media screen{.a{fill:red")
        }

    @Test
    fun `a brace in quotes is not a brace`() =
        runTest {
            assertRed(sheet = ".b{font-family:'}'}.a{fill:red}")
            assertRed(sheet = ".b[title='{']{fill:blue}.a{fill:red}")
            assertRed(sheet = "@media screen{.b{font-family:'}}'}.a{fill:red}}")
        }

    @Test
    fun `html comment marks around a sheet are skipped`() =
        runTest {
            assertRed(sheet = "<![CDATA[<!-- .a{fill:red} -->]]>")
            assertRed(sheet = "<![CDATA[<!--\n.b{fill:blue}\n-->.a{fill:red}]]>")
        }

    private suspend fun assertRed(sheet: String) {
        val result = VektorParser.parse(xml = """<svg><style>$sheet</style><rect class="a"/></svg>""")
        val rect =
            assertIs<SvgRect>(
                value =
                    result.doc.root.children
                        .single(),
            )
        assertEquals(
            expected = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)),
            actual = rect.style.fill,
            message = sheet,
        )
        assertEquals(expected = emptyList(), actual = result.issues, message = sheet)
    }
}
