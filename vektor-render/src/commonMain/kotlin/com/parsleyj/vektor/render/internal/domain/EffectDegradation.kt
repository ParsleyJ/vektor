package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.projection.Renderable

/**
 * The whole body of the Android
 * [com.parsleyj.vektor.render.internal.outbound.reportDroppedEffectPrimitives] actual except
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
