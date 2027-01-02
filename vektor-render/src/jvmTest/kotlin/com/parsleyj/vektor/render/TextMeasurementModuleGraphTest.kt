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
        assertSame(expected = first.measurer, actual = first.measurer)
        assertNotSame(illegal = first.measurer, actual = second.measurer)
    }
}
