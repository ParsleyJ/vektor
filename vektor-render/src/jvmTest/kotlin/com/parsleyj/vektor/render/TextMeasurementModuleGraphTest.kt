package com.parsleyj.vektor.render

import com.parsleyj.vektor.render.internal.di.RenderKoin
import com.parsleyj.vektor.render.internal.di.renderModule
import com.parsleyj.vektor.render.internal.outbound.HeadlessTextMeasurement
import com.parsleyj.vektor.render.internal.outbound.platformTextMeasurer
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * Graph check for the [HeadlessTextMeasurement] binding in [renderModule]
 * (ADR-0030): one stateless `single` whose measurer is the shared platform
 * measurer, in a fresh container and in [RenderKoin].
 */
class TextMeasurementModuleGraphTest {
    @Test
    fun `render module binds one headless text measurement serving the shared measurer`() {
        val koin = koinApplication { modules(renderModule) }.koin

        assertEquals(1, koin.getAll<HeadlessTextMeasurement>().size)
        assertSame(koin.get<HeadlessTextMeasurement>(), koin.get<HeadlessTextMeasurement>())
        assertSame(platformTextMeasurer(), koin.get<HeadlessTextMeasurement>().measurer())
        assertSame(platformTextMeasurer(), RenderKoin.headlessTextMeasurement.measurer())
    }
}
