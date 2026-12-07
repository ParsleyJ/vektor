package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.get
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
            assertTrue(matches("""[data-k~="b"]""", "a b c"))
            assertTrue(matches("""[data-k~=b]""", "b"))
            assertFalse(matches("""[data-k~="b"]""", "abc"))
            assertFalse(matches("""[data-k~="b"]""", "a-b"))
        }

    @Test
    fun `tilde equals parses as an operator on the attribute name`() =
        runTest {
            assertTrue(matches("""[a~="v"]""", "x v", attr = "a"))
        }

    @Test
    fun `tilde equals never matches an empty or whitespace value`() =
        runTest {
            assertFalse(matches("""[data-k~=""]""", ""))
            assertFalse(matches("""[data-k~="a b"]""", "a b"))
        }

    @Test
    fun `pipe equals matches the exact value or a dash prefix`() =
        runTest {
            assertTrue(matches("""[data-k|="en"]""", "en"))
            assertTrue(matches("""[data-k|=en]""", "en-US"))
            assertFalse(matches("""[data-k|="en"]""", "english"))
            assertFalse(matches("""[data-k|="en"]""", "fr-en"))
        }

    @Test
    fun `caret equals matches a prefix`() =
        runTest {
            assertTrue(matches("""[data-k^="ph"]""", "photo"))
            assertTrue(matches("""[data-k^=ph]""", "ph"))
            assertFalse(matches("""[data-k^="ph"]""", "aphoto"))
            assertFalse(matches("""[data-k^=""]""", "photo"))
        }

    @Test
    fun `dollar equals matches a suffix`() =
        runTest {
            assertTrue(matches("""[data-k$="to"]""", "photo"))
            assertTrue(matches("""[data-k${'$'}='to']""", "to"))
            assertFalse(matches("""[data-k$="to"]""", "photos"))
            assertFalse(matches("""[data-k$=""]""", "photo"))
        }

    @Test
    fun `star equals matches a substring`() =
        runTest {
            assertTrue(matches("""[data-k*="ot"]""", "photo"))
            assertTrue(matches("""[data-k*=ot]""", "ot"))
            assertFalse(matches("""[data-k*="xy"]""", "photo"))
            assertFalse(matches("""[data-k*=""]""", "photo"))
        }

    @Test
    fun `prefix suffix and substring operators match a value containing whitespace`() =
        runTest {
            assertTrue(matches("""[data-k^="a b"]""", "a bc"))
            assertTrue(matches("""[data-k$="b c"]""", "a b c"))
            assertTrue(matches("""[data-k*="a b"]""", "xa by"))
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
            """<svg><style>rect$selector{fill:red}</style>""" +
                """<rect id="p" width="1" height="1" $attr="$value"/></svg>""",
            css = CssPolicy.Inline,
        )
    return result.doc.get("p", Attributes.Style).fill == Paint.Solid(Color.Resolved(1f, 0f, 0f, 1f))
}
