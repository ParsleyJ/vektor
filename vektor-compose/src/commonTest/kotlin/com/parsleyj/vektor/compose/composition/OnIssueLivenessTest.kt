package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Issue #50 — `onIssue` liveness.
 *
 * `Vektor`'s `produceState` is keyed on
 * `(document, assetResolver, slotResolver.keys, isSlot)` — NOT on
 * `onIssue`. The issue's hazard is that a fresh `onIssue` (A→B) supplied
 * while those keys are unchanged AND an asset load is in flight could
 * leave the running `prepareSvg` reporting to the STALE callback (A); the
 * prescribed fix captures `onIssue` through `rememberUpdatedState` so
 * every issue-emitting site reads the LIVE value.
 *
 * CALIBRATION (measured in a throwaway worktree on BOTH the current code
 * and the planned-green `rememberUpdatedState` code — see the issue-50
 * plan §4 R2/R3) determined that there is **no public-`Vektor`-surface
 * assertion that flips RED→GREEN** for this fix under the desktop
 * `runComposeUiTest` runner:
 *
 *  • Load channel: with a resolver gated mid-load, the completed load's
 *    Warning reaches the LIVE callback (B) on the CURRENT code already —
 *    the in-flight `prepareSvg` reads the live `onIssue`, not a value
 *    frozen at launch. Applying the `rememberUpdatedState` fix does not
 *    change WHICH callback the load Warning reaches (B in both); it only
 *    adds a benign extra unloaded-seed emission on the swap recomposition.
 *    So [in_flight_load_routes_to_live_onIssue] is a CHARACTERIZATION: it
 *    PINS the live-delivery contract the fix must preserve, and would go
 *    RED only if a regression routed an in-flight load's issues to the
 *    stale callback.
 *  • Overlay channel: the `collectSlots` walk is memoized
 *    `remember(canvasTree, slotResolver)` — not keyed on `onIssue` — so an
 *    `onIssue`-only swap re-runs no walk on EITHER version (no RED
 *    driver), and a swap + `waitForIdle()` additionally trips the
 *    documented Skiko never-idle wedge. [mount_slot_warning_routes_to_onIssue]
 *    therefore pins the mount-time delivery contract WITHOUT a swap.
 *
 * The fix is consequently behaviour-preserving at the public surface
 * (defense-in-depth against the captured-vs-live divergence that a
 * different dispatcher/runner could expose); these tests are the
 * characterization pins, not RED drivers. See the agent's report for the
 * escalation on the absent public-surface RED.
 *
 * Skiko-wedge safety: neither test calls `waitForIdle()` after completing
 * the gate or after a callback swap. The gated test uses [waitUntil] to
 * poll for delivery (returns as soon as the Warning lands, where
 * `waitForIdle()` hangs — "Suspicious! waitForIdle has not finished");
 * the mount test asserts after a single mount `waitForIdle()` with no
 * subsequent state mutation. NO resize anywhere.
 *
 * POSTSCRIPT (2026-07): the calibration above was measured against a
 * `Vektor` whose composable defaults re-keyed the prepared `produceState`
 * every recomposition — an infinite loop that both CAUSED the "Skiko
 * never-idle wedge" and MASKED this contract: the "live" delivery to B it
 * observed came from loop re-runs of `prepareSvg`, not from the in-flight
 * one. Once the loop was fixed, this test went genuinely RED (the
 * in-flight `prepareSvg` had frozen callback A at call time) and drove the
 * real fix: `Vektor` now hands emitting paths a stable wrapper that
 * re-reads the `rememberUpdatedState` value at emission time. So this is
 * a true RED-driver after all, not just a characterization.
 */
@OptIn(ExperimentalTestApi::class)
class OnIssueLivenessTest {
    // CHARACTERIZATION (issue #50, load channel): an asset load held in
    // flight across an onIssue swap (A→B) delivers its completion Warning
    // to the LIVE callback (B), and not to the stale A. Pins the
    // live-delivery contract the rememberUpdatedState fix must preserve.
    // Green on both the current and the fixed code (calibration above);
    // would go RED only if a regression froze the load's onIssue at launch.
    @Test
    fun in_flight_load_routes_to_live_onIssue() =
        runComposeUiTest {
            val listA = mutableListOf<SvgIssue>()
            val listB = mutableListOf<SvgIssue>()
            val gate = CompletableDeferred<Unit>()
            val useB = mutableStateOf(value = false)
            setContent {
                val document = remember { oneImageDoc("test://gated") }
                val resolver = remember { GatedNullResolver(gate) }
                Vektor(
                    document = document,
                    modifier = Modifier.size(100.dp),
                    assetResolver = resolver,
                    onIssue =
                        if (useB.value) {
                            { i -> listB += i }
                        } else {
                            { i -> listA += i }
                        },
                )
            }
            // The load is launched and blocked on the gate; swap the
            // callback now, before the load resolves.
            useB.value = true
            waitForIdle() // process the A→B recomposition; load still gated
            // Let the in-flight prepareSvg finish: the resolver returns null →
            // loadAssets emits a "did not resolve" Warning.
            gate.complete(Unit)
            // Poll for the load's Warning to reach EITHER callback, then
            // assert WHICH one. We deliberately do NOT waitForIdle() here:
            // completing the gate resumes the produceState body and the
            // desktop runtime never reports the composition idle afterwards
            // (the documented Skiko never-idle wedge), so waitForIdle() hangs.
            // waitUntil advances the clock and returns as soon as the Warning
            // lands (or throws on timeout) — progress where waitForIdle cannot.
            waitUntil(timeoutMillis = 10_000) {
                listA.any { "did not resolve" in it.message } ||
                    listB.any { "did not resolve" in it.message }
            }
            assertTrue(
                listB.any { it.severity == Severity.Warning && "did not resolve" in it.message },
                "the in-flight load's Warning must reach the LIVE callback (B); got A=$listA B=$listB",
            )
            assertTrue(
                listA.none { "did not resolve" in it.message },
                "the in-flight load's Warning must NOT reach the stale callback (A) after the swap; got A=$listA",
            )
        }

    // CHARACTERIZATION (issue #50, projection/load channel at mount): the
    // onIssue supplied at mount receives the asset load's Warning. Pins that
    // the load channel is wired to onIssue at all (the contract the live
    // capture preserves). No callback swap and no post-mount mutation, so
    // this avoids the Skiko never-idle wedge that a swap + waitForIdle trips.
    @Test
    fun mount_load_warning_routes_to_onIssue() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val gate = CompletableDeferred<Unit>()
            setContent {
                val document = remember { oneImageDoc("test://unresolved") }
                val resolver = remember { GatedNullResolver(gate) }
                Vektor(
                    document = document,
                    modifier = Modifier.size(100.dp),
                    assetResolver = resolver,
                    onIssue = { issues += it },
                )
            }
            waitForIdle() // load launched, gated
            gate.complete(Unit)
            waitUntil(timeoutMillis = 10_000) { issues.any { "did not resolve" in it.message } }
            assertTrue(
                issues.any { it.severity == Severity.Warning && "did not resolve" in it.message },
                "the asset load's Warning must reach the mount onIssue; got $issues",
            )
        }

    private fun oneImageDoc(href: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                image(href = href, x = 0f, y = 0f, width = 100f, height = 100f, id = "img")
            }
        }
}

/**
 * An [AssetResolver] whose [resolve] suspends on [gate] until the test
 * completes it, then returns `null` (no resolver handles the href) so
 * `loadAssets` emits a "did not resolve" Warning. Holds the load in flight
 * so a callback swap can land before it resolves. A class implementing an
 * interface — not a local function.
 */
private class GatedNullResolver(
    private val gate: CompletableDeferred<Unit>,
) : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        gate.await()
        return null
    }
}
