package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.render.internal.outbound.backdropPixelBounds
import kotlin.test.Test
import kotlin.test.assertEquals

class BackdropPixelBoundsTest {
    @Test
    fun `fractional clamped bounds cover their device pixels`() {
        val bounds = backdropPixelBounds(bounds = Rect(x = 12.25f, y = 4.5f, width = 5.5f, height = 2.75f))
        assertEquals(expected = 12, actual = bounds.left)
        assertEquals(expected = 4, actual = bounds.top)
        assertEquals(expected = 6, actual = bounds.width)
        assertEquals(expected = 4, actual = bounds.height)
    }
}
