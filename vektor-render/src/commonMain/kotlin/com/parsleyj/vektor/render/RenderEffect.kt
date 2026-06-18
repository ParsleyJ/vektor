package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.RenderEffect
import com.parsleyj.vektor.core.RenderEffectSpec

/**
 * Map a core [RenderEffectSpec] (the Compose-free projected post-effect)
 * to a Compose [RenderEffect] the renderer installs on a group layer.
 *
 * `expect/actual` because the platform image-filter APIs differ and core
 * must stay Compose/Skia-free — exactly the `gradientBrush` precedent:
 *
 * - **Skiko targets** (desktop/JVM, iOS, web): graded — Skia
 *   `ImageFilter.makeBlur(sigma, sigma, DECAL)` for [RenderEffectSpec.Blur]
 *   and `ImageFilter.makeDropShadow(dx, dy, sigma, sigma, color)` for
 *   [RenderEffectSpec.DropShadow], wrapped via `asComposeRenderEffect()`.
 * - **Android**: `RenderEffect.createBlurEffect(...)` (API 31+);
 *   drop-shadow approximates (documented divergence — the JVM/Skiko path
 *   is the graded one), no-op below API 31.
 *
 * The blur `radius` IS the SVG σ in user units, carried straight to the
 * platform blur as sigma (see [RenderEffectSpec]).
 */
internal expect fun renderEffectFor(spec: RenderEffectSpec): RenderEffect
