package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler

/**
 * The sample app consumed by every demo entry point: a browsable catalog of
 * SVG-feature examples.
 *
 * Navigation is a single nullable [Example] state — no nav library. When
 * nothing is selected the [CatalogScreen] lists [Catalog.groups]; selecting
 * an entry stores it and swaps in the [DetailScreen], whose back button —
 * and the system/gesture Back, via [BackHandler] — clears the selection to
 * return to the list.
 *
 * The [Catalog] is the single registry later tasks append to; the
 * pre-existing interactive demos (content-scale, Painter API, slot dispatch,
 * reactive mutation, dash-reveal, debug overlay) are folded into the
 * "Interactive" group as [CustomExample]s (see [InteractiveDemos]).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun App() {
    MaterialTheme {
        Surface {
            var selected by remember { mutableStateOf<Example?>(null) }
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        // Keep content clear of the status bar, navigation bar,
                        // and display cutouts. The Surface stays full-bleed
                        // behind the bars; only the content is inset. No-op on
                        // platforms without system insets (desktop/web).
                        .safeDrawingPadding(),
            ) {
                val current = selected
                when (current) {
                    null -> {
                        CatalogScreen(
                            groups = Catalog.groups,
                            onSelect = { selected = it },
                        )
                    }

                    else -> {
                        // Intercept the system/gesture Back while a detail is
                        // open so it returns to the list instead of finishing
                        // the activity. No-op on platforms without a system
                        // back (desktop/web).
                        BackHandler(enabled = true) { selected = null }
                        DetailScreen(
                            example = current,
                            onBack = { selected = null },
                        )
                    }
                }
            }
        }
    }
}
