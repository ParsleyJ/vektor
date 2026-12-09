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
import com.parsleyj.vektor.compose.SlotInfo
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.slotResolver
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import kotlin.test.Test

/**
 * Compose UI smoke tests for the debug overlay draw path (issue #72).
 *
 * These tests assert that mounting [Vektor] with a non-null [DebugOverlay]
 * COMPOSES AND IDLES WITHOUT THROWING. They are load-bearing regression nets:
 * any mount-time crash introduced in the overlay Canvas draw path breaks
 * these tests immediately.
 *
 * --- Gating ---
 * In the `*.composition.*` package, so excluded from the default `jvmTest`
 * run (the gating in `convention.kmp-library.gradle.kts` excludes
 * `*.composition.*` unless `-Pcomposition` is passed).
 */
@OptIn(ExperimentalTestApi::class)
class DebugOverlayDrawTest {
    // ---- shared document builders -------------------------------------------

    /**
     * Mount a no-slot document with all overlay flags on.
     * The fast path (no [androidx.compose.foundation.layout.BoxWithConstraints])
     * must compose and settle without throwing.
     */
    @Test
    fun fast_path_overlay_mounts_without_throwing() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("vektor")) {
                    Vektor(
                        document = noSlotDoc(),
                        modifier = Modifier.size(100.dp),
                        debug = DebugOverlay(bounds = true, ids = true, slots = true),
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("vektor").assertExists()
        }

    /**
     * Mount a slotted document with a resolver + all overlay flags on.
     * The slot path ([androidx.compose.foundation.layout.BoxWithConstraints])
     * must compose and settle without throwing.
     */
    @Test
    fun slot_path_overlay_mounts_without_throwing() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("vektor")) {
                    Vektor(
                        document = slotDoc(),
                        modifier = Modifier.size(100.dp),
                        slotResolver = remember { slot1Resolver() },
                        debug = DebugOverlay(bounds = true, ids = true, slots = true),
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("vektor").assertExists()
        }

    /**
     * A document with two circles each carrying an SVG `id`, and no slots —
     * takes the FAST PATH (no BoxWithConstraints).
     */
    private fun noSlotDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                circle(cx = 25f, cy = 25f, r = 15f, id = "circleA")
                circle(cx = 75f, cy = 75f, r = 15f, id = "circleB")
            }
        }

    // ---- T1: fast-path (no slots) overlay smoke -----------------------------

    /**
     * A document with a rect carrying id "slot1" and a second circle — the
     * rect will be claimed by the slot resolver, taking the SLOT PATH.
     */
    private fun slotDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 10f, y = 10f, width = 40f, height = 40f, id = "slot1")
                circle(cx = 75f, cy = 75f, r = 15f, id = "circleB")
            }
        }

    // ---- T2: slot-path overlay smoke ----------------------------------------

    /**
     * A [com.parsleyj.vektor.compose.SlotResolver] that matches the node
     * whose SVG `id` equals "slot1" and provides an empty composable in its
     * place. File-level factory so its identity is stable once `remember`ed.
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
