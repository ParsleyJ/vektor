package com.parsleyj.vektor.samples.composition

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.samples.App
import kotlin.test.Test

/**
 * Guards the catalog's scroll restoration across navigation: the Navigation 3
 * [androidx.navigation3.ui.NavDisplay] keeps the catalog entry's saveable
 * state (including the LazyColumn scroll position) while a detail screen is
 * on top of the back stack, so returning must NOT reset the list to the top.
 *
 * Scrolls to the last catalog row, opens its detail, navigates back, and
 * asserts the same bottom row is still on screen — if the scroll state were
 * lost, the list would be back at the top and the row not displayed.
 */
@OptIn(ExperimentalTestApi::class)
class CatalogScrollRestorationTest {
    @Test
    fun catalog_scroll_position_survives_detail_roundtrip() =
        runComposeUiTest {
            setContent {
                App()
            }
            waitForIdle()

            // "Debug overlay" is the last row of the last group.
            onNode(matcher = hasScrollAction()).performScrollToNode(matcher = hasText(text = "Debug overlay"))
            waitForIdle()

            onNodeWithText(text = "Debug overlay").performClick()
            waitForIdle()
            // Detail screen is up (its top bar shows the title; the catalog
            // list is out of composition).
            onNodeWithText(text = "‹ Back").assertExists()

            onNodeWithText(text = "‹ Back").performClick()
            waitForIdle()

            // Back on the catalog: the row we scrolled to must still be
            // visible instead of the list having snapped back to the top.
            onNodeWithText(text = "Debug overlay").assertExists()
            onNodeWithText(text = "Welcome").assertDoesNotExist()
        }
}
