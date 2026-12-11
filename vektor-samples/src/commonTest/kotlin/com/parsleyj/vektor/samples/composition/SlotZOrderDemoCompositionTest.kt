package com.parsleyj.vektor.samples.composition

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.samples.SlotZOrderDemo
import kotlin.test.Test

private const val PARSE_TIMEOUT_MS: Long = 5_000

/** The slot Button exists only while the "Slot active" switch is on. */
@OptIn(ExperimentalTestApi::class)
class SlotZOrderDemoCompositionTest {
    @Test
    fun buttonAppearsOnlyWhenSlotIsActive() =
        runComposeUiTest {
            setContent { SlotZOrderDemo() }
            onNodeWithText("Slot button").assertDoesNotExist()
            onNodeWithText("Slot active").performClick()
            waitUntil(timeoutMillis = PARSE_TIMEOUT_MS) {
                onAllNodesWithText("Slot button").fetchSemanticsNodes().isNotEmpty()
            }
        }
}
