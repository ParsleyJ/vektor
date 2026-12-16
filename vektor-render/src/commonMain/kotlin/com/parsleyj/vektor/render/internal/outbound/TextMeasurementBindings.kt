package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.text.TextMeasurer

/**
 * Provision of the headless measurer to [com.parsleyj.vektor.VektorRasterizer]:
 * a stateless `single` in [com.parsleyj.vektor.render.internal.di.RenderKoin], looked up once as
 * [com.parsleyj.vektor.render.internal.di.RenderKoin.headlessTextMeasurement]. Each [measurer] call asks
 * `platformTextMeasurer` again, so the Skiko measurer is still built lazily on
 * first use, still shared, and still `null` when construction fails.
 */
internal fun interface HeadlessTextMeasurement {
    /** The platform's headless measurer, or `null` where there is none. */
    public fun measurer(): TextMeasurer?
}
