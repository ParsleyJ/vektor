package com.parsleyj.vektor

import androidx.compose.ui.graphics.ImageBitmap
import com.parsleyj.vektor.core.SvgIssue

/**
 * The product of a [VektorRasterizer.rasterize] call: the rendered [bitmap] together with the
 * [issues] emitted while producing it.
 *
 * Intent: make render diagnostics a first-class, observable value rather than a
 * fire-and-forget `onIssue` push. Callers that want the issues read [issues];
 * callers that only want pixels read [bitmap]. `onIssue` still fires live during
 * the render for callers that prefer the callback.
 *
 * Gotcha: deliberately NOT `@Immutable`. `androidx.compose.runtime.Immutable`
 * lives in `compose-runtime`, which `:vektor-render` does not depend on (the
 * headless-JVM tier boundary; see [com.parsleyj.vektor.render.PreparedSvg]).
 * Keep it a plain `data class` over `ImageBitmap` + `List<SvgIssue>` so it pulls
 * in no `compose.runtime.*` (the `HeadlessJvmRasterizeTest` sentinel test guards
 * this).
 *
 * @property bitmap the rendered raster.
 * @property issues an immutable snapshot of the diagnostics emitted during the
 *   render, in emission order.
 */
public data class RasterizeResult(
    val bitmap: ImageBitmap,
    val issues: List<SvgIssue>,
)
