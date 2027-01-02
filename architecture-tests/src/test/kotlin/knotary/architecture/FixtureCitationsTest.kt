package knotary.architecture

import knotary.buildlogic.rules.knotaryPrefixes
import kotlin.test.Test
import kotlin.test.assertEquals

/** FV-04: fixtures in Knotary's own tests use IDs that `RulebookIntegrityTest` cannot read as citations. */
class FixtureCitationsTest {
    @Test
    fun `FV-04 no fixture ID is read as a citation`() {
        val root = locateRepoRoot()
        assumeKnotaryRepository(root = root)
        val rules = RulebookIntegrityTest()
        val fixtureCitations =
            rules
                .citations(files = rules.checks())
                .filter { citation -> citation.id.substringBefore(delimiter = '-') !in knotaryPrefixes }
                .filterNot { citation -> "/architecture/project/" in citation.file.invariantSeparatorsPath }
                .map { citation ->
                    "${citation.file.relativeTo(base = root).invariantSeparatorsPath}: ${citation.id}"
                }.distinct()

        assertEquals(expected = emptyList(), actual = fixtureCitations)
    }
}
