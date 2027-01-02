package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UseReachTest {
    @Test
    fun `explicit none does not make shapes context paint donors`() {
        val marker =
            Build.marker(
                children =
                    persistentListOf(
                        Build.rect(x = 0f, y = 0f, width = 1f, height = 1f, style = Style(fill = Paint.ContextFill)),
                    ),
                id = "m",
            )
        val shape =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(markerStart = "", markerMid = "", markerEnd = ""),
            )
        val withoutMarker = useReach(doc = svgDocOf(marker, shape))
        val withMarker = useReach(doc = svgDocOf(marker, shape.withStyleOf(style = Style(markerEnd = "m"))))

        assertTrue(actual = withoutMarker.donors.isEmpty())
        assertFalse(actual = withMarker.donors.isEmpty())
    }
}
