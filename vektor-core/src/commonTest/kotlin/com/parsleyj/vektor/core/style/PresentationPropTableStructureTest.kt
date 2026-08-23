package com.parsleyj.vektor.core.style

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * AC4 — row/field bijection for [presentationProps]: the descriptor table
 * must have exactly one row per [Style] constructor parameter, no more and
 * no fewer, with unique CSS names.
 */
class PresentationPropTableStructureTest {
    @Test
    fun `table has exactly 51 rows with unique css names`() {
        assertEquals(51, presentationProps.size, "the table must carry exactly one row per Style field (51)")
        assertEquals(
            51,
            presentationProps.map { it.cssName }.distinct().size,
            "every row's css name must be unique — no property described twice",
        )
    }

    @Test
    fun `every field is reachable through exactly one row's get-lens`() {
        val fixture = PresentationPropertyFixtures.style
        val expected = PresentationPropertyFixtures.valuesByCssName

        assertEquals(
            expected.keys,
            presentationProps.map { it.cssName }.toSet(),
            "the table's css names must match the full 51-field set exactly (no missing, no extra)",
        )

        for (row in presentationProps) {
            assertEquals(
                expected[row.cssName],
                row.get(fixture),
                "row '${row.cssName}' must read back the fixture's own value for its field, not another row's",
            )
        }
    }
}
