package com.parsleyj.vektor.render.internal.outbound

import android.os.Build
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.reportAndroidDroppedFilterPrimitives

/**
 * Android actual of [reportDroppedEffectPrimitives]: reports the primitives
 * the Android effect backend drops at the device's `Build.VERSION.SDK_INT`.
 *
 * The decision table and the emission itself are common and commonly tested
 * ([reportAndroidDroppedFilterPrimitives]); the only Android-runtime input is
 * the API level read here. Runs at prepare/projection time, once per document
 * — never in the draw loop.
 */
internal actual fun reportDroppedEffectPrimitives(
    tree: List<Renderable>,
    onIssue: (SvgIssue) -> Unit,
) {
    reportAndroidDroppedFilterPrimitives(tree, Build.VERSION.SDK_INT, onIssue)
}
