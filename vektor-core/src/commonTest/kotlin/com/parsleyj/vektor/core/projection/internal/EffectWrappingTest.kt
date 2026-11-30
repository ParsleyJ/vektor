package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.internal.ShapeGeometry
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.ProjectionMode
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Direct unit contracts for [EffectWrapping] (arch-review-2, task B), driven
 * with hand-built [Renderable] children and a test-built
 * [com.parsleyj.vektor.core.projection.ProjectionScope].
 *
 * Covers the [ProjectionMode.ClipSilhouette] no-op guard shared by all three
 * wraps, the mask outcomes ([wrap] mask-only), the filter opacity-hoist rule
 * ([wrap] filter-only), and marker placement/clip wiring ([EffectWrapping.withMarkers]).
 */
class EffectWrappingTest {
    // ---- wrap-silhouette-noop -----------------------------------------------------

    @Test
    fun `wrap returns raw unchanged in ClipSilhouette mode even with filter and mask styled`() {
        // A style that WOULD resolve a filter and a mask in Rendered mode; the
        // point of this test is that ClipSilhouette bypasses both without ever
        // consulting the scope's lowering seam (the default fail-on-invoke stub
        // from projectionTestScope is the guard).
        val style =
            Style(
                filter = FilterValue.Inline(persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 5f))),
                mask = MaskValue.Ref("does-not-matter"),
            )
        val raw = stubPathLike(Rect(0f, 0f, 10f, 10f))
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc)

        assertSame(raw, EffectWrapping.wrap(style, raw, scope, ProjectionMode.ClipSilhouette))
    }

    @Test
    fun `wrap returns null for a degenerate raw renderable regardless of mode`() {
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc)

        assertNull(EffectWrapping.wrap(Style(), null, scope, ProjectionMode.Rendered))
        assertNull(EffectWrapping.wrap(Style(), null, scope, ProjectionMode.ClipSilhouette))
    }

    @Test
    fun `withMarkers returns the shape unchanged in ClipSilhouette mode even when marker-start is set`() {
        val style = Style(markerStart = "m")
        val shape = stubPathLike(Rect(0f, 0f, 10f, 1f))
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc)

        val result = EffectWrapping.withMarkers(shape, shape, style, scope, ProjectionMode.ClipSilhouette)

        assertSame(shape, result, "clip-path children contribute only silhouette geometry; markers never attach")
    }

    // ---- wrap-mask-outcomes --------------------------------------------------------

    @Test
    fun `wrap returns the raw renderable unchanged when style carries no mask reference`() {
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc)
        val raw = stubPathLike(Rect(0f, 0f, 10f, 10f))

        assertSame(raw, EffectWrapping.wrap(Style(), raw, scope, ProjectionMode.Rendered))
    }

    @Test
    fun `a mask reference that resolves to coverage wraps raw in a single-child Container carrying the MaskSpec`() {
        val maskNode = Build.mask(children = persistentListOf(Build.circle(cx = 0f, cy = 0f, r = 1f)), id = "m")
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(maskNode)))
        val maskChild = stubPathLike(Rect(0f, 0f, 1f, 1f))
        val scope = projectionTestScope(doc, lower = renderedLowering { _, _ -> maskChild })
        val style = Style(mask = MaskValue.Ref("m"))
        val raw = stubPathLike(Rect(0f, 0f, 10f, 10f), ctm = Affine.translate(2f, 3f))

        val result = assertIs<Container>(EffectWrapping.wrap(style, raw, scope, ProjectionMode.Rendered))

        assertNotNull(result.mask, "a resolved mask coverage must be carried on the wrapper container")
        assertEquals(raw.ctm, result.ctm, "the wrapper inherits the child's own ctm")
        assertEquals(raw.localBounds, result.bounds, "a mask does not geometrically expand the content")
        val onlyChild = result.children.single()
        assertEquals(Affine.identity(), onlyChild.ctm, "the wrapped child's own ctm is reset to identity")
    }

    @Test
    fun `an empty mask reference makes wrap return null`() {
        val emptyMask = Build.mask(children = persistentListOf(), id = "empty")
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(emptyMask)))
        val scope = projectionTestScope(doc)
        val style = Style(mask = MaskValue.Ref("empty"))
        val raw = stubPathLike(Rect(0f, 0f, 10f, 10f))

        assertNull(EffectWrapping.wrap(style, raw, scope, ProjectionMode.Rendered))
    }

    // ---- wrap-filter-hoist ----------------------------------------------------------

    @Test
    fun `wrap returns the raw renderable unchanged when style carries no filter reference`() {
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc)
        val raw = stubPathLike(Rect(0f, 0f, 10f, 10f))

        assertSame(raw, EffectWrapping.wrap(Style(), raw, scope, ProjectionMode.Rendered))
    }

    @Test
    fun `an unresolvable filter reference leaves the raw renderable unchanged`() {
        // An empty inline primitive list is a filter reference that resolves to
        // nothing (mirrors FilterGraphResolutionTest's "empty inline primitive
        // list resolves to null").
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc)
        val style = Style(filter = FilterValue.Inline(persistentListOf()))
        val raw = stubPathLike(Rect(0f, 0f, 10f, 10f))

        assertSame(raw, EffectWrapping.wrap(style, raw, scope, ProjectionMode.Rendered))
    }

    @Test
    fun `a resolved filter hoists a filtered PathLike's sub-1 opacity onto the wrapper container`() {
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc)
        val style = Style(filter = FilterValue.Inline(persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 5f))))
        val raw = stubPathLike(Rect(0f, 0f, 100f, 100f)).copy(opacity = 0.5f)

        val result = assertIs<Container>(EffectWrapping.wrap(style, raw, scope, ProjectionMode.Rendered))

        assertNotNull(result.effect, "a resolved filter must be carried on the wrapper")
        assertEquals(0.5f, result.opacity, "the child's sub-1 opacity must hoist onto the wrapper container")
        // 3 * stdDeviation(5) = 15 padding on every side of the 100x100 bounds.
        assertEquals(Rect(-15f, -15f, 130f, 130f), result.bounds)
        val filteredChild = assertIs<PathLike>(result.children.single())
        assertEquals(1f, filteredChild.opacity, "the wrapped child's own opacity resets to 1 once hoisted")
    }

    // ---- withmarkers-placement --------------------------------------------------------

    @Test
    fun `markers append after the shape under the default paint order and carry the overflow clip`() {
        val markerNode = Build.marker(children = persistentListOf(), id = "m", markerUnits = MarkerUnits.USER_SPACE_ON_USE)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(markerNode)))
        val markerBody = stubContainer(Rect(0f, 0f, 3f, 3f))
        val scope = projectionTestScope(doc, lower = renderedLowering { _, _ -> markerBody })
        val style = Style(markerStart = "m")
        val shapePath = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f)))
        val shape = stubPathLike(bounds = Rect(0f, 0f, 10f, 1f), path = shapePath)

        val result = assertIs<Container>(EffectWrapping.withMarkers(shape, shape, style, scope, ProjectionMode.Rendered))

        assertEquals(
            listOf(shape.nodeId, markerBody.nodeId),
            result.children.map { it.nodeId },
            "the default FILL, STROKE, MARKERS order places the marker AFTER the shape",
        )
        val markerChild = assertIs<Container>(result.children[1])
        val expectedClip =
            ClipDefinition(
                children =
                    persistentListOf(
                        ClipChild(
                            path = ShapeGeometry.sharpRectPath(0f, 0f, 3f, 3f),
                            ctm = Affine.identity(),
                            fillRule = FillRule.NonZero,
                        ),
                    ),
            )
        assertEquals(expectedClip, markerChild.clip, "the default marker overflow:hidden clips to its viewport box")
    }

    @Test
    fun `a MARKERS-first paint-order places the marker before the shape`() {
        val markerNode = Build.marker(children = persistentListOf(), id = "m", markerUnits = MarkerUnits.USER_SPACE_ON_USE)
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf(markerNode)))
        val markerBody = stubContainer(Rect(0f, 0f, 3f, 3f))
        val scope = projectionTestScope(doc, lower = renderedLowering { _, _ -> markerBody })
        val style =
            Style(
                markerStart = "m",
                paintOrder = persistentListOf(PaintOrderSlot.MARKERS, PaintOrderSlot.FILL, PaintOrderSlot.STROKE),
            )
        val shapePath = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(10f, 0f)))
        val shape = stubPathLike(bounds = Rect(0f, 0f, 10f, 1f), path = shapePath)

        val result = assertIs<Container>(EffectWrapping.withMarkers(shape, shape, style, scope, ProjectionMode.Rendered))

        assertEquals(
            listOf(markerBody.nodeId, shape.nodeId),
            result.children.map { it.nodeId },
            "a MARKERS-first paint-order places the marker BEFORE the shape",
        )
    }

    @Test
    fun `withMarkers returns the shape unchanged when no marker property is set`() {
        val doc = Build.document(Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc)
        val shape = stubPathLike(Rect(0f, 0f, 10f, 1f))

        val result = EffectWrapping.withMarkers(shape, shape, Style(), scope, ProjectionMode.Rendered)

        assertSame(shape, result, "no marker-start/mid/end must return the shape byte-identical, unwrapped")
    }
}

private fun trivialPath(): PathData =
    PathData(
        persistentListOf(
            PathCommand.MoveTo(0f, 0f),
            PathCommand.LineTo(1f, 0f),
            PathCommand.LineTo(1f, 1f),
            PathCommand.LineTo(0f, 1f),
            PathCommand.Close,
        ),
    )

/** A minimal [PathLike] stub carrying only the fields [EffectWrapping] reads. */
private fun stubPathLike(
    bounds: Rect,
    ctm: Affine = Affine.identity(),
    path: PathData = trivialPath(),
): PathLike =
    PathLike(
        nodeId = NodeId.mint(),
        ctm = ctm,
        path = path,
        fill = ResolvedPaint.None,
        fillRule = FillRule.NonZero,
        stroke = null,
        bounds = bounds,
    )

/** A minimal empty [Container] stub, standing in for a lowered mask/marker body. */
private fun stubContainer(
    bounds: Rect,
    ctm: Affine = Affine.identity(),
): Container =
    Container(
        nodeId = NodeId.mint(),
        ctm = ctm,
        children = persistentListOf(),
        bounds = bounds,
    )
