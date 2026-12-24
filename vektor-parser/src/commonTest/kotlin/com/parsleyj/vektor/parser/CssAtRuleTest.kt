package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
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
                assertRed("$rule.a{fill:red}")
                assertRed("@media screen{$rule.a{fill:red}}")
            }
            assertRed(".a{fill:red}@import 'a'")
        }

    @Test
    fun `an at-rule with a block ends at its closing brace`() =
        runTest {
            for (rule in listOf("@font-face{font-family:x}", "@keyframes x{from{fill:blue}to{fill:blue}}", "@media print{.a{fill:blue}}")) {
                assertRed("$rule.a{fill:red}")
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
                assertRed(".a{fill:red}$sheet")
            }
            assertRed(".a{fill:red")
            assertRed("@media screen{.a{fill:red}")
            assertRed("@media screen{.a{fill:red")
        }

    @Test
    fun `a brace in quotes is not a brace`() =
        runTest {
            assertRed(".b{font-family:'}'}.a{fill:red}")
            assertRed(".b[title='{']{fill:blue}.a{fill:red}")
            assertRed("@media screen{.b{font-family:'}}'}.a{fill:red}}")
        }

    @Test
    fun `html comment marks around a sheet are skipped`() =
        runTest {
            assertRed("<![CDATA[<!-- .a{fill:red} -->]]>")
            assertRed("<![CDATA[<!--\n.b{fill:blue}\n-->.a{fill:red}]]>")
        }

    private suspend fun assertRed(sheet: String) {
        val result = VektorParser.parse("""<svg><style>$sheet</style><rect class="a"/></svg>""")
        val rect =
            assertIs<SvgRect>(
                result.doc.root.children
                    .single(),
            )
        assertEquals(Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f)), rect.style.fill, sheet)
        assertEquals(emptyList(), result.issues, sheet)
    }
}
