package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.collectAndroidDroppedFilterPrimitives

/**
 * Surface this platform's silent filter degradation for a projected [tree]:
 * emit one Warning [SvgIssue] through [onIssue] per DISTINCT
 * filter primitive that the platform's `renderWithEffect` backend will drop
 * while still drawing the affected elements.
 *
 * Called from the prepare/projection seams ([VektorRasterizer.prepareSvg], [VektorRasterizer.prepareSvgUnloaded]
 * and `rasterize`) — NEVER from the draw loop — so a document reports each gap
 * once per prepared projection and per-frame drawing stays allocation-free.
 *
 * Platform behavior:
 * - **Android** walks the tree with [collectAndroidDroppedFilterPrimitives]
 *   against the device API level and names each dropped primitive.
 * - **Skiko** (jvm/js/wasm/ios) lowers the FULL filter graph, so its actual
 *   is a no-op.
 *
 * **Gotcha:** the Compose surfaces project a document with pictures twice — for
 * its first frame, then with the loaded pictures — and drop the issues of the second
 * projection that the first one gave, so an observer there sees each degradation
 * warning once per document.
 */
internal expect fun reportDroppedEffectPrimitives(
    tree: List<Renderable>,
    onIssue: (SvgIssue) -> Unit,
)
