package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.SvgIssues
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgIssues
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Rect
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Composition-requiring test for `rememberSvgIssues()`
 * end-to-end wiring through `Vektor`.
 *
 * ⚠ COMPILE-ONLY ON THIS HOST / CI EXECUTES ⚠
 *
 * This test requires a live Compose runtime with Skiko. On this host the
 * Skiko `waitForIdle` wedges after a `CompletableDeferred` is completed inside
 * `produceState` (the documented Skiko never-idle wedge). The test is
 * therefore:
 *  - verified to COMPILE (included in `commonTest`; compile step runs headlessly)
 *  - NOT run locally (do not add to `./gradlew :vektor-compose:jvmTest` runs)
 *  - EXECUTED on CI where the full Compose test runtime is available
 *
 * Safety recipe (mirrors [OnIssueLivenessTest]):
 *  - Single mount, no post-mount `waitForIdle()` after gate completion.
 *  - Poll via `waitUntil { handle.issues.any {...} }` — returns as soon as
 *    the Warning lands (where `waitForIdle()` hangs).
 *  - No resize, no callback swap, no second `setContent` call.
 */
@OptIn(ExperimentalTestApi::class)
class RememberSvgIssuesTest {
    // ------------------------------------------------------------------
    // Mount populates rememberSvgIssues from an unresolved load
    // ------------------------------------------------------------------

    /**
     * Mounting `Vektor` with `onIssue = issues::report` (where `issues` is a
     * `rememberSvgIssues()` handle) and an unresolvable asset causes the
     * "did not resolve" Warning to appear in `issues.issues` after the load
     * completes.
     *
     * Verifies that the [SvgIssues] handle receives issues through the
     * `onIssue` seam, making them observable in composition.
     */
    @Test
    fun mount_populates_rememberSvgIssues_from_an_unresolved_load() =
        runComposeUiTest {
            val gate = CompletableDeferred<Unit>()
            // Capture the handle so we can assert on it below.
            var capturedHandle: SvgIssues? = null

            setContent {
                val document =
                    remember {
                        Build.document {
                            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                                image(
                                    href = "test://unresolved",
                                    x = 0f,
                                    y = 0f,
                                    width = 100f,
                                    height = 100f,
                                    id = "img",
                                )
                            }
                        }
                    }
                val resolver = remember { GatedNullResolverForIssueTest(gate = gate) }
                val issues = rememberSvgIssues()
                // Capture so assertions below can read issues.issues without
                // a recomposition scope.
                capturedHandle = issues

                Vektor(
                    document = document,
                    modifier = Modifier.size(size = 100.dp),
                    assetResolver = resolver,
                    onIssue = issues::report,
                )
            }

            // The load is launched and blocked on the gate.
            // Let the initial composition settle, then release the gate.
            waitForIdle()
            gate.complete(value = Unit)

            // Poll for the Warning to land in the handle — do NOT call
            // waitForIdle() here (the Skiko never-idle wedge; see class KDoc).
            val handle = requireNotNull(value = capturedHandle) { "capturedHandle was not set by setContent" }
            waitUntil(timeoutMillis = 10_000) {
                handle.issues.any { "did not resolve" in it.message }
            }

            assertTrue(
                actual =
                    handle.issues.any {
                        it.severity == Severity.Warning && "did not resolve" in it.message
                    },
                message =
                    "rememberSvgIssues handle must contain the 'did not resolve' Warning " +
                        "after the unresolved load; got issues=${handle.issues}",
            )
        }
}

/**
 * Mirrors [GatedNullResolver] from [OnIssueLivenessTest] (that class is
 * `private` to its file): an [AssetResolver] whose [resolve] suspends on
 * [gate] until the test completes it, then returns `null` so `loadAssets`
 * emits a "did not resolve" Warning. Defined as a named class (not a local
 * fun), per house rules.
 */
private class GatedNullResolverForIssueTest(
    private val gate: CompletableDeferred<Unit>,
) : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        gate.await()
        return null
    }
}
