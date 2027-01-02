package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.reportAndroidDroppedFilterPrimitives

/**
 * Android actual of [reportDroppedEffectPrimitives]: reports the primitives
 * the Android effect backend drops.
 *
 * The decision table and the emission itself are common and commonly tested
 * ([reportAndroidDroppedFilterPrimitives]). Runs at prepare/projection time,
 * once per document — never in the draw loop.
 */
internal actual fun reportDroppedEffectPrimitives(
    tree: List<Renderable>,
    onIssue: (SvgIssue) -> Unit,
) {
    reportAndroidDroppedFilterPrimitives(tree = tree, onIssue = onIssue)
}
