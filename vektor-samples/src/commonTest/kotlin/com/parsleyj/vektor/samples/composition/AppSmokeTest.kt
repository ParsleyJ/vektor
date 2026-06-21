package com.parsleyj.vektor.samples.composition

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.samples.App
import kotlin.test.Test

/**
 * Smoke test for the demo composable. Mounts `App()` in a headless
 * Compose UI test rule and asserts that the initial composition
 * completes without throwing.
 *
 * This is the first-line guard against missing imports, broken
 * material-theme wiring, or other "the demo app crashes on launch"
 * regressions that the manual per-platform verification (the issue
 * AC list) would otherwise catch much later in the loop.
 */
@OptIn(ExperimentalTestApi::class)
class AppSmokeTest {
    @Test
    fun app_composes_without_crashing() =
        runComposeUiTest {
            setContent {
                App()
            }
            waitForIdle()
        }
}
