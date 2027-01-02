package com.parsleyj.vektor.render

import com.parsleyj.vektor.render.internal.outbound.RenderTextMeasureCache
import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class TextMeasurementModuleGraphTest {
    @Test
    fun `text measurements belong to their holder`() {
        val first = RenderTextMeasureCache()
        val second = RenderTextMeasureCache()
        assertSame(first.measurer, first.measurer)
        assertNotSame(first.measurer, second.measurer)
    }
}
