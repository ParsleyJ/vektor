package com.parsleyj.vektor.perf

import com.parsleyj.vektor.feature.display.domain.spliceSlots
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

class SpliceChecksumTest {
    private val deepPath: SpliceCase =
        runBlocking { slotCases() }.single { case -> case.name == "splice/one-path/deep-w2-d7" }

    @Test
    fun `checksum is the same for an independently generated case`() {
        // Node ids are minted per parse; the checksum must not depend on them.
        val again = runBlocking { slotCases() }.single { case -> case.name == deepPath.name }
        assertEquals(checksum(deepPath), checksum(again))
    }

    @Test
    fun `corrupting one deep frame changes the checksum`() {
        val spliced = deepPath.canvasTree.spliceSlots(deepPath.slots, fit = deepPath.fit)
        val marker = deepPath.slots.single().markerId
        val frame = spliced.frames[marker].let(::assertNotNull)
        val corrupted = spliced.copy(frames = spliced.frames + (marker to frame.copy(f = frame.f + 1f)))
        assertNotEquals(
            spliceChecksum(spliced, deepPath.slots, deepPath.labels),
            spliceChecksum(corrupted, deepPath.slots, deepPath.labels),
        )
    }

    private fun checksum(case: SpliceCase): Long =
        spliceChecksum(case.canvasTree.spliceSlots(case.slots, fit = case.fit), case.slots, case.labels)
}
