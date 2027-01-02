package com.parsleyj.vektor.samples.composition

import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.samples.Catalog
import com.parsleyj.vektor.samples.CustomExample
import kotlin.test.Test
import kotlin.test.assertEquals

private const val SLOTS_GROUP: String = "Slots"
private const val SLOT_DEMO_COUNT: Int = 10
private const val FRAME_MILLIS: Long = 16L
private const val FRAMES: Int = 5

/** Every demo of the "Slots" catalog group composes and survives a few frames. */
@OptIn(ExperimentalTestApi::class)
class SlotsCatalogSmokeTest {
    @Test
    fun every_slots_demo_composes() =
        runComposeUiTest {
            val demos =
                Catalog.groups
                    .single { group -> group.name == SLOTS_GROUP }
                    .entries
                    .filterIsInstance<CustomExample>()
            assertEquals(
                expected = SLOT_DEMO_COUNT,
                actual = demos.size,
                message = "the Slots group lists ten custom demos",
            )
            val current = mutableStateOf(value = demos.first())
            val composed = mutableSetOf<CustomExample>()
            // Demos with a heads-up display run a frame loop for ever, so frames are driven by hand.
            mainClock.autoAdvance = false
            setContent {
                key(current.value) {
                    composed.add(element = current.value)
                    current.value.content()
                }
            }
            for (demo in demos) {
                current.value = demo
                repeat(times = FRAMES) { mainClock.advanceTimeBy(milliseconds = FRAME_MILLIS) }
            }
            assertEquals(expected = SLOT_DEMO_COUNT, actual = composed.size, message = "every Slots demo composed")
        }
}
