package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.projection.Renderable

/**
 * Surface this platform's silent filter degradation for a projected [tree]
 * (issue #294): emit one Warning [SvgIssue] through [onIssue] per DISTINCT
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
 * **Gotcha:** the Compose surfaces project twice per document — once
 * synchronously via [VektorRasterizer.prepareSvgUnloaded] for frame 0, then again via
 * [VektorRasterizer.prepareSvg] once assets load — so an observer there sees each degradation
 * warning once per projection, exactly like every other projection-time issue
 * (unresolved href, undecodable asset).
 */
internal expect fun reportDroppedEffectPrimitives(
    tree: List<Renderable>,
    onIssue: (SvgIssue) -> Unit,
)

/**
 * The whole body of the Android [reportDroppedEffectPrimitives] actual except
 * the `Build.VERSION.SDK_INT` read, taking [apiLevel] explicitly: collect the
 * primitives the Android effect backend drops for [tree] and emit one Warning
 * per distinct primitive through [onIssue], in graph order.
 *
 * Lives in commonMain — with the pure decision table it walks — so the
 * emission this issue is about is provable by a common test on every target
 * rather than only by an Android instrumented run.
 */
internal fun reportAndroidDroppedFilterPrimitives(
    tree: List<Renderable>,
    apiLevel: Int,
    onIssue: (SvgIssue) -> Unit,
) {
    for (name in collectAndroidDroppedFilterPrimitives(tree, apiLevel)) {
        onIssue(androidDroppedPrimitiveIssue(name))
    }
}

/**
 * The per-primitive degradation Warning for the filter primitive [name]: the
 * element still draws, just without that primitive's contribution.
 *
 * `source` is `null` — like every runtime-emitted issue, there is no XML
 * source position left to point at after projection.
 */
internal fun androidDroppedPrimitiveIssue(name: String): SvgIssue =
    SvgIssue(
        Severity.Warning,
        "filter primitive $name is not supported by the Android effect backend " +
            "on this device; affected elements render without it",
        null,
    )
