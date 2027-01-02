package knotary.architecture

import knotary.buildlogic.rules.Lane
import knotary.buildlogic.rules.knotaryRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PortRulesTest {
    @Test
    fun `TS-02 and TS-07 register separate module and repo contracts`() {
        val rules =
            knotaryRules.values
                .flatten()
                .flatMap { it.sections }
                .flatMap { it.rules }
                .associateBy { it.id }
        val contracts = rules.getValue(key = "TS-02")
        val threading = rules.getValue(key = "TS-07")
        assertEquals(expected = Lane.Module, actual = contracts.lane)
        assertEquals(expected = false, actual = contracts.trigger)
        assertTrue(actual = contracts.statement.single().contains(other = "implementations"))
        assertEquals(expected = Lane.Repo, actual = threading.lane)
        assertEquals(expected = true, actual = threading.trigger)
        assertTrue(actual = threading.statement.single().contains(other = "thread"))
    }
}
