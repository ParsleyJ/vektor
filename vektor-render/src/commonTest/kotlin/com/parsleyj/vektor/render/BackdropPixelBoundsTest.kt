package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.render.internal.outbound.backdropPixelBounds
import kotlin.test.Test
import kotlin.test.assertEquals

class BackdropPixelBoundsTest {
    @Test
    fun `fractional clamped bounds cover their device pixels`() {
        val bounds = backdropPixelBounds(Rect(12.25f, 4.5f, 5.5f, 2.75f))
        assertEquals(12, bounds.left)
        assertEquals(4, bounds.top)
        assertEquals(6, bounds.width)
        assertEquals(4, bounds.height)
    }
}
