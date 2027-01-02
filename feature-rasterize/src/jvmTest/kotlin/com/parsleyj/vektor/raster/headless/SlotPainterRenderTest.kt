package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.SlotUnderlyingKind
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.raster.SlotPainter
import com.parsleyj.vektor.raster.drawTree
import com.parsleyj.vektor.infra.draw.assembly.toPath
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.document.paint.Color as SvgColor

/**
 * A [SlotMarker] in the canvas tree is painted by the supplied [SlotPainter] at its place in
 * document order, under the full CTM and inside every enclosing clip, mask, opacity and blend.
 * A slot painter that fills the marker's box must give the same pixels as a path of the same
 * colour in the marker's place. Test names carry the requirement they pin.
 */
class SlotPainterRenderTest {
    private val size = 64
    private val box = Rect(x = 16f, y = 16f, width = 32f, height = 32f)
    private val green = Color(red = 0f, green = 0.6f, blue = 0f, alpha = 1f)
    private val fillPainter = SlotPainter { scope, marker -> scope.drawRectOf(rect = marker.bounds, color = green) }

    @Test
    fun `marker_painted_in_document_order`() {
        val tree: List<Renderable> =
            listOf(
                rectPath(rect = Rect(x = 0f, y = 0f, width = 64f, height = 64f), color = RED),
                marker(),
                rectPath(rect = Rect(x = 24f, y = 24f, width = 16f, height = 16f), color = BLUE),
            )

        val px = render(tree = tree, painter = fillPainter)

        assertClose(expected = RED, actual = px[4, 4], message = "earlier rect outside the slot box")
        assertClose(expected = green, actual = px[20, 20], message = "slot over the earlier rect")
        assertClose(
            expected = Color(red = 0f, green = 0f, blue = 1f, alpha = 1f),
            actual = px[32, 32],
            message = "later rect over the slot",
        )
    }

    @Test
    fun `marker_is_not_drawn_without_a_painter`() {
        val px =
            render(
                tree = listOf(rectPath(rect = Rect(x = 0f, y = 0f, width = 64f, height = 64f), color = RED), marker()),
                painter = null,
            )

        assertClose(expected = RED, actual = px[32, 32], message = "no painter: the backdrop shows through the marker")
    }

    @Test
    fun `marker_is_painted_under_the_ancestor_ctm`() {
        val inner =
            SlotMarker(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                node = null,
                underlyingKind = SlotUnderlyingKind.Runtime,
            )
        val tree: List<Renderable> =
            listOf(element = group(children = listOf(element = inner), ctm = Affine.translate(tx = 20f, ty = 30f)))

        val px = render(tree = tree, painter = fillPainter)

        assertClose(expected = green, actual = px[25, 35], message = "inside the translated box")
        assertClose(expected = Color.White, actual = px[5, 5], message = "outside the translated box")
    }

    @Test
    fun `overlap_like_raster_image`() {
        val backdrop = rectPath(rect = Rect(x = 0f, y = 0f, width = 64f, height = 64f), color = RED)
        val half =
            rectPath(
                rect = Rect(x = 0f, y = 0f, width = 40f, height = 64f),
                color = SvgColor.Resolved(r = 1f, g = 1f, b = 1f, a = 1f),
            )
        val variants: List<(List<Renderable>) -> Container> =
            listOf(
                { kids -> group(children = kids, opacity = 0.5f) },
                { kids -> group(children = kids, blendMode = BlendMode.Multiply) },
                { kids ->
                    group(
                        children = kids,
                        mask =
                            MaskSpec(
                                content = persistentListOf(half),
                                region = Rect(x = 0f, y = 0f, width = 64f, height = 64f),
                                maskType = MaskType.LUMINANCE,
                            ),
                    )
                },
            )

        for (variant in variants) {
            val slotted = render(tree = listOf(backdrop, variant(listOf(element = marker()))), painter = fillPainter)
            val reference =
                render(
                    tree = listOf(backdrop, variant(listOf(element = rectPath(rect = box, color = GREEN)))),
                    painter = null,
                )

            assertSame(expected = reference, actual = slotted, message = "overlap variant")
        }
    }

    @Test
    fun `slot_larger_than_its_group_is_drawn_in_full`() {
        val small = rectPath(rect = Rect(x = 20f, y = 20f, width = 4f, height = 4f), color = BLUE)
        val variants: List<(List<Renderable>) -> Container> =
            listOf(
                { kids -> group(children = kids, opacity = 0.5f) },
                { kids -> group(children = kids, blendMode = BlendMode.Multiply) },
                { kids -> group(children = listOf(element = group(children = kids)), opacity = 0.5f) },
            )

        for (variant in variants) {
            val slotted =
                render(
                    tree = listOf(element = variant(listOf(small, marker())).copy(bounds = small.bounds)),
                    painter = fillPainter,
                )
            val reference =
                render(
                    tree = listOf(element = variant(listOf(small, rectPath(rect = box, color = GREEN)))),
                    painter = null,
                )

            assertSame(expected = reference, actual = slotted, message = "larger slot")
        }
    }

    @Test
    fun `clip_edge_aa_matches_template`() {
        val diagonal =
            ClipDefinition(
                children =
                    persistentListOf(
                        ClipChild(
                            path =
                                PathData(
                                    commands =
                                        persistentListOf(
                                            PathCommand.MoveTo(x = 0f, y = 0f),
                                            PathCommand.LineTo(x = 64f, y = 20f),
                                            PathCommand.LineTo(x = 0f, y = 64f),
                                            PathCommand.Close,
                                        ),
                                ),
                            ctm = Affine.identity(),
                            fillRule = FillRule.NonZero,
                        ),
                    ),
            )

        val slotted =
            render(
                tree = listOf(element = group(children = listOf(element = marker()), clip = diagonal)),
                painter = fillPainter,
            )
        val reference =
            render(
                tree =
                    listOf(
                        element =
                            group(
                                children = listOf(element = rectPath(rect = box, color = GREEN)),
                                clip = diagonal,
                            ),
                    ),
                painter = null,
            )

        assertSame(expected = reference, actual = slotted, message = "diagonal clip edge", eps = 2f / MAX_CHANNEL)
    }

    @Test
    fun `clip_definition_converts_to_a_path_covering_its_region`() {
        val clip =
            ClipDefinition(
                children =
                    persistentListOf(
                        ClipChild(
                            path = squarePath(rect = Rect(x = 5f, y = 6f, width = 10f, height = 20f)),
                            ctm = Affine.identity(),
                            fillRule = FillRule.NonZero,
                        ),
                    ),
            )

        val bounds = clip.toPath().getBounds()

        assertEquals(expected = 5f, actual = bounds.left)
        assertEquals(expected = 6f, actual = bounds.top)
        assertEquals(expected = 15f, actual = bounds.right)
        assertEquals(expected = 26f, actual = bounds.bottom)
    }

    private fun marker(): SlotMarker =
        SlotMarker(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            bounds = box,
            node = null,
            underlyingKind = SlotUnderlyingKind.Runtime,
        )

    private fun rectPath(
        rect: Rect,
        color: SvgColor.Resolved,
    ): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            path = squarePath(rect = rect),
            fill = ResolvedPaint.Solid(color = color),
            fillRule = FillRule.NonZero,
            stroke = null,
            bounds = rect,
        )

    private fun group(
        children: List<Renderable>,
        ctm: Affine = Affine.identity(),
        opacity: Float = 1f,
        clip: ClipDefinition? = null,
        mask: MaskSpec? = null,
        blendMode: BlendMode = BlendMode.Normal,
    ): Container =
        Container(
            nodeId = NodeId.mint(),
            ctm = ctm,
            children = children.toPersistentList(),
            bounds = Rect(x = 0f, y = 0f, width = 64f, height = 64f),
            opacity = opacity,
            clip = clip,
            mask = mask,
            blendMode = blendMode,
        )

    private fun squarePath(rect: Rect): PathData =
        PathData(
            commands =
                persistentListOf(
                    PathCommand.MoveTo(x = rect.x, y = rect.y),
                    PathCommand.LineTo(x = rect.right, y = rect.y),
                    PathCommand.LineTo(x = rect.right, y = rect.bottom),
                    PathCommand.LineTo(x = rect.x, y = rect.bottom),
                    PathCommand.Close,
                ),
        )

    private fun render(
        tree: List<Renderable>,
        painter: SlotPainter?,
    ): PixelMap {
        val bitmap = ImageBitmap(width = size, height = size, config = ImageBitmapConfig.Argb8888)
        val canvas = Canvas(image = bitmap)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = Size(width = size.toFloat(), height = size.toFloat()),
        ) {
            drawRect(color = Color.White)
            drawTree(scope = this, tree = tree, textMeasurer = null, slotPainter = painter)
        }
        return bitmap.toPixelMap()
    }

    private fun assertClose(
        expected: Color,
        actual: Color,
        message: String,
    ) {
        val delta =
            maxOf(
                a = abs(x = expected.red - actual.red),
                b = abs(x = expected.green - actual.green),
                c =
                    abs(
                        x =
                            expected.blue - actual.blue,
                    ),
            )
        assertTrue(
            actual = delta <= RenderTestSupport.DEFAULT_EPS,
            message = "$message: expected $expected, got $actual",
        )
    }

    private fun assertClose(
        expected: SvgColor.Resolved,
        actual: Color,
        message: String,
    ) = assertClose(
        expected = Color(red = expected.r, green = expected.g, blue = expected.b, alpha = expected.a),
        actual = actual,
        message = message,
    )

    private fun assertSame(
        expected: PixelMap,
        actual: PixelMap,
        message: String,
        eps: Float = PARITY_EPS,
    ) {
        for (y in 0 until size) {
            for (x in 0 until size) {
                val e = expected[x, y]
                val a = actual[x, y]
                val delta =
                    maxOf(
                        a = abs(x = e.red - a.red),
                        abs(x = e.green - a.green),
                        abs(x = e.blue - a.blue),
                        abs(
                            x =
                                e.alpha - a.alpha,
                        ),
                    )
                assertTrue(actual = delta <= eps, message = "$message: pixel ($x,$y) expected $e, got $a")
            }
        }
    }

    private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRectOf(
        rect: Rect,
        color: Color,
    ) {
        drawRect(
            color = color,
            topLeft =
                androidx.compose.ui.geometry
                    .Offset(x = rect.x, y = rect.y),
            size = Size(width = rect.width, height = rect.height),
        )
    }

    private companion object {
        const val MAX_CHANNEL: Float = 255f
        const val PARITY_EPS: Float = 3f / MAX_CHANNEL
        val RED: SvgColor.Resolved = SvgColor.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
        val BLUE: SvgColor.Resolved = SvgColor.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)
        val GREEN: SvgColor.Resolved = SvgColor.Resolved(r = 0f, g = 0.6f, b = 0f, a = 1f)
    }
}
