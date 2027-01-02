package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.set
import kotlin.test.Test
import kotlin.test.assertEquals
import com.parsleyj.vektor.build.document

/**
 * Asserts that mutating `SvgDocument` through `doc.set` propagates
 * cleanly through the Compose adapter and that an unrelated sibling
 * composable does NOT recompose as a side effect.
 *
 * Two properties combine to give the "zero sibling work" outcome:
 *
 * 1. `Vektor` keys its projection on `document` — when only `document` changes, Compose re-runs Vektor's body but no
 *    state read by the sibling [ConstantSibling] is invalidated.
 * 2. `SvgDocument.set` returns a new doc with every unrelated
 *    sub-tree reference-equal; the structural-sharing invariant
 *    (covered by `:vektor-core` tests) is what keeps step 1 from
 *    accidentally invalidating sibling state.
 *
 * The [SiblingCounter] is marked `@Stable` so the sibling is
 * skip-eligible; the test fails if the sibling's `SideEffect` fires
 * a second time after the doc mutation.
 */
@OptIn(ExperimentalTestApi::class)
class VektorComposeTest {
    @Test
    fun sibling_does_not_recompose_on_vektor_mutation() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                        circle(cx = 50f, cy = 50f, r = 20f)
                    }
                }
            val circleId = doc.root.children[0].nodeId
            val docState = mutableStateOf(value = doc)
            val siblingCounter = SiblingCounter()

            setContent {
                Column {
                    Vektor(
                        document = docState.value,
                        modifier = Modifier.size(size = 100.dp),
                    )
                    ConstantSibling(counter = siblingCounter)
                }
            }
            waitForIdle()

            val mountCount = siblingCounter.count
            // Mount must run the sibling's body exactly once.
            assertEquals(expected = 1, actual = mountCount)

            // Mutate the doc — the slider-drag substitute.
            docState.value = docState.value.set(id = circleId, attr = SvgCircle.R, value = 30f)
            waitForIdle()

            assertEquals(
                expected = mountCount,
                actual = siblingCounter.count,
                message = "sibling recomposed when only the Vektor document changed",
            )
        }
}

/**
 * Mutable holder for the recomposition count. Marked [Stable] so
 * Compose treats it as a skip-friendly parameter — equality is
 * identity (default for classes), which is the property we want
 * here: the same instance is passed across recompositions.
 */
@Stable
private class SiblingCounter {
    var count: Int = 0
}

@Composable
private fun ConstantSibling(counter: SiblingCounter) {
    SideEffect { counter.count++ }
    BasicText(text = "constant")
}
