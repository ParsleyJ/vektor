package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The CSS Selectors attribute operators `~=`, `|=`, `^=`, `$=` and `*=`
 * match on whitespace-separated words, dash-prefixed languages, prefixes,
 * suffixes and substrings of the attribute value.
 */
class CssAttributeOperatorSelectorTest {
    @Test
    fun `tilde equals matches a whitespace separated word`() =
        runTest {
            assertTrue(actual = matches(selector = """[data-k~="b"]""", value = "a b c"))
            assertTrue(actual = matches(selector = """[data-k~=b]""", value = "b"))
            assertFalse(actual = matches(selector = """[data-k~="b"]""", value = "abc"))
            assertFalse(actual = matches(selector = """[data-k~="b"]""", value = "a-b"))
        }

    @Test
    fun `tilde equals parses as an operator on the attribute name`() =
        runTest {
            assertTrue(actual = matches(selector = """[a~="v"]""", value = "x v", attr = "a"))
        }

    @Test
    fun `tilde equals never matches an empty or whitespace value`() =
        runTest {
            assertFalse(actual = matches(selector = """[data-k~=""]""", value = ""))
            assertFalse(actual = matches(selector = """[data-k~="a b"]""", value = "a b"))
        }

    @Test
    fun `pipe equals matches the exact value or a dash prefix`() =
        runTest {
            assertTrue(actual = matches(selector = """[data-k|="en"]""", value = "en"))
            assertTrue(actual = matches(selector = """[data-k|=en]""", value = "en-US"))
            assertFalse(actual = matches(selector = """[data-k|="en"]""", value = "english"))
            assertFalse(actual = matches(selector = """[data-k|="en"]""", value = "fr-en"))
        }

    @Test
    fun `caret equals matches a prefix`() =
        runTest {
            assertTrue(actual = matches(selector = """[data-k^="im"]""", value = "image"))
            assertTrue(actual = matches(selector = """[data-k^=im]""", value = "im"))
            assertFalse(actual = matches(selector = """[data-k^="im"]""", value = "aimage"))
            assertFalse(actual = matches(selector = """[data-k^=""]""", value = "image"))
        }

    @Test
    fun `dollar equals matches a suffix`() =
        runTest {
            assertTrue(actual = matches(selector = """[data-k$="ge"]""", value = "image"))
            assertTrue(actual = matches(selector = """[data-k${'$'}='ge']""", value = "ge"))
            assertFalse(actual = matches(selector = """[data-k$="ge"]""", value = "images"))
            assertFalse(actual = matches(selector = """[data-k$=""]""", value = "image"))
        }

    @Test
    fun `star equals matches a substring`() =
        runTest {
            assertTrue(actual = matches(selector = """[data-k*="ag"]""", value = "image"))
            assertTrue(actual = matches(selector = """[data-k*=ag]""", value = "ag"))
            assertFalse(actual = matches(selector = """[data-k*="xy"]""", value = "image"))
            assertFalse(actual = matches(selector = """[data-k*=""]""", value = "image"))
        }

    @Test
    fun `prefix suffix and substring operators match a value containing whitespace`() =
        runTest {
            assertTrue(actual = matches(selector = """[data-k^="a b"]""", value = "a bc"))
            assertTrue(actual = matches(selector = """[data-k$="b c"]""", value = "a b c"))
            assertTrue(actual = matches(selector = """[data-k*="a b"]""", value = "xa by"))
        }
}

/** Whether `rect<selector>` styles a rect whose [attr] is [value]. */
private suspend fun matches(
    selector: String,
    value: String,
    attr: String = "data-k",
): Boolean {
    val result =
        VektorParser.parse(
            xml =
                """<svg><style>rect$selector{fill:red}</style>""" +
                    """<rect id="p" width="1" height="1" $attr="$value"/></svg>""",
            css = CssPolicy.Inline,
        )
    return result.doc.get(svgId = "p", attr = Attributes.Style).fill ==
        Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
}
