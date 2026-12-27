package com.parsleyj.vektor.render.headless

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
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.render.SlotPainter
import com.parsleyj.vektor.render.toPath
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.paint.Color as SvgColor

/**
 * A [SlotMarker] in the canvas tree is painted by the supplied [SlotPainter] at its place in
 * document order, under the full CTM and inside every enclosing clip, mask, opacity and blend.
 * A slot painter that fills the marker's box must give the same pixels as a path of the same
 * colour in the marker's place. Test names carry the requirement they pin.
 */
class SlotPainterRenderTest {
    private val size = 64
    private val box = Rect(16f, 16f, 32f, 32f)
    private val green = Color(0f, 0.6f, 0f, 1f)
    private val fillPainter = SlotPainter { scope, marker -> scope.drawRectOf(marker.bounds, green) }

    /** R6 */
    @Test
    fun `marker_painted_in_document_order`() {
        val tree: List<Renderable> =
            listOf(
                rectPath(Rect(0f, 0f, 64f, 64f), RED),
                marker(),
                rectPath(Rect(24f, 24f, 16f, 16f), BLUE),
            )

        val px = render(tree, fillPainter)

        assertClose(RED, px[4, 4], "earlier rect outside the slot box")
        assertClose(green, px[20, 20], "slot over the earlier rect")
        assertClose(Color(0f, 0f, 1f, 1f), px[32, 32], "later rect over the slot")
    }

    @Test
    fun `marker_is_not_drawn_without_a_painter`() {
        val px = render(listOf(rectPath(Rect(0f, 0f, 64f, 64f), RED), marker()), painter = null)

        assertClose(RED, px[32, 32], "no painter: the backdrop shows through the marker")
    }

    @Test
    fun `marker_is_painted_under_the_ancestor_ctm`() {
        val inner = SlotMarker(NodeId.mint(), Affine.identity(), Rect(0f, 0f, 10f, 10f), null, SlotUnderlyingKind.Runtime)
        val tree: List<Renderable> = listOf(group(listOf(inner), ctm = Affine.translate(20f, 30f)))

        val px = render(tree, fillPainter)

        assertClose(green, px[25, 35], "inside the translated box")
        assertClose(Color.White, px[5, 5], "outside the translated box")
    }

    /** R7 */
    @Test
    fun `overlap_like_raster_image`() {
        val backdrop = rectPath(Rect(0f, 0f, 64f, 64f), RED)
        val half = rectPath(Rect(0f, 0f, 40f, 64f), SvgColor.Resolved(1f, 1f, 1f, 1f))
        val variants: List<(List<Renderable>) -> Container> =
            listOf(
                { kids -> group(kids, opacity = 0.5f) },
                { kids -> group(kids, blendMode = BlendMode.Multiply) },
                { kids -> group(kids, mask = MaskSpec(persistentListOf(half), Rect(0f, 0f, 64f, 64f), MaskType.LUMINANCE)) },
            )

        for (variant in variants) {
            val slotted = render(listOf(backdrop, variant(listOf(marker()))), fillPainter)
            val reference = render(listOf(backdrop, variant(listOf(rectPath(box, GREEN)))), painter = null)

            assertSame(reference, slotted, "overlap variant")
        }
    }

    @Test
    fun `slot_larger_than_its_group_is_drawn_in_full`() {
        val small = rectPath(Rect(20f, 20f, 4f, 4f), BLUE)
        val variants: List<(List<Renderable>) -> Container> =
            listOf(
                { kids -> group(kids, opacity = 0.5f) },
                { kids -> group(kids, blendMode = BlendMode.Multiply) },
                { kids -> group(listOf(group(kids)), opacity = 0.5f) },
            )

        for (variant in variants) {
            val slotted = render(listOf(variant(listOf(small, marker())).copy(bounds = small.bounds)), fillPainter)
            val reference = render(listOf(variant(listOf(small, rectPath(box, GREEN)))), painter = null)

            assertSame(reference, slotted, "larger slot")
        }
    }

    /** R19 */
    @Test
    fun `clip_edge_aa_matches_template`() {
        val diagonal =
            ClipDefinition(
                persistentListOf(
                    ClipChild(
                        PathData(
                            persistentListOf(
                                PathCommand.MoveTo(0f, 0f),
                                PathCommand.LineTo(64f, 20f),
                                PathCommand.LineTo(0f, 64f),
                                PathCommand.Close,
                            ),
                        ),
                        Affine.identity(),
                        FillRule.NonZero,
                    ),
                ),
            )

        val slotted = render(listOf(group(listOf(marker()), clip = diagonal)), fillPainter)
        val reference = render(listOf(group(listOf(rectPath(box, GREEN)), clip = diagonal)), painter = null)

        assertSame(reference, slotted, "diagonal clip edge", eps = 2f / MAX_CHANNEL)
    }

    @Test
    fun `clip_definition_converts_to_a_path_covering_its_region`() {
        val clip =
            ClipDefinition(
                persistentListOf(ClipChild(squarePath(Rect(5f, 6f, 10f, 20f)), Affine.identity(), FillRule.NonZero)),
            )

        val bounds = clip.toPath().getBounds()

        assertEquals(5f, bounds.left)
        assertEquals(6f, bounds.top)
        assertEquals(15f, bounds.right)
        assertEquals(26f, bounds.bottom)
    }

    private fun marker(): SlotMarker = SlotMarker(NodeId.mint(), Affine.identity(), box, null, SlotUnderlyingKind.Runtime)

    private fun rectPath(
        rect: Rect,
        color: SvgColor.Resolved,
    ): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            path = squarePath(rect),
            fill = ResolvedPaint.Solid(color),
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
            bounds = Rect(0f, 0f, 64f, 64f),
            opacity = opacity,
            clip = clip,
            mask = mask,
            blendMode = blendMode,
        )

    private fun squarePath(rect: Rect): PathData =
        PathData(
            persistentListOf(
                PathCommand.MoveTo(rect.x, rect.y),
                PathCommand.LineTo(rect.right, rect.y),
                PathCommand.LineTo(rect.right, rect.bottom),
                PathCommand.LineTo(rect.x, rect.bottom),
                PathCommand.Close,
            ),
        )

    private fun render(
        tree: List<Renderable>,
        painter: SlotPainter?,
    ): PixelMap {
        val bitmap = ImageBitmap(size, size, ImageBitmapConfig.Argb8888)
        val canvas = Canvas(bitmap)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(size.toFloat(), size.toFloat())) {
            drawRect(Color.White)
            VektorRasterizer.draw(this, tree, textMeasurer = null, slotPainter = painter)
        }
        return bitmap.toPixelMap()
    }

    private fun assertClose(
        expected: Color,
        actual: Color,
        message: String,
    ) {
        val delta = maxOf(abs(expected.red - actual.red), abs(expected.green - actual.green), abs(expected.blue - actual.blue))
        assertTrue(delta <= RenderTestSupport.DEFAULT_EPS, "$message: expected $expected, got $actual")
    }

    private fun assertClose(
        expected: SvgColor.Resolved,
        actual: Color,
        message: String,
    ) = assertClose(Color(expected.r, expected.g, expected.b, expected.a), actual, message)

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
                val delta = maxOf(abs(e.red - a.red), abs(e.green - a.green), abs(e.blue - a.blue), abs(e.alpha - a.alpha))
                assertTrue(delta <= eps, "$message: pixel ($x,$y) expected $e, got $a")
            }
        }
    }

    private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRectOf(
        rect: Rect,
        color: Color,
    ) {
        drawRect(
            color,
            topLeft =
                androidx.compose.ui.geometry
                    .Offset(rect.x, rect.y),
            size = Size(rect.width, rect.height),
        )
    }

    private companion object {
        const val MAX_CHANNEL: Float = 255f
        const val PARITY_EPS: Float = 3f / MAX_CHANNEL
        val RED: SvgColor.Resolved = SvgColor.Resolved(1f, 0f, 0f, 1f)
        val BLUE: SvgColor.Resolved = SvgColor.Resolved(0f, 0f, 1f, 1f)
        val GREEN: SvgColor.Resolved = SvgColor.Resolved(0f, 0.6f, 0f, 1f)
    }
}
