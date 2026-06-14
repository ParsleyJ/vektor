package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for the `viewBox` attribute on `<svg>`, pinning the
 * behaviour after the read is funneled through `ParseContext.readAttr`
 * (issue #34).
 *
 * Pin set A (behaviour-preserving): a malformed `viewBox` still unsets
 * the field (`null`) and still records exactly one [Severity.Warning]
 * mentioning the attribute name. These pass before the funneling change.
 *
 * Pin set B (canonical phrasing): the warning tail unifies to the
 * `readAttr` phrasing `… ; treating as unset`. RED until the inline
 * `readViewBoxAttr` block is replaced by `readAttr` (current tail is
 * `; dropped`).
 *
 * Pin set C (`inherit` no-warn): `viewBox="inherit"` unsets the field
 * with NO warning. RED until the read short-circuits on `inherit` via
 * `readAttr`.
 */
class ViewBoxParseTest {
    // ---- Pin set A: still warns, same severity / unset fallback ----

    @Test
    fun `malformed viewBox unsets the field and records exactly one warning naming the attribute`() =
        runTest {
            val result = parse("""<svg viewBox="not numbers"><circle r="1"/></svg>""")
            assertNull(result.doc.root.viewBox, "a malformed viewBox must fall back to null")
            assertEquals(
                1,
                result.issues.count { it.severity == Severity.Warning && "viewBox" in it.message },
                "exactly one viewBox warning expected; got ${result.issues}",
            )
            // The valid child must still parse: the read does not derail parsing.
            assertEquals(1, result.doc.root.children.size, "child must still parse; got ${result.issues}")
        }

    // ---- Pin set B: the new canonical phrasing ----

    @Test
    fun `malformed viewBox warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result = parse("""<svg viewBox="not numbers"/>""")
            assertTrue(
                result.issues.any {
                    it.severity == Severity.Warning &&
                        it.message == """could not parse viewBox="not numbers"; treating as unset"""
                },
                "expected the canonical readAttr phrasing for viewBox; got ${result.issues}",
            )
        }

    // ---- Pin set C: inherit short-circuits with no warning ----

    @Test
    fun `viewBox inherit unsets the field without warning`() =
        runTest {
            val result = parse("""<svg viewBox="inherit"/>""")
            assertNull(result.doc.root.viewBox, "inherit must unset viewBox")
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "inherit is legal and must not warn; got ${result.issues}",
            )
        }
}
