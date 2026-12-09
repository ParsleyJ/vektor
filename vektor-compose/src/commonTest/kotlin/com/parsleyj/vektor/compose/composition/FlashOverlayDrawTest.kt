package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.DebugOverlay
import com.parsleyj.vektor.compose.FlashConfig
import com.parsleyj.vektor.compose.SlotInfo
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.slotResolver
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import kotlin.test.Test

/**
 * Compose UI smoke tests for the recomposition-flash overlay draw path (issue #159).
 *
 * Each test asserts that mounting [Vektor] with [DebugOverlay.flash] set to a
 * non-null [FlashConfig] COMPOSES AND IDLES WITHOUT THROWING.
 *
 * The flash [LaunchedEffect] + frame-clock loop MUST idle when nothing is fading
 * (no [flashStarts] entries) so that [waitForIdle] terminates. Any regression that
 * wedges the loop or crashes on first-frame flash-all will fail these tests.
 *
 * **First-frame flash behaviour:**
 * On the first mount, [prevSnapshot] is empty, so [flashDiff] returns all node
 * ids and every node flashes at full alpha. The flashes then decay over
 * [FlashConfig.fadeMillis]. Since there is no post-mount mutation in these tests,
 * the loop drains naturally and [waitForIdle] terminates.
 *
 * --- Gating ---
 * In the `*.composition.*` package, excluded from the default [jvmTest] run
 * (the convention plugin excludes `*.composition.*` unless `-Pcomposition` is passed).
 * These tests are compile-only by default — the iOS-sim compile target
 * (:vektor-compose:compileTestKotlinIosSimulatorArm64) verifies no illegal
 * backtick characters are present.
 */
@OptIn(ExperimentalTestApi::class)
class FlashOverlayDrawTest {
    // ---- shared document builders -------------------------------------------

    /**
     * Mount a no-slot document with [DebugOverlay.flash] enabled.
     *
     * The fast path must compose, run the first-frame flash-all, and idle WITHOUT
     * throwing. Asserts mount-without-throw; the frame loop drains so [waitForIdle]
     * terminates.
     */
    @Test
    fun fast_path_flash_mounts_without_throwing() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("vektor")) {
                    Vektor(
                        document = noSlotDoc(),
                        modifier = Modifier.size(100.dp),
                        debug = DebugOverlay(flash = FlashConfig()),
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("vektor").assertExists()
        }

    /**
     * Mount a slotted document with a resolver and [DebugOverlay.flash] enabled.
     *
     * The slot path must compose, run the first-frame flash-all, and idle WITHOUT
     * throwing. Asserts mount-without-throw; the frame loop drains so [waitForIdle]
     * terminates.
     */
    @Test
    fun slot_path_flash_mounts_without_throwing() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("vektor")) {
                    Vektor(
                        document = slotDoc(),
                        modifier = Modifier.size(100.dp),
                        slotResolver = remember { slot1Resolver() },
                        debug = DebugOverlay(flash = FlashConfig(), slots = true),
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("vektor").assertExists()
        }

    /**
     * A document with two circles and no slots — takes the FAST PATH
     * (no BoxWithConstraints). On first mount all nodes flash at full alpha.
     */
    private fun noSlotDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                circle(cx = 25f, cy = 25f, r = 15f, id = "circleA")
                circle(cx = 75f, cy = 75f, r = 15f, id = "circleB")
            }
        }

    // ---- T1: fast-path flash mounts without throwing ------------------------

    /**
     * A document with a rect claiming the "slot1" id and a second circle —
     * takes the SLOT PATH (BoxWithConstraints). On first mount all nodes flash.
     */
    private fun slotDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 10f, y = 10f, width = 40f, height = 40f, id = "slot1")
                circle(cx = 75f, cy = 75f, r = 15f, id = "circleB")
            }
        }

    // ---- T2: slot-path flash mounts without throwing ------------------------

    /**
     * A [com.parsleyj.vektor.compose.SlotResolver] that matches "slot1" and
     * provides an empty composable in its place. Declared as a file-level factory
     * so its identity is stable once [remember]ed.
     */
    private fun slot1Resolver() =
        slotResolver { node ->
            if (node.id == "slot1") {
                ({ _: SlotInfo -> })
            } else {
                null
            }
        }
}
