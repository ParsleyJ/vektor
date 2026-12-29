package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UseReachTest {
    @Test
    fun `explicit none does not make shapes context paint donors`() {
        val marker = Build.marker(persistentListOf(Build.rect(0f, 0f, 1f, 1f, style = Style(fill = Paint.ContextFill))), id = "m")
        val shape = Build.rect(0f, 0f, 10f, 10f, style = Style(markerStart = "", markerMid = "", markerEnd = ""))
        val withoutMarker = useReach(svgDocOf(marker, shape))
        val withMarker = useReach(svgDocOf(marker, shape.copy(style = Style(markerEnd = "m"))))

        assertTrue(withoutMarker.donors.isEmpty())
        assertFalse(withMarker.donors.isEmpty())
    }
}
