package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.Brush
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.render.TreeRenderer

/**
 * Build a tiling [Brush] from a resolved `<pattern>`.
 *
 * Renders [ResolvedPaint.Pattern.tile] once to an offscreen bitmap sized to
 * the tile cell, then wraps it in a repeating shader whose local matrix
 * encodes the tile-start offset and [ResolvedPaint.Pattern.transform]
 * (OBB units mapping ∘ patternTransform). The tile is rasterized at the
 * resolved tile-cell pixel size scaled by [renderScale]; placement and
 * transform are carried entirely by the shader's local matrix, not by the
 * bitmap dimensions.
 *
 * [renderScale] is the accumulated device-pixels-per-user-unit factor at the
 * point the pattern is painted (root viewBox→canvas fit × every ancestor
 * `transform`, as `sqrt(|det|)` of their composed CTM). Without it the tile
 * bitmap is sized in raw user-space units regardless of how large the shape
 * renders on screen, so small tiles (or tiles under a magnifying ancestor
 * transform / high-density canvas) come out blocky (issue: pattern circles
 * pixelated in the example catalog).
 *
 * The common Compose `Brush` API exposes neither a repeating image shader
 * nor shader local matrices, so each platform provides its own actual:
 *
 * - **Skiko targets** (desktop/JVM, iOS, web): Skia `ImageShader` with
 *   `FilterTileMode.REPEAT` on both axes.
 * - **Android**: `BitmapShader` with `TileMode.REPEAT`.
 *
 * [tileRenderer] draws the tile content (the calling renderer itself).
 */
internal expect fun patternBrush(
    pattern: ResolvedPaint.Pattern,
    renderScale: Float,
    tileRenderer: TreeRenderer,
): Brush
