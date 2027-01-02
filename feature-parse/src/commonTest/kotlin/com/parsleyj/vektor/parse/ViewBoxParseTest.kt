package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for the `viewBox` attribute on `<svg>`, pinning the
 * behaviour after the read is funneled through `ParseContext.readAttr`.
 *
 * Pin set A (behaviour-preserving): a malformed `viewBox` still unsets
 * the field (`null`) and still records exactly one [Severity.Warning]
 * mentioning the attribute name. These pass before the funneling change.
 *
 * Pin set B (canonical phrasing): the warning tail unifies to the
 * `readAttr` phrasing `… ; treating as unset`, replacing the older
 * `; dropped` tail of the inline `readViewBoxAttr` block.
 *
 * Pin set C (`inherit` no-warn): `viewBox="inherit"` unsets the field
 * with NO warning, because the read short-circuits on `inherit` via
 * `readAttr`.
 */
class ViewBoxParseTest {
    // ---- Pin set A: still warns, same severity / unset fallback ----

    @Test
    fun `malformed viewBox unsets the field and records exactly one warning naming the attribute`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg viewBox="not numbers"><circle r="1"/></svg>""")
            assertNull(actual = result.doc.root.viewBox, message = "a malformed viewBox must fall back to null")
            assertEquals(
                expected = 1,
                actual = result.issues.count { it.severity == Severity.Warning && "viewBox" in it.message },
                message = "exactly one viewBox warning expected; got ${result.issues}",
            )
            // The valid child must still parse: the read does not derail parsing.
            assertEquals(
                expected = 1,
                actual = result.doc.root.children.size,
                message = "child must still parse; got ${result.issues}",
            )
        }

    // ---- Pin set B: the new canonical phrasing ----

    @Test
    fun `malformed viewBox warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg viewBox="not numbers"/>""")
            assertTrue(
                actual =
                    result.issues.any {
                        it.severity == Severity.Warning &&
                            it.message == """could not parse viewBox="not numbers"; treating as unset"""
                    },
                message = "expected the canonical readAttr phrasing for viewBox; got ${result.issues}",
            )
        }

    // ---- Pin set C: inherit short-circuits with no warning ----

    @Test
    fun `viewBox inherit unsets the field without warning`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg viewBox="inherit"/>""")
            assertNull(actual = result.doc.root.viewBox, message = "inherit must unset viewBox")
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "inherit is legal and must not warn; got ${result.issues}",
            )
        }
}
