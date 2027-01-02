package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache

/** Remembers projection storage for the lifetime of this composition. */
@InternalVektorApi
@Composable
public fun rememberDisplayProjectionCache(runtime: DisplayRuntime): ProjectionCache =
    remember(key1 = runtime) { runtime.projectionCache() }

/** Remembers text measurement storage for the lifetime of this composition. */
@InternalVektorApi
@Composable
public fun rememberDisplayTextMeasureCache(runtime: DisplayRuntime): TextMeasureCache =
    remember(key1 = runtime) { runtime.textMeasureCache() }
