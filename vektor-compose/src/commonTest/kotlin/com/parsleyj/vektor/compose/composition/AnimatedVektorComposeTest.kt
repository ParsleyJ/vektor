package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.AnimatedVektor
import com.parsleyj.vektor.compose.DebugOverlay
import com.parsleyj.vektor.compose.FlashConfig
import com.parsleyj.vektor.compose.SvgIssues
import com.parsleyj.vektor.compose.animate
import com.parsleyj.vektor.compose.rememberSvgIssues
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgRect
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compose UI tests for [AnimatedVektor] (issue #166): binding-driven
 * mutation propagates without sibling recomposition, the warn-and-skip
 * miss policy surfaces through the issue channel while rendering
 * continues, assets load once across binding changes, the flash overlay
 * coexists with per-frame folds, and delegation to [Vektor] preserves
 * semantics.
 *
 * --- Gating ---
 * In the `*.composition.*` package, excluded from the default `jvmTest`
 * run (the convention plugin excludes `*.composition.*` unless
 * `-Pcomposition` is passed).
 */
@OptIn(ExperimentalTestApi::class)
class AnimatedVektorComposeTest {
    private fun twoShapeDoc(): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                circle(cx = 25f, cy = 50f, r = 10f, id = "dot")
                rect(x = 60f, y = 40f, width = 20f, height = 20f, id = "box")
            }
        }

    /**
     * Mirror of `VektorComposeTest.sibling_does_not_recompose_on_vektor_mutation`
     * with the mutation driven through a binding value instead of an external
     * `doc.set` fold: the per-frame derived document must not invalidate an
     * unrelated sibling's recompose scope.
     */
    @Test
    fun sibling_does_not_recompose_on_binding_value_change() =
        runComposeUiTest {
            val doc = twoShapeDoc()
            val radius = mutableStateOf(10f)
            val siblingCounter = AnimatedSiblingCounter()

            setContent {
                Column {
                    AnimatedVektor(
                        document = doc,
                        modifier = Modifier.size(100.dp),
                    ) {
                        animate("dot", SvgCircle.R, radius.value)
                    }
                    AnimatedConstantSibling(siblingCounter)
                }
            }
            waitForIdle()

            val mountCount = siblingCounter.count
            assertEquals(1, mountCount)

            radius.value = 30f
            waitForIdle()

            assertEquals(
                mountCount,
                siblingCounter.count,
                "sibling recomposed when only a binding value changed",
            )
        }

    /**
     * A binding whose target id does not exist warns through the issue
     * channel and is skipped, while the remaining valid binding still
     * applies and the composable keeps rendering.
     */
    @Test
    fun missing_target_warns_and_still_renders() =
        runComposeUiTest {
            val doc = twoShapeDoc()
            var issueSink: SvgIssues? = null

            setContent {
                val issues = rememberSvgIssues()
                issueSink = issues
                Box(Modifier.size(100.dp).testTag("animated")) {
                    AnimatedVektor(
                        document = doc,
                        modifier = Modifier.size(100.dp),
                        onIssue = issues::report,
                    ) {
                        animate("ghost", SvgCircle.R, 99f)
                        animate("dot", SvgCircle.R, 15f)
                    }
                }
            }
            waitForIdle()

            onNodeWithTag("animated").assertExists()
            val reported = checkNotNull(issueSink) { "composition never ran" }.issues
            assertTrue(
                reported.any { it.severity == Severity.Warning && "ghost" in it.message },
                "expected a Warning naming the missing 'ghost' target, got: $reported",
            )
        }

    /**
     * A type-mismatched lens (circle radius on a rect) warns and is
     * skipped without breaking composition.
     */
    @Test
    fun type_mismatch_warns_and_skips() =
        runComposeUiTest {
            val doc = twoShapeDoc()
            var issueSink: SvgIssues? = null

            setContent {
                val issues = rememberSvgIssues()
                issueSink = issues
                Box(Modifier.size(100.dp).testTag("animated")) {
                    AnimatedVektor(
                        document = doc,
                        modifier = Modifier.size(100.dp),
                        onIssue = issues::report,
                    ) {
                        animate("box", SvgCircle.R, 99f)
                        animate("box", SvgRect.Width, 44f)
                    }
                }
            }
            waitForIdle()

            onNodeWithTag("animated").assertExists()
            val reported = checkNotNull(issueSink) { "composition never ran" }.issues
            assertTrue(
                reported.any { it.severity == Severity.Warning },
                "expected a Warning for the mismatched lens, got: $reported",
            )
        }

    /**
     * Decision 5 of the design: the BASE document's assets are resolved
     * once, so binding changes (fresh derived documents every frame) must
     * not re-trigger asset resolution. The counting resolver may be hit
     * during mount (base preload, plus at most the pre-preload first
     * frame), but the count must stay frozen across subsequent binding
     * mutations.
     */
    @OptIn(ExperimentalEncodingApi::class)
    @Test
    fun binding_changes_do_not_retrigger_asset_loads() =
        runComposeUiTest {
            val pngBytes =
                Base64.decode(
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
                )
            val counter = CountingResolver(pngBytes)
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        image(href = "test://pixel.png", x = 0f, y = 0f, width = 50f, height = 50f)
                        circle(cx = 75f, cy = 75f, r = 10f, id = "dot")
                    }
                }
            val radius = mutableStateOf(10f)

            setContent {
                AnimatedVektor(
                    document = doc,
                    modifier = Modifier.size(100.dp),
                    assetResolver = counter,
                ) {
                    animate("dot", SvgCircle.R, radius.value)
                }
            }
            waitForIdle()
            assertTrue(counter.hits > 0, "the base preload must resolve the image")
            val mountHits = counter.hits

            repeat(5) { step ->
                radius.value = 12f + step
                waitForIdle()
            }

            assertEquals(
                mountHits,
                counter.hits,
                "binding changes re-triggered asset resolution",
            )
        }

    /**
     * The flash overlay (the issue's prescribed validation instrument)
     * must coexist with per-frame folds: mount with flash enabled, mutate
     * a binding, and idle without wedging the frame loop or throwing —
     * the same contract FlashOverlayDrawTest pins for [Vektor].
     */
    @Test
    fun flash_overlay_survives_binding_mutation() =
        runComposeUiTest {
            val doc = twoShapeDoc()
            val radius = mutableStateOf(10f)

            setContent {
                Box(Modifier.size(100.dp).testTag("animated")) {
                    AnimatedVektor(
                        document = doc,
                        modifier = Modifier.size(100.dp),
                        debug = DebugOverlay(flash = FlashConfig()),
                    ) {
                        animate("dot", SvgCircle.R, radius.value)
                    }
                }
            }
            waitForIdle()

            radius.value = 25f
            waitForIdle()

            onNodeWithTag("animated").assertExists()
        }

    /** Delegation smoke: [Vektor]'s semantics contract passes through. */
    @Test
    fun content_description_passes_through() =
        runComposeUiTest {
            val doc = twoShapeDoc()
            setContent {
                AnimatedVektor(
                    document = doc,
                    modifier = Modifier.size(100.dp),
                    contentDescription = "animated artwork",
                ) {
                    animate("dot", SvgCircle.R, 12f)
                }
            }
            waitForIdle()
            onNodeWithContentDescription("animated artwork").assertExists()
        }
}

/**
 * Sibling recomposition-count holder, cloned from `VektorComposeTest`
 * (file-private there). [Stable] with identity equality: the same
 * instance passed across recompositions keeps the sibling skip-eligible.
 */
@Stable
private class AnimatedSiblingCounter {
    var count: Int = 0
}

@Composable
private fun AnimatedConstantSibling(counter: AnimatedSiblingCounter) {
    SideEffect { counter.count++ }
    BasicText("constant")
}

/**
 * An [AssetResolver] that counts resolutions and answers every href with
 * the same encoded image bytes — the instrument for asserting that
 * binding changes never re-trigger asset loading.
 */
private class CountingResolver(
    private val bytes: ByteArray,
) : AssetResolver {
    var hits: Int = 0
        private set

    override suspend fun resolve(href: String): ByteArray? {
        hits += 1
        return bytes
    }
}
