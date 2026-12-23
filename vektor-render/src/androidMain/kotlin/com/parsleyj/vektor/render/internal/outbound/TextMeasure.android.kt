package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.TextMeasurer

// Android's font-family resolver needs a Context; a headless library
// entry point has none. The Vektor composable supplies
// rememberTextMeasurer() instead, so only headless rasterize skips
// text on this target (with an issue reported).
internal actual fun platformTextMeasurer(): TextMeasurer? = null
