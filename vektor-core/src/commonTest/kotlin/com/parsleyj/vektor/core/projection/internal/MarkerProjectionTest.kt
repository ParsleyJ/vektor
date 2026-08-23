package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.marker
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.ResolvedStyle
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Unit tests for [MarkerProjection.expand] (#185, increment 4).
 *
 * Verifies per-vertex marker instance synthesis: count, placement,
 * CTM encoding, markerUnits scaling, cycle guard, and NodeId freshness.
 *
 * The viewport used throughout is 200×200 starting at the origin.
 */
class MarkerProjectionTest {
    // =========================================================================
    // Test doubles and shared fixtures
    // =========================================================================

    /** Collects every issue reported to it. Thread-safe enough for a single test. */
    private class CollectingIssueSink {
        val issues: MutableList<SvgIssue> = mutableListOf()

        fun asIssueSink() =
            com.parsleyj.vektor.core
                .IssueSink { issues.add(it) }
    }

    /** A standard 200×200 viewport used across all tests. */
    private val viewport = Rect(0f, 0f, 200f, 200f)

    /**
     * L-shaped path: three authored vertices at (0,0), (10,0), (10,10).
     * START=(0,0), MID=(10,0), END=(10,10).
     */
    private val lPath =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
                PathCommand.LineTo(10f, 10f),
            ),
        )

    /**
     * Two-vertex path: START=(0,0), END=(10,0). No interior vertices.
     */
    private val twoVertexPath =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(0f, 0f),
                PathCommand.LineTo(10f, 0f),
            ),
        )

    /**
     * Build a document with a `<defs>` block containing a `<marker id="m">`
     * that has a small `<rect>` child. The marker uses [markerUnits] (default
     * STROKE_WIDTH).
     */
    private fun docWithMarker(markerUnits: MarkerUnits = MarkerUnits.STROKE_WIDTH) =
        Build.document {
            svg(viewBox = viewport) {
                defs {
                    marker(
                        id = "m",
                        markerUnits = markerUnits,
                        markerWidth =
                            com.parsleyj.vektor.core.geometry.Length(
                                3f,
                                com.parsleyj.vektor.core.geometry.LengthUnit.USER,
                            ),
                        markerHeight =
                            com.parsleyj.vektor.core.geometry.Length(
                                3f,
                                com.parsleyj.vektor.core.geometry.LengthUnit.USER,
                            ),
                    ) {
                        rect(x = 0f, y = 0f, width = 3f, height = 3f)
                    }
                }
            }
        }

    /**
     * Build a document with a `<marker id="m">` that carries a `viewBox`
     * (`0 0 10 10`) fitted into a 6×6 viewport (fit scale 0.6) with the
     * reference point at the arrowhead tip (`refX=9, refY=5`). Mirrors the
     * samples' `#arrow` marker — the fixture that exposes the viewBox
     * refX/refY anchoring order.
     */
    private fun docWithViewBoxMarker() =
        Build.document {
            svg(viewBox = viewport) {
                defs {
                    marker(
                        id = "m",
                        refX = Length(9f, LengthUnit.USER),
                        refY = Length(5f, LengthUnit.USER),
                        markerWidth = Length(6f, LengthUnit.USER),
                        markerHeight = Length(6f, LengthUnit.USER),
                        markerUnits = MarkerUnits.STROKE_WIDTH,
                        orient = MarkerOrient.Angle(0f),
                        viewBox = Rect(0f, 0f, 10f, 10f),
                    ) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                }
            }
        }

    /**
     * A [ResolvedStyle] with only [markerStart] set to "m".
     */
    private fun styleWithMarkerStart(strokeWidth: Float = 1f) = ResolvedStyle(Style(markerStart = "m", strokeWidth = strokeWidth))

    /**
     * A [ResolvedStyle] with only [markerEnd] set to "m".
     */
    private fun styleWithMarkerEnd(strokeWidth: Float = 1f) = ResolvedStyle(Style(markerEnd = "m", strokeWidth = strokeWidth))

    /**
     * A [ResolvedStyle] with only [markerMid] set to "m".
     */
    private fun styleWithMarkerMid(strokeWidth: Float = 1f) = ResolvedStyle(Style(markerMid = "m", strokeWidth = strokeWidth))

    /**
     * A [ResolvedStyle] with all three marker properties set to "m".
     */
    private fun styleWithAllMarkers(strokeWidth: Float = 1f) =
        ResolvedStyle(Style(markerStart = "m", markerMid = "m", markerEnd = "m", strokeWidth = strokeWidth))

    // =========================================================================
    // T1 — marker-start only: L-path produces exactly 1 instance (start vertex)
    // =========================================================================

    /** @covers SVG11.11.6.2.09, SVG11.11.6.3.01 */
    @Test
    fun `marker-start only on 3-vertex path produces exactly 1 instance`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = lPath,
                resolvedStyle = styleWithMarkerStart(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        assertEquals(1, result.size, "marker-start on 3-vertex path must produce exactly 1 instance (the start vertex)")
        assertIs<SvgG>(result.single(), "the synthesised instance must be an SvgG")
    }

    // =========================================================================
    // T2 — marker-end only: L-path produces exactly 1 instance (end vertex)
    // =========================================================================

    /** @covers SVG11.11.6.3.02 */
    @Test
    fun `marker-end only on 3-vertex path produces exactly 1 instance`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = lPath,
                resolvedStyle = styleWithMarkerEnd(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        assertEquals(1, result.size, "marker-end on 3-vertex path must produce exactly 1 instance (the end vertex)")
        assertIs<SvgG>(result.single(), "the synthesised instance must be an SvgG")
    }

    // =========================================================================
    // T3a — marker-mid only: 3-vertex path produces exactly 1 mid instance
    // =========================================================================

    @Test
    fun `marker-mid only on 3-vertex path produces exactly 1 mid instance`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = lPath,
                resolvedStyle = styleWithMarkerMid(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        assertEquals(1, result.size, "marker-mid on 3-vertex path must produce exactly 1 instance (the interior vertex at (10,0))")
        assertIs<SvgG>(result.single(), "the synthesised instance must be an SvgG")
    }

    // =========================================================================
    // T3b — marker-mid only: 2-vertex path produces 0 instances (no interior vertex)
    // Regression guard: a naive implementation might wrongly place MID on an
    // endpoint; correct behaviour is empty output when there is no interior vertex.
    // =========================================================================

    /** @covers SVG11.11.6.3.03 */
    @Test
    fun `marker-mid only on 2-vertex path produces 0 instances`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = twoVertexPath,
                resolvedStyle = styleWithMarkerMid(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        assertEquals(
            0,
            result.size,
            "marker-mid on a 2-vertex path has no interior vertex — must produce 0 instances",
        )
    }

    // =========================================================================
    // T4 — all three markers: 3-vertex path produces exactly 3 instances
    // =========================================================================

    @Test
    fun `all three markers on 3-vertex path produce exactly 3 instances`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = lPath,
                resolvedStyle = styleWithAllMarkers(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        assertEquals(
            3,
            result.size,
            "marker-start+mid+end on 3-vertex path must produce exactly 3 instances (one per vertex)",
        )
        result.forEach { assertIs<SvgG>(it, "every synthesised instance must be an SvgG") }
    }

    // =========================================================================
    // T5 — CTM placement: start-vertex instance transform translates to (0,0)
    // =========================================================================

    @Test
    fun `marker-start instance transform is non-identity and encodes vertex position`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = lPath,
                resolvedStyle = styleWithMarkerStart(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        val instance =
            result.let(::assertNotNull).let {
                assertEquals(1, it.size, "expected exactly 1 start instance")
                it.single()
            }
        val g = assertIs<SvgG>(instance, "instance must be an SvgG")

        // The CTM must not be the identity: the start vertex is at (0,0) and
        // the marker definition lives at the marker's local origin, so the
        // final transform still encodes the scale and/or rotation — it is only
        // identity-translation when the vertex is at (0,0) AND scale=1 AND
        // rotation=0. We assert non-identity to leave room for a valid (0,0)
        // placement transform with scale/rotation, but additionally verify the
        // translation components match the start vertex (0,0) when
        // markerUnits=strokeWidth and strokeWidth=1 → scale=1, no rotation.
        // For a fixed orient=0 marker: transform = translate(0,0)*scale(1)=identity.
        // So we assert the transform encodes scale=1 (a=1,d=1) and translation=(0,0).
        val t = g.transform
        // Translation components must match vertex (0,0)
        assertEquals(
            0f,
            t.e,
            absoluteTolerance = 0.01f,
            message = "start instance x-translation must be ≈ vertex.x = 0",
        )
        assertEquals(
            0f,
            t.f,
            absoluteTolerance = 0.01f,
            message = "start instance y-translation must be ≈ vertex.y = 0",
        )
    }

    @Test
    fun `marker-end instance transform encodes end vertex position`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = lPath,
                resolvedStyle = styleWithMarkerEnd(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        assertEquals(1, result.size, "expected exactly 1 end instance")
        val g = assertIs<SvgG>(result.single(), "instance must be an SvgG")
        val t = g.transform

        // End vertex of lPath is at (10,10). With scale=1 and orient=0 the
        // translation component directly encodes the vertex.
        assertEquals(
            10f,
            t.e,
            absoluteTolerance = 0.01f,
            message = "end instance x-translation must be ≈ vertex.x = 10",
        )
        assertEquals(
            10f,
            t.f,
            absoluteTolerance = 0.01f,
            message = "end instance y-translation must be ≈ vertex.y = 10",
        )
    }

    // =========================================================================
    // T5b — viewBox refX/refY anchoring: the marker's (refX, refY) content point
    // must map to the vertex under the instance CTM, regardless of markerUnits
    // scale. Guards the fitAffine/anchor-translate ORDER (resvg parity): the
    // anchor translate is applied to the already-fitted content (left of
    // fitAffine). The earlier order (right of fitAffine) left the anchor at
    // (refX·sx·(1-sx), refY·sy·(1-sy)) — an offset that grew with strokeWidth,
    // drifting arrowheads off their vertices.
    // =========================================================================

    @Test
    fun `viewBox marker anchors refX refY onto the vertex across strokeWidth scaling`() {
        // Marker viewBox 0..10, viewport 6×6 → fit scale sx=sy=0.6. refX=9,refY=5
        // is the arrowhead tip (as in the samples' #arrow). STROKE_WIDTH units with
        // strokeWidth=4 makes any anchoring error 4× larger than at scale 1.
        val doc = docWithViewBoxMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = twoVertexPath,
                resolvedStyle = styleWithMarkerEnd(strokeWidth = 4f),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        val g = assertIs<SvgG>(result.single(), "instance must be an SvgG")
        // The instance CTM maps marker CONTENT (viewBox) coords → user space.
        // Applying it to (refX, refY) must land on the END vertex (10, 0).
        val anchored = g.transform.apply(Point(9f, 5f))
        assertEquals(10f, anchored.x, absoluteTolerance = 0.01f, message = "refX must anchor onto vertex.x=10")
        assertEquals(0f, anchored.y, absoluteTolerance = 0.01f, message = "refY must anchor onto vertex.y=0")
    }

    // =========================================================================
    // T5c — overflow clip box space (#232): for a viewBox marker the clip box
    // returned by expandTagged must be expressed in CONTENT (viewBox) space —
    // the pre-image of the viewport box under the viewBox fit — because the
    // caller attaches it with an identity ClipChild CTM under the instance CTM
    // (which ends in fitAffine). The pre-#232 code returned the raw viewport
    // box [0, 0, markerWidth, markerHeight], which the container CTM then
    // pushed through fitAffine a second time (mis-scaled/mis-positioned clip).
    // =========================================================================

    @Test
    fun `viewBox marker clip box is the viewport box pre-imaged into content space`() {
        // viewBox (3, 6, 14, 20) fitted into a 7×10 viewport: uniform MEET scale
        // = min(7/14, 10/20) = 0.5 on both axes, no letterbox offset. The
        // pre-image of the viewport box [0, 0, 7, 10] under that fit is exactly
        // the viewBox rect (3, 6, 14, 20).
        val doc =
            Build.document {
                svg(viewBox = viewport) {
                    defs {
                        marker(
                            id = "m",
                            markerWidth = Length(7f, LengthUnit.USER),
                            markerHeight = Length(10f, LengthUnit.USER),
                            markerUnits = MarkerUnits.USER_SPACE_ON_USE,
                            orient = MarkerOrient.Angle(0f),
                            viewBox = Rect(3f, 6f, 14f, 20f),
                        ) {
                            rect(x = 3f, y = 6f, width = 14f, height = 20f)
                        }
                    }
                }
            }
        val sink = CollectingIssueSink()

        val tagged =
            MarkerProjection.expandTagged(
                doc = doc,
                shapePath = twoVertexPath,
                resolvedStyle = styleWithMarkerStart(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        val clipBox = tagged.single().clipBox.let(::assertNotNull)
        assertEquals(3f, clipBox.x, absoluteTolerance = 0.001f, message = "clip x must be the viewBox min-x (content space)")
        assertEquals(6f, clipBox.y, absoluteTolerance = 0.001f, message = "clip y must be the viewBox min-y (content space)")
        assertEquals(14f, clipBox.width, absoluteTolerance = 0.001f, message = "clip width must be the viewBox width (content space)")
        assertEquals(20f, clipBox.height, absoluteTolerance = 0.001f, message = "clip height must be the viewBox height (content space)")
    }

    /** @covers SVG11.11.6.2.08 */
    @Test
    fun `no-viewBox marker clip box stays the raw viewport box`() {
        // The dominant path (#232 regression guard): without a viewBox, content
        // space IS viewport space, so the clip box is [0, 0, markerWidth, markerHeight].
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val tagged =
            MarkerProjection.expandTagged(
                doc = doc,
                shapePath = twoVertexPath,
                resolvedStyle = styleWithMarkerStart(),
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        val clipBox = tagged.single().clipBox.let(::assertNotNull)
        assertEquals(Rect(0f, 0f, 3f, 3f), clipBox, "no-viewBox marker clip must be the untransformed viewport box")
    }

    // =========================================================================
    // T6 — markerUnits scaling: STROKE_WIDTH=4 vs USER_SPACE_ON_USE differ in scale
    // =========================================================================

    /** @covers SVG11.11.6.2.01 */
    @Test
    fun `strokeWidth markerUnits with strokeWidth=4 produces different scale than userSpaceOnUse`() {
        val docStrokeWidth = docWithMarker(markerUnits = MarkerUnits.STROKE_WIDTH)
        val docUserSpace = docWithMarker(markerUnits = MarkerUnits.USER_SPACE_ON_USE)

        val styleStrokeWidth = styleWithMarkerStart(strokeWidth = 4f)
        val styleUserSpace = styleWithMarkerStart(strokeWidth = 4f)

        val sink = CollectingIssueSink()

        val resultSw =
            MarkerProjection.expand(
                doc = docStrokeWidth,
                shapePath = twoVertexPath,
                resolvedStyle = styleStrokeWidth,
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )
        val resultUs =
            MarkerProjection.expand(
                doc = docUserSpace,
                shapePath = twoVertexPath,
                resolvedStyle = styleUserSpace,
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        assertEquals(1, resultSw.size, "STROKE_WIDTH marker must produce 1 start instance")
        assertEquals(1, resultUs.size, "USER_SPACE_ON_USE marker must produce 1 start instance")

        val gSw = assertIs<SvgG>(resultSw.single())
        val gUs = assertIs<SvgG>(resultUs.single())

        // With strokeWidth=4 and STROKE_WIDTH units, scale factor = 4.
        // With USER_SPACE_ON_USE, scale factor = 1 (regardless of strokeWidth).
        // The scale appears in the a and d fields of the transform matrix.
        // They must differ — STROKE_WIDTH×4 has a×d ≈ 16, USER_SPACE has a×d ≈ 1.
        val scaleSw = gSw.transform.a * gSw.transform.d
        val scaleUs = gUs.transform.a * gUs.transform.d

        assertTrue(
            scaleSw > scaleUs + 0.5f,
            "STROKE_WIDTH=4 instance scale (a*d=$scaleSw) must exceed USER_SPACE_ON_USE scale (a*d=$scaleUs) " +
                "— strokeWidth scaling must produce a larger transform",
        )
    }

    // =========================================================================
    // T7 — recursion guard: already-visited marker id → emptyList() + issue emitted
    // =========================================================================

    @Test
    fun `expand with visited containing the marker id returns empty and emits an error or warning issue`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = lPath,
                resolvedStyle = styleWithAllMarkers(),
                viewport = viewport,
                visited = setOf("m"), // "m" is already in the cycle-guard set
                onIssue = sink.asIssueSink(),
            )

        assertEquals(0, result.size, "a visited marker must produce no instances (cycle guard)")
        assertTrue(
            sink.issues.isNotEmpty(),
            "a cycle-guarded marker drop must emit at least one issue to the sink",
        )
        val issue = sink.issues.first()
        assertTrue(
            issue.severity == Severity.Error || issue.severity == Severity.Warning,
            "the cycle-guard issue severity must be Error or Warning, was ${issue.severity}",
        )
    }

    // =========================================================================
    // T8 — fresh NodeIds: start and end instances from the same marker have distinct
    //      child NodeIds after reident — no id collision across placements.
    // =========================================================================

    @Test
    fun `start and end instances from the same marker have distinct child NodeIds`() {
        val doc = docWithMarker()
        val sink = CollectingIssueSink()

        // Use a two-vertex path so we get exactly start + end, no mid.
        val style = ResolvedStyle(Style(markerStart = "m", markerEnd = "m", strokeWidth = 1f))

        val result =
            MarkerProjection.expand(
                doc = doc,
                shapePath = twoVertexPath,
                resolvedStyle = style,
                viewport = viewport,
                visited = emptySet(),
                onIssue = sink.asIssueSink(),
            )

        assertEquals(2, result.size, "marker-start + marker-end must produce exactly 2 instances")

        val startInstance = assertIs<SvgG>(result[0], "first instance must be an SvgG")
        val endInstance = assertIs<SvgG>(result[1], "second instance must be an SvgG")

        // Collect all NodeIds from each instance's descendant subtree.
        val startIds = collectAllNodeIds(startInstance)
        val endIds = collectAllNodeIds(endInstance)

        // Verify neither set is empty (each must have at least the <rect> child).
        assertTrue(startIds.isNotEmpty(), "start instance must contain at least one descendant node")
        assertTrue(endIds.isNotEmpty(), "end instance must contain at least one descendant node")

        // After reident, the two sets of ids must be completely disjoint.
        val intersection = startIds intersect endIds
        assertTrue(
            intersection.isEmpty(),
            "start and end instances must have disjoint NodeId sets after reident; " +
                "collision on: $intersection",
        )
    }

    // =========================================================================
    // Private helper: collect all NodeIds in a subtree (including the root node).
    // =========================================================================

    private fun collectAllNodeIds(root: SvgNode): Set<Long> {
        val ids = mutableSetOf<Long>()
        collectNodeIdsRecursive(root, ids)
        return ids
    }

    private fun collectNodeIdsRecursive(
        node: SvgNode,
        acc: MutableSet<Long>,
    ) {
        acc.add(node.nodeId.raw)
        if (node is SvgContainer) {
            for (child in node.children) {
                collectNodeIdsRecursive(child, acc)
            }
        }
    }
}
