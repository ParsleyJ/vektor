package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import kotlinx.serialization.modules.subclass

/** Navigation 3 route: the catalog list — the back stack root, never popped. */
@Serializable
private data object CatalogRoute : NavKey

/**
 * Navigation 3 route: the detail screen for the entry identified by
 * [exampleId] (a [Catalog.exampleId] value). The route carries the id, not
 * the [Example] itself, so the back stack stays serializable.
 */
@Serializable
private data class DetailRoute(
    val exampleId: String,
) : NavKey

/**
 * [SavedStateConfiguration] registering every [NavKey] route subtype, as
 * required by the multiplatform [rememberNavBackStack] to persist the back
 * stack polymorphically across configuration changes and process death.
 */
private val navSavedStateConfiguration =
    SavedStateConfiguration {
        serializersModule =
            SerializersModule {
                polymorphic(baseClass = NavKey::class) {
                    subclass(clazz = CatalogRoute::class)
                    subclass(clazz = DetailRoute::class)
                }
            }
    }

/**
 * The sample app consumed by every demo entry point: a browsable catalog of
 * SVG-feature examples.
 *
 * Navigation is a Navigation 3 [NavDisplay] over a [rememberNavBackStack]
 * back stack rooted at [CatalogRoute]; selecting an entry pushes a
 * [DetailRoute] carrying the entry's [Catalog.exampleId]. NavDisplay owns
 * the system/gesture Back (predictive back pops the detail route; there is
 * no explicit BackHandler), and its saveable-state entry decorator retains
 * each entry's `rememberSaveable` state while it sits in the back stack —
 * so the catalog's scroll position survives visiting a detail screen.
 *
 * The [Catalog] is the single registry later tasks append to; the
 * pre-existing interactive demos (content-scale, Painter API, slot dispatch,
 * reactive mutation, dash-reveal, debug overlay) are folded into the
 * "Interactive" group as [CustomExample]s (see [InteractiveDemos]).
 */
@Composable
public fun App() {
    MaterialTheme {
        Surface {
            val backStack = rememberNavBackStack(configuration = navSavedStateConfiguration, CatalogRoute)
            NavDisplay(
                backStack = backStack,
                modifier = Modifier.fillMaxSize(),
                onBack = { backStack.removeLastOrNull() },
                entryProvider =
                    entryProvider {
                        entry<CatalogRoute> {
                            EntrySurface {
                                CatalogScreen(
                                    groups = Catalog.groups,
                                    onSelect = { exampleId ->
                                        backStack.add(element = DetailRoute(exampleId = exampleId))
                                    },
                                )
                            }
                        }
                        entry<DetailRoute> { route ->
                            EntrySurface {
                                ExampleDetailEntry(
                                    route = route,
                                    onBack = { backStack.removeLastOrNull() },
                                )
                            }
                        }
                    },
            )
        }
    }
}

/**
 * Opaque, full-size backdrop for one [NavDisplay] entry, so the screen
 * covers the whole display while it slides in or out instead of showing the
 * dimmed previous entry through it. Content is inset from the status bar,
 * navigation bar, and display cutouts; the [Surface] stays full-bleed behind
 * the bars. No-op padding on platforms without system insets (desktop/web).
 */
@Composable
private fun EntrySurface(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
        ) {
            content()
        }
    }
}

/**
 * The [DetailRoute] entry body: resolves the route's id back to its
 * [Example] and shows the [DetailScreen]. A stale id — a restored back
 * stack referencing an entry the current catalog no longer has — self-heals
 * by popping back to the list instead of rendering anything.
 */
@Composable
private fun ExampleDetailEntry(
    route: DetailRoute,
    onBack: () -> Unit,
) {
    val example = Catalog.findExample(id = route.exampleId)
    if (example == null) {
        LaunchedEffect(key1 = route) { onBack() }
    } else {
        DetailScreen(
            example = example,
            onBack = onBack,
        )
    }
}
