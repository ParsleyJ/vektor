package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.TextMeasurer

/**
 * The headless [TextMeasurer] used when a caller does not supply one
 * (the `rasterize` path; the `Vektor` composable passes
 * `rememberTextMeasurer()` instead).
 *
 * - **Skiko targets**: constructed from the platform font-family
 *   resolver; text measures and draws headlessly.
 * - **Android**: `null` — building a resolver requires a `Context`,
 *   which a headless library call does not have. `rasterize` reports
 *   an issue and skips text; the composable path is unaffected.
 *
 * All measurement passes an explicit `Density(1f)` per call (SVG user
 * units ARE the drawing units; the canvas transform applies any
 * device scaling), so the measurer's own fallback density never
 * matters.
 */
internal expect fun platformTextMeasurer(): TextMeasurer?
