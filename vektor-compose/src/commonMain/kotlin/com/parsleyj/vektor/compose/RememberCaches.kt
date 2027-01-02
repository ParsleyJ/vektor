package com.parsleyj.vektor.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache
import com.parsleyj.vektor.render.projectionCache
import com.parsleyj.vektor.render.textMeasureCache

/** Remembers projection storage for the lifetime of this composition. */
@Composable
public fun rememberProjectionCache(): ProjectionCache = remember { projectionCache() }

/** Remembers text measurement storage for the lifetime of this composition. */
@Composable
public fun rememberTextMeasureCache(): TextMeasureCache = remember { textMeasureCache() }
