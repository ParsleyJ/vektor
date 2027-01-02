package com.parsleyj.vektor.feature.rasterize.outbound.render

import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.infra.draw.assembly.reportDroppedEffectPrimitives
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.render.inbound.facade.DroppedEffectReporter

/** [DroppedEffectReporter] over this platform's [reportDroppedEffectPrimitives]. */
internal object PlatformDroppedEffectReporter : DroppedEffectReporter {
    override fun report(
        tree: List<Renderable>,
        onIssue: (SvgIssue) -> Unit,
    ) {
        reportDroppedEffectPrimitives(tree = tree, onIssue = onIssue)
    }
}
