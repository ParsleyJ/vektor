package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.path.PathCommand.Close
import com.parsleyj.vektor.document.path.PathCommand.CubicTo
import com.parsleyj.vektor.document.path.PathCommand.LineTo
import com.parsleyj.vektor.document.path.PathCommand.MoveTo
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for [PathData.markerVertices], verifying the per-command vertex-walk
 * behaviour.
 *
 * Direction-vector convention used throughout:
 *   - [MarkerVertex.inDir] and [MarkerVertex.outDir] are RAW (un-normalized)
 *     vectors in path-local space.
 *   - We compare **normalized** directions (unit vectors) so the test is
 *     insensitive to the magnitude of the raw vector.
 *   - A zero raw vector (absent tangent) is asserted via [assertZero].
 *
 * Helper [assertDirCloseTo] normalizes the actual raw direction and compares
 * components within [epsilon].
 */
class MarkerVertexWalkTest {
    // ─────────────────────────────────────────────────────────────────────────
    // V1  `M0,0 L10,0` — a single horizontal line
    //
    //     Expected: 2 vertices.
    //       v0: point(0,0),  inDir=zero (subpath start), outDir→dir(1,0)
    //       v1: point(10,0), inDir→dir(1,0),             outDir=zero (subpath end)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `markerVertices single horizontal line has 2 vertices`() {
        val vertices = lineH().markerVertices()
        assertEquals(expected = 2, actual = vertices.size, message = "M0,0 L10,0 must produce exactly 2 vertices")
    }

    @Test
    fun `markerVertices single horizontal line start vertex is at origin`() {
        val v0 = lineH().markerVertices()[0]
        assertCloseTo(expected = 0f, actual = v0.point.x, message = "v0.point.x")
        assertCloseTo(expected = 0f, actual = v0.point.y, message = "v0.point.y")
    }

    @Test
    fun `markerVertices single horizontal line end vertex is at 10 0`() {
        val v1 = lineH().markerVertices()[1]
        assertCloseTo(expected = 10f, actual = v1.point.x, message = "v1.point.x")
        assertCloseTo(expected = 0f, actual = v1.point.y, message = "v1.point.y")
    }

    @Test
    fun `markerVertices single horizontal line start vertex inDir is zero`() {
        // Subpath start: no segment feeds the vertex, so inDir must be the zero vector.
        val v0 = lineH().markerVertices()[0]
        assertZero(raw = v0.inDir, label = "v0.inDir must be zero at subpath start")
    }

    @Test
    fun `markerVertices single horizontal line start vertex outDir points right`() {
        // The segment (0,0)→(10,0) leaves v0 in the +x direction.
        val v0 = lineH().markerVertices()[0]
        assertDirCloseTo(expectedX = 1f, expectedY = 0f, raw = v0.outDir, label = "v0.outDir")
    }

    @Test
    fun `markerVertices single horizontal line end vertex inDir points right`() {
        // The segment (0,0)→(10,0) arrives at v1 from the left.
        val v1 = lineH().markerVertices()[1]
        assertDirCloseTo(expectedX = 1f, expectedY = 0f, raw = v1.inDir, label = "v1.inDir")
    }

    @Test
    fun `markerVertices single horizontal line end vertex outDir is zero`() {
        // Subpath end: no segment leaves v1, so outDir must be the zero vector.
        val v1 = lineH().markerVertices()[1]
        assertZero(raw = v1.outDir, label = "v1.outDir must be zero at subpath end")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // V2  `M0,0 L10,0 L10,10` — two segments forming a right-angle corner
    //
    //     Expected: 3 vertices.
    //       v0: point(0,0),   inDir=zero, outDir→dir(1,0)
    //       v1: point(10,0),  inDir→dir(1,0), outDir→dir(0,1)
    //       v2: point(10,10), inDir→dir(0,1), outDir=zero
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `markerVertices L-path has 3 vertices`() {
        val vertices = lPath().markerVertices()
        assertEquals(
            expected = 3,
            actual = vertices.size,
            message = "M0,0 L10,0 L10,10 must produce exactly 3 vertices",
        )
    }

    @Test
    fun `markerVertices L-path corner vertex has inDir pointing right`() {
        // The first segment (0,0)→(10,0) arrives at the corner in the +x direction.
        val v1 = lPath().markerVertices()[1]
        assertDirCloseTo(expectedX = 1f, expectedY = 0f, raw = v1.inDir, label = "v1.inDir (corner, incoming)")
    }

    @Test
    fun `markerVertices L-path corner vertex has outDir pointing down`() {
        // The second segment (10,0)→(10,10) leaves the corner in the +y direction.
        val v1 = lPath().markerVertices()[1]
        assertDirCloseTo(expectedX = 0f, expectedY = 1f, raw = v1.outDir, label = "v1.outDir (corner, outgoing)")
    }

    @Test
    fun `markerVertices L-path corner vertex point is at 10 0`() {
        val v1 = lPath().markerVertices()[1]
        assertCloseTo(expected = 10f, actual = v1.point.x, message = "v1.point.x")
        assertCloseTo(expected = 0f, actual = v1.point.y, message = "v1.point.y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // V3  `M0,0 C0,5 5,10 10,10` — cubic Bézier
    //
    //     Expected: 2 vertices.
    //       v0: point(0,0),   inDir=zero (subpath start)
    //           outDir = first_control − start = (0,5)−(0,0) = (0,5) → dir(0,1)
    //       v1: point(10,10), outDir=zero (subpath end)
    //           inDir = end − last_control = (10,10)−(5,10) = (5,0) → dir(1,0)
    //
    //     SVG tangent rule: the leaving tangent of a cubic is P1−P0; the
    //     arriving tangent is P3−P2.
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `markerVertices cubic has 2 vertices`() {
        val vertices = cubicPath().markerVertices()
        assertEquals(
            expected = 2,
            actual = vertices.size,
            message = "M0,0 C0,5 5,10 10,10 must produce exactly 2 vertices",
        )
    }

    @Test
    fun `markerVertices cubic start vertex inDir is zero`() {
        val v0 = cubicPath().markerVertices()[0]
        assertZero(raw = v0.inDir, label = "v0.inDir must be zero at subpath start")
    }

    @Test
    fun `markerVertices cubic start vertex outDir reflects first control tangent`() {
        // Leaving tangent of cubic: P1 − P0 = (0,5) − (0,0) = (0,5) → dir(0,1).
        val v0 = cubicPath().markerVertices()[0]
        assertDirCloseTo(expectedX = 0f, expectedY = 1f, raw = v0.outDir, label = "v0.outDir (cubic leaving tangent)")
    }

    @Test
    fun `markerVertices cubic end vertex outDir is zero`() {
        val v1 = cubicPath().markerVertices()[1]
        assertZero(raw = v1.outDir, label = "v1.outDir must be zero at subpath end")
    }

    @Test
    fun `markerVertices cubic end vertex inDir reflects last control tangent`() {
        // Arriving tangent of cubic: P3 − P2 = (10,10) − (5,10) = (5,0) → dir(1,0).
        val v1 = cubicPath().markerVertices()[1]
        assertDirCloseTo(expectedX = 1f, expectedY = 0f, raw = v1.inDir, label = "v1.inDir (cubic arriving tangent)")
    }

    @Test
    fun `markerVertices cubic end vertex point is at 10 10`() {
        val v1 = cubicPath().markerVertices()[1]
        assertCloseTo(expected = 10f, actual = v1.point.x, message = "v1.point.x")
        assertCloseTo(expected = 10f, actual = v1.point.y, message = "v1.point.y")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // V4  `M0,0 L10,0 Z` — closed subpath
    //
    //     The Z command draws a line from the last point (10,0) back to the
    //     subpath start (0,0). SVG requires that a closed subpath re-adjusts
    //     the join so the start vertex's inDir and the end vertex's outDir
    //     both reflect the closing chord.
    //
    //     Closing chord direction: (0,0) − (10,0) = (−10,0) → dir(−1,0).
    //     Minimum assertions:
    //       - vertex count is 2 (M + L only; Z adjusts the existing joints)
    //         OR 3 (some impls emit the close vertex explicitly) — we assert ≥ 2.
    //       - The start vertex's inDir is NON-ZERO (the close feeds it a chord).
    //
    //     Note: SVG spec says a closed subpath treats the first vertex as a MID
    //     joint, giving it both an inDir (from Z) and an outDir (from the first
    //     explicit segment). We pin the count and the non-zero inDir; the exact
    //     direction is pinned separately.
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `markerVertices closed line has at least 2 vertices`() {
        val vertices = closedLinePath().markerVertices()
        assertTrue(
            actual = vertices.size >= 2,
            message = "M0,0 L10,0 Z must produce at least 2 vertices; got ${vertices.size}",
        )
    }

    @Test
    fun `markerVertices closed line start vertex inDir is non-zero`() {
        // Z feeds the start vertex a closing chord, so its inDir must be non-zero.
        val v0 = closedLinePath().markerVertices()[0]
        val mag = hypot(x = v0.inDir.x, y = v0.inDir.y)
        assertFalse(
            actual = mag == 0f,
            message = "closed subpath start vertex must have non-zero inDir from Z chord; got ${v0.inDir}",
        )
    }

    /** @covers SVG11.11.6.4.05 */
    @Test
    fun `markerVertices closed line start vertex inDir reflects closing chord direction`() {
        // Closing chord: (10,0)→(0,0) = direction (−1,0).
        val v0 = closedLinePath().markerVertices()[0]
        assertDirCloseTo(
            expectedX = -1f,
            expectedY = 0f,
            raw = v0.inDir,
            label = "v0.inDir must reflect Z closing chord direction",
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // V5  Two subpaths `M0,0 L10,0 M20,20 L30,20`
    //
    //     Expected: 4 vertices.
    //       v0: point(0,0),   inDir=zero (subpath 1 start), outDir→dir(1,0)
    //       v1: point(10,0),  inDir→dir(1,0), outDir=zero  (subpath 1 end)
    //       v2: point(20,20), inDir=zero (subpath 2 start), outDir→dir(1,0)
    //       v3: point(30,20), inDir→dir(1,0), outDir=zero  (subpath 2 end)
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `markerVertices two subpaths has 4 vertices`() {
        val vertices = twoSubpaths().markerVertices()
        assertEquals(expected = 4, actual = vertices.size, message = "two-subpath path must produce 4 vertices")
    }

    /** @covers SVG11.8.3.2.02 */
    @Test
    fun `markerVertices two subpaths second subpath start vertex inDir is zero`() {
        // M20,20 starts a new subpath: no segment feeds it.
        val v2 = twoSubpaths().markerVertices()[2]
        assertZero(raw = v2.inDir, label = "v2.inDir must be zero (new subpath start at M20,20)")
    }

    @Test
    fun `markerVertices two subpaths first subpath end vertex outDir is zero`() {
        // v1 at (10,0) is the final vertex of subpath 1: nothing leaves it.
        val v1 = twoSubpaths().markerVertices()[1]
        assertZero(raw = v1.outDir, label = "v1.outDir must be zero (subpath 1 end)")
    }

    @Test
    fun `markerVertices two subpaths second subpath start point is at 20 20`() {
        val v2 = twoSubpaths().markerVertices()[2]
        assertCloseTo(expected = 20f, actual = v2.point.x, message = "v2.point.x")
        assertCloseTo(expected = 20f, actual = v2.point.y, message = "v2.point.y")
    }

    @Test
    fun `markerVertices two subpaths second subpath end vertex inDir points right`() {
        val v3 = twoSubpaths().markerVertices()[3]
        assertDirCloseTo(expectedX = 1f, expectedY = 0f, raw = v3.inDir, label = "v3.inDir")
    }

    // ─────────────────────────────────────────────────────────────────────────
    // V6  Zero-length segment `M5,5 L5,5` — degenerate (coincident endpoints)
    //
    //     Expected: 2 vertices, both at (5,5), with zero in/out directions.
    //     Must not produce NaN in any component — the degenerate vertex
    //     convention says zero-vector, not NaN.
    // ─────────────────────────────────────────────────────────────────────────

    @Test
    fun `markerVertices zero-length segment has 2 vertices`() {
        val vertices = zeroLengthPath().markerVertices()
        assertEquals(expected = 2, actual = vertices.size, message = "M5,5 L5,5 must produce exactly 2 vertices")
    }

    @Test
    fun `markerVertices zero-length segment has no NaN in directions`() {
        val vertices = zeroLengthPath().markerVertices()
        for (idx in vertices.indices) {
            val v = vertices[idx]
            assertFalse(actual = v.inDir.x.isNaN(), message = "v$idx.inDir.x must not be NaN")
            assertFalse(actual = v.inDir.y.isNaN(), message = "v$idx.inDir.y must not be NaN")
            assertFalse(actual = v.outDir.x.isNaN(), message = "v$idx.outDir.x must not be NaN")
            assertFalse(actual = v.outDir.y.isNaN(), message = "v$idx.outDir.y must not be NaN")
        }
    }

    @Test
    fun `markerVertices zero-length segment both vertices have zero directions`() {
        // A coincident endpoint has a zero-length chord — both in/out directions
        // must be the zero vector (the absent-tangent sentinel).
        val vertices = zeroLengthPath().markerVertices()
        for (idx in vertices.indices) {
            val v = vertices[idx]
            assertZero(raw = v.inDir, label = "v$idx.inDir must be zero on degenerate segment")
            assertZero(raw = v.outDir, label = "v$idx.outDir must be zero on degenerate segment")
        }
    }

    @Test
    fun `markerVertices zero-length segment vertices are at 5 5`() {
        val vertices = zeroLengthPath().markerVertices()
        for (idx in vertices.indices) {
            val v = vertices[idx]
            assertCloseTo(expected = 5f, actual = v.point.x, message = "v$idx.point.x")
            assertCloseTo(expected = 5f, actual = v.point.y, message = "v$idx.point.y")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Path fixtures
    // ─────────────────────────────────────────────────────────────────────────

    /** `M0,0 L10,0` */
    private fun lineH(): PathData =
        PathData(commands = persistentListOf(MoveTo(x = 0f, y = 0f), LineTo(x = 10f, y = 0f)))

    /** `M0,0 L10,0 L10,10` */
    private fun lPath(): PathData =
        PathData(commands = persistentListOf(MoveTo(x = 0f, y = 0f), LineTo(x = 10f, y = 0f), LineTo(x = 10f, y = 10f)))

    /** `M0,0 C0,5 5,10 10,10` */
    private fun cubicPath(): PathData =
        PathData(
            commands =
                persistentListOf(
                    MoveTo(x = 0f, y = 0f),
                    CubicTo(x1 = 0f, y1 = 5f, x2 = 5f, y2 = 10f, x = 10f, y = 10f),
                ),
        )

    /** `M0,0 L10,0 Z` */
    private fun closedLinePath(): PathData =
        PathData(commands = persistentListOf(MoveTo(x = 0f, y = 0f), LineTo(x = 10f, y = 0f), Close))

    /** `M0,0 L10,0 M20,20 L30,20` */
    private fun twoSubpaths(): PathData =
        PathData(
            commands =
                persistentListOf(
                    MoveTo(x = 0f, y = 0f),
                    LineTo(x = 10f, y = 0f),
                    MoveTo(x = 20f, y = 20f),
                    LineTo(x = 30f, y = 20f),
                ),
        )

    /** `M5,5 L5,5` — coincident endpoints */
    private fun zeroLengthPath(): PathData =
        PathData(commands = persistentListOf(MoveTo(x = 5f, y = 5f), LineTo(x = 5f, y = 5f)))
}

// ─────────────────────────────────────────────────────────────────────────────
// Private direction-comparison helpers (file-level, not local functions)
// ─────────────────────────────────────────────────────────────────────────────

/**
 * Asserts that [raw] is the zero vector (both components exactly 0f).
 * The absent-tangent sentinel must be zero, not epsilon-small.
 */
private fun assertZero(
    raw: Point,
    label: String,
) {
    assertTrue(
        actual = raw.x == 0f && raw.y == 0f,
        message = "$label: expected zero vector but got (${raw.x}, ${raw.y})",
    )
}

/**
 * Normalizes [raw] to a unit vector and asserts its components are within
 * [epsilon] of ([expectedX], [expectedY]).
 *
 * Precondition: [raw] must be non-zero (call [assertZero] first for the
 * zero-vector case; calling this on a zero vector would cause a division
 * by zero).
 */
private fun assertDirCloseTo(
    expectedX: Float,
    expectedY: Float,
    raw: Point,
    label: String,
    epsilon: Float = 1e-3f,
) {
    val mag = hypot(x = raw.x, y = raw.y)
    assertFalse(actual = mag == 0f, message = "$label: raw direction is zero but a non-zero direction was expected")
    val nx = raw.x / mag
    val ny = raw.y / mag
    assertCloseTo(expected = expectedX, actual = nx, epsilon = epsilon, message = "$label.x (normalized)")
    assertCloseTo(expected = expectedY, actual = ny, epsilon = epsilon, message = "$label.y (normalized)")
}
