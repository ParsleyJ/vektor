package com.parsleyj.vektor.infra.draw.assembly

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.scene.projection.Renderable

/**
 * Android actual of [reportDroppedEffectPrimitives]: reports the primitives
 * the Android effect backend drops.
 *
 * The decision table and the emission itself are common and commonly tested
 * ([reportAndroidDroppedFilterPrimitives]). Runs at prepare/projection time,
 * once per document — never in the draw loop.
 */
public actual fun reportDroppedEffectPrimitives(
    tree: List<Renderable>,
    onIssue: (SvgIssue) -> Unit,
) {
    reportAndroidDroppedFilterPrimitives(tree = tree, onIssue = onIssue)
}
