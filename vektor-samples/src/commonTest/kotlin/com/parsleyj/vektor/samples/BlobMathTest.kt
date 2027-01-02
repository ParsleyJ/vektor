package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.path.PathCommand
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

private const val TEST_DELTA = 0.001f

/** Unit tests for the morphing blob's anchor placement and closed Catmull-Rom path. */
class BlobMathTest {
    @Test
    fun blob_path_is_a_closed_loop_of_one_cubic_per_anchor() {
        val path = blobPathData(phase = 1.3f).commands
        assertIs<PathCommand.MoveTo>(value = path.first())
        assertEquals(expected = PathCommand.Close, actual = path.last())
        assertEquals(expected = BLOB_ANCHOR_COUNT, actual = path.count { it is PathCommand.CubicTo })
    }

    @Test
    fun blob_anchors_stay_within_base_radius_plus_wobble() {
        val maxRadius = BLOB_BASE_RADIUS + BLOB_WOBBLE_AMPLITUDE
        val minRadius = BLOB_BASE_RADIUS - BLOB_WOBBLE_AMPLITUDE
        for (step in 0..20) {
            blobAnchors(phase = step * 0.25f).forEach { anchor ->
                val dx = anchor.x - ANIMATED_CANVAS_CENTRE
                val dy = anchor.y - ANIMATED_CANVAS_CENTRE
                val radius = sqrt(x = dx * dx + dy * dy)
                assertTrue(
                    actual = radius <= maxRadius + TEST_DELTA && radius >= minRadius - TEST_DELTA,
                    message = "radius $radius",
                )
            }
        }
    }
}
