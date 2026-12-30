package com.parsleyj.vektor.compose.composition

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.internal.inbound.producePreparedSvg
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A load replaced by a new key must not publish its document under that key,
 * even when its asset resolver ignores cancellation.
 */
@OptIn(ExperimentalTestApi::class)
class PreparedSvgCancellationTest {
    @Test
    fun `a replaced load never publishes under the new key`() =
        runComposeUiTest {
            val gate = CompletableDeferred<Unit>()
            val resolverA = NonCancellableGatedResolver(gate)
            val first = Input(name = "A", document = document(VIEWBOX_A, withImage = true), resolver = resolverA)
            val second = Input(name = "B", document = document(VIEWBOX_B, withImage = false), resolver = DataUriAssetResolver())
            val input = mutableStateOf(first)
            val observed = mutableListOf<Observation>()
            setContent {
                val current = input.value
                val prepared = producePreparedSvg(current.document, current.resolver, null, DEFAULT_MAX_CREATED_ELEMENTS, onIssue = {})
                val viewBox = prepared.value.prepared.viewBox
                SideEffect { observed += Observation(current.name, viewBox) }
            }
            try {
                waitUntil(timeoutMillis = 10_000) { resolverA.entered.isCompleted }
                input.value = second
                waitUntil(timeoutMillis = 10_000) { observed.lastOrNull() == Observation("B", VIEWBOX_B) }
            } finally {
                gate.complete(Unit)
            }
            waitUntil(timeoutMillis = 10_000) { resolverA.job?.isCompleted == true }
            waitForIdle()

            val afterB = observed.dropWhile { it != Observation("B", VIEWBOX_B) }
            assertTrue(afterB.none { it.viewBox == VIEWBOX_A }, "A's document published under key B: $observed")
            assertEquals(Observation("B", VIEWBOX_B), observed.last())
        }

    private fun document(
        viewBox: Rect,
        withImage: Boolean,
    ): SvgDocument =
        Build.document {
            svg(viewBox = viewBox) {
                if (withImage) {
                    image(href = "test://a", x = 0f, y = 0f, width = 10f, height = 10f)
                } else {
                    circle(cx = 10f, cy = 10f, r = 5f)
                }
            }
        }

    private class Input(
        val name: String,
        val document: SvgDocument,
        val resolver: AssetResolver,
    )

    private data class Observation(
        val key: String,
        val viewBox: Rect?,
    )

    /** Signals [entered], then waits on [gate] where cancellation cannot interrupt it, then returns bytes. */
    private class NonCancellableGatedResolver(
        private val gate: CompletableDeferred<Unit>,
    ) : AssetResolver {
        val entered = CompletableDeferred<Unit>()
        var job: Job? = null

        override suspend fun resolve(href: String): ByteArray? {
            job = currentCoroutineContext()[Job]
            entered.complete(Unit)
            withContext(NonCancellable) { gate.await() }
            return ByteArray(1)
        }
    }

    private companion object {
        val VIEWBOX_A: Rect = Rect(0f, 0f, 10f, 10f)
        val VIEWBOX_B: Rect = Rect(0f, 0f, 20f, 20f)
    }
}
