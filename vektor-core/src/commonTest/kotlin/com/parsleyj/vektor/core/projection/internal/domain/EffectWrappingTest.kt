package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.MarkerUnits
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.internal.domain.ShapeGeometry
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.PaintOrderSlot
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * Direct unit contracts for [EffectWrapping], driven
 * with hand-built [Renderable] children and a test-built
 * [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope].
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
                filter =
                    FilterValue.Inline(
                        primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 5f)),
                    ),
                mask = MaskValue.Ref(id = "does-not-matter"),
            )
        val raw = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f))
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc = doc)

        assertSame(
            expected = raw,
            actual =
                EffectWrapping.wrap(
                    style = style,
                    raw = raw,
                    scope = scope,
                    mode = ProjectionMode.ClipSilhouette,
                    effectName = null,
                ),
        )
    }

    @Test
    fun `wrap returns null for a degenerate raw renderable regardless of mode`() {
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc = doc)

        assertNull(
            actual =
                EffectWrapping.wrap(
                    style = Style(),
                    raw = null,
                    scope = scope,
                    mode = ProjectionMode.Rendered,
                    effectName = null,
                ),
        )
        assertNull(
            actual =
                EffectWrapping.wrap(
                    style = Style(),
                    raw = null,
                    scope = scope,
                    mode = ProjectionMode.ClipSilhouette,
                    effectName = null,
                ),
        )
    }

    @Test
    fun `withMarkers returns the shape unchanged in ClipSilhouette mode even when marker-start is set`() {
        val style = Style(markerStart = "m")
        val shape = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 1f))
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc = doc)

        val result =
            EffectWrapping.withMarkers(
                shape = shape,
                style = style,
                scope = scope,
                mode = ProjectionMode.ClipSilhouette,
            )

        assertSame(
            expected = shape,
            actual = result,
            message = "clip-path children contribute only silhouette geometry; markers never attach",
        )
    }

    // ---- wrap-mask-outcomes --------------------------------------------------------

    @Test
    fun `wrap returns the raw renderable unchanged when style carries no mask reference`() {
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc = doc)
        val raw = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f))

        assertSame(
            expected = raw,
            actual =
                EffectWrapping.wrap(
                    style = Style(),
                    raw = raw,
                    scope = scope,
                    mode = ProjectionMode.Rendered,
                    effectName = null,
                ),
        )
    }

    @Test
    fun `a mask reference that resolves to coverage wraps raw in a single-child Container carrying the MaskSpec`() {
        val maskNode = Build.mask(children = persistentListOf(Build.circle(cx = 0f, cy = 0f, r = 1f)), id = "m")
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(maskNode)))
        val maskChild = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 1f, height = 1f))
        val scope = projectionTestScope(doc = doc, lower = renderedLowering { _, _ -> maskChild })
        val style = Style(mask = MaskValue.Ref(id = "m"))
        val raw =
            stubPathLike(
                bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                ctm = Affine.translate(tx = 2f, ty = 3f),
            )

        val result =
            assertIs<Container>(
                value =
                    EffectWrapping.wrap(
                        style = style,
                        raw = raw,
                        scope = scope,
                        mode = ProjectionMode.Rendered,
                        effectName = null,
                    ),
            )

        assertNotNull(
            actual = result.mask,
            message = "a resolved mask coverage must be carried on the wrapper container",
        )
        assertEquals(expected = raw.ctm, actual = result.ctm, message = "the wrapper inherits the child's own ctm")
        assertEquals(
            expected = raw.localBounds,
            actual = result.bounds,
            message = "a mask does not geometrically expand the content",
        )
        val onlyChild = result.children.single()
        assertEquals(
            expected = Affine.identity(),
            actual = onlyChild.ctm,
            message = "the wrapped child's own ctm is reset to identity",
        )
    }

    @Test
    fun `an empty mask reference makes wrap return null`() {
        val emptyMask = Build.mask(children = persistentListOf(), id = "empty")
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(emptyMask)))
        val scope = projectionTestScope(doc = doc)
        val style = Style(mask = MaskValue.Ref(id = "empty"))
        val raw = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f))

        assertNull(
            actual =
                EffectWrapping.wrap(
                    style = style,
                    raw = raw,
                    scope = scope,
                    mode = ProjectionMode.Rendered,
                    effectName = null,
                ),
        )
    }

    // ---- wrap-filter-hoist ----------------------------------------------------------

    @Test
    fun `wrap returns the raw renderable unchanged when style carries no filter reference`() {
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc = doc)
        val raw = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f))

        assertSame(
            expected = raw,
            actual =
                EffectWrapping.wrap(
                    style = Style(),
                    raw = raw,
                    scope = scope,
                    mode = ProjectionMode.Rendered,
                    effectName = null,
                ),
        )
    }

    @Test
    fun `an unresolvable filter reference leaves the raw renderable unchanged`() {
        // An empty inline primitive list is a filter reference that resolves to
        // nothing (mirrors FilterGraphResolutionTest's "empty inline primitive
        // list resolves to null").
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc = doc)
        val style = Style(filter = FilterValue.Inline(primitives = persistentListOf()))
        val raw = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f))

        assertSame(
            expected = raw,
            actual =
                EffectWrapping.wrap(
                    style = style,
                    raw = raw,
                    scope = scope,
                    mode = ProjectionMode.Rendered,
                    effectName = null,
                ),
        )
    }

    @Test
    fun `a resolved filter hoists a filtered PathLike's sub-1 opacity onto the wrapper container`() {
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc = doc)
        val style =
            Style(
                filter =
                    FilterValue.Inline(
                        primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 5f)),
                    ),
            )
        val raw = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 100f, height = 100f)).copy(opacity = 0.5f)

        val result =
            assertIs<Container>(
                value =
                    EffectWrapping.wrap(
                        style = style,
                        raw = raw,
                        scope = scope,
                        mode = ProjectionMode.Rendered,
                        effectName = null,
                    ),
            )

        assertNotNull(actual = result.effect, message = "a resolved filter must be carried on the wrapper")
        assertEquals(
            expected = 0.5f,
            actual = result.opacity,
            message = "the child's sub-1 opacity must hoist onto the wrapper container",
        )
        // 3 * stdDeviation(5) = 15 padding on every side of the 100x100 bounds.
        assertEquals(expected = Rect(x = -15f, y = -15f, width = 130f, height = 130f), actual = result.bounds)
        val filteredChild = assertIs<PathLike>(value = result.children.single())
        assertEquals(
            expected = 1f,
            actual = filteredChild.opacity,
            message = "the wrapped child's own opacity resets to 1 once hoisted",
        )
    }

    // ---- withmarkers-placement --------------------------------------------------------

    @Test
    fun `markers append after the shape under the default paint order and carry the overflow clip`() {
        val markerNode =
            Build.marker(
                children = persistentListOf(),
                id = "m",
                markerUnits = MarkerUnits.USER_SPACE_ON_USE,
            )
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(markerNode)))
        val markerBody = stubContainer(bounds = Rect(x = 0f, y = 0f, width = 3f, height = 3f))
        val scope = projectionTestScope(doc = doc, lower = renderedLowering { _, _ -> markerBody })
        val style = Style(markerStart = "m")
        val shapePath =
            PathData(
                commands = persistentListOf(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f)),
            )
        val shape = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 1f), path = shapePath)

        val result =
            assertIs<Container>(
                value =
                    EffectWrapping.withMarkers(
                        shape = shape,
                        style = style,
                        scope = scope,
                        mode = ProjectionMode.Rendered,
                    ),
            )

        assertEquals(
            expected = listOf(shape.nodeId, markerBody.nodeId),
            actual = result.children.map { it.nodeId },
            message = "the default FILL, STROKE, MARKERS order places the marker AFTER the shape",
        )
        val markerChild = assertIs<Container>(value = result.children[1])
        val expectedClip =
            ClipDefinition(
                children =
                    persistentListOf(
                        ClipChild(
                            path = ShapeGeometry.sharpRectPath(x = 0f, y = 0f, w = 3f, h = 3f),
                            ctm = Affine.identity(),
                            fillRule = FillRule.NonZero,
                        ),
                    ),
            )
        assertEquals(
            expected = expectedClip,
            actual = markerChild.clip,
            message = "the default marker overflow:hidden clips to its viewport box",
        )
    }

    @Test
    fun `a MARKERS-first paint-order places the marker before the shape`() {
        val markerNode =
            Build.marker(
                children = persistentListOf(),
                id = "m",
                markerUnits = MarkerUnits.USER_SPACE_ON_USE,
            )
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(markerNode)))
        val markerBody = stubContainer(bounds = Rect(x = 0f, y = 0f, width = 3f, height = 3f))
        val scope = projectionTestScope(doc = doc, lower = renderedLowering { _, _ -> markerBody })
        val style =
            Style(
                markerStart = "m",
                paintOrder = persistentListOf(PaintOrderSlot.MARKERS, PaintOrderSlot.FILL, PaintOrderSlot.STROKE),
            )
        val shapePath =
            PathData(
                commands = persistentListOf(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 10f, y = 0f)),
            )
        val shape = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 1f), path = shapePath)

        val result =
            assertIs<Container>(
                value =
                    EffectWrapping.withMarkers(
                        shape = shape,
                        style = style,
                        scope = scope,
                        mode = ProjectionMode.Rendered,
                    ),
            )

        assertEquals(
            expected = listOf(markerBody.nodeId, shape.nodeId),
            actual = result.children.map { it.nodeId },
            message = "a MARKERS-first paint-order places the marker BEFORE the shape",
        )
    }

    @Test
    fun `withMarkers returns the shape unchanged when no marker property is set`() {
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf()))
        val scope = projectionTestScope(doc = doc)
        val shape = stubPathLike(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 1f))

        val result =
            EffectWrapping.withMarkers(
                shape = shape,
                style = Style(),
                scope = scope,
                mode = ProjectionMode.Rendered,
            )

        assertSame(
            expected = shape,
            actual = result,
            message = "no marker-start/mid/end must return the shape byte-identical, unwrapped",
        )
    }
}

private fun trivialPath(): PathData =
    PathData(
        commands =
            persistentListOf(
                PathCommand.MoveTo(x = 0f, y = 0f),
                PathCommand.LineTo(x = 1f, y = 0f),
                PathCommand.LineTo(x = 1f, y = 1f),
                PathCommand.LineTo(x = 0f, y = 1f),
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
