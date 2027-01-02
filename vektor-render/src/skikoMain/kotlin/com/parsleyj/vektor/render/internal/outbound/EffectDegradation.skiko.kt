package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.scene.projection.Renderable

/**
 * Skiko actual of [reportDroppedEffectPrimitives]: a no-op. The Skiko
 * backend (`RenderWithEffect.skiko.kt`) lowers the ENTIRE filter graph to
 * Skia `ImageFilter`s — nothing is silently dropped, so there is no
 * degradation to report and the prepare path pays zero cost here.
 */
internal actual fun reportDroppedEffectPrimitives(
    tree: List<Renderable>,
    onIssue: (SvgIssue) -> Unit,
) {
    // Intentionally empty: Skiko applies every primitive (see KDoc).
}
