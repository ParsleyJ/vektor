package com.parsleyj.vektor.samples

import com.parsleyj.vektor.core.path.PathCommand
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
        val path = blobPathData(1.3f).commands
        assertIs<PathCommand.MoveTo>(path.first())
        assertEquals(PathCommand.Close, path.last())
        assertEquals(BLOB_ANCHOR_COUNT, path.count { it is PathCommand.CubicTo })
    }

    @Test
    fun blob_anchors_stay_within_base_radius_plus_wobble() {
        val maxRadius = BLOB_BASE_RADIUS + BLOB_WOBBLE_AMPLITUDE
        val minRadius = BLOB_BASE_RADIUS - BLOB_WOBBLE_AMPLITUDE
        for (step in 0..20) {
            blobAnchors(step * 0.25f).forEach { anchor ->
                val dx = anchor.x - ANIMATED_CANVAS_CENTRE
                val dy = anchor.y - ANIMATED_CANVAS_CENTRE
                val radius = sqrt(dx * dx + dy * dy)
                assertTrue(radius <= maxRadius + TEST_DELTA && radius >= minRadius - TEST_DELTA, "radius $radius")
            }
        }
    }
}
