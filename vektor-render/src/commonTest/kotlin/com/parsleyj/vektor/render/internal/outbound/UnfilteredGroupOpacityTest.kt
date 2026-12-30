package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.FilterNodeSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.render.awaitSkiaRuntime
import com.parsleyj.vektor.render.shaderEffectsOf
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val WIDTH = 12
private const val HEIGHT = 4

// Half of a level, and one more where the platform rounds twice.
private const val TOLERANCE = 2f / 255f

/**
 * A filter that leaves the picture as it is must not lose the group's opacity. Every graph here
 * changes nothing where it is applied (Skiko) and is drawn unfiltered on Android, each through
 * another branch, so both must give the same pixels.
 */
class UnfilteredGroupOpacityTest {
    /**
     * An empty `<filter>` projects to no graph at all, so the renderer is called directly.
     *
     * @covers SVG11.14.5.02
     */
    @Test
    fun `an empty graph keeps the group opacity`() =
        runTest {
            awaitSkiaRuntime()
            assertHalfOpacity("empty", FilterGraphSpec(persistentListOf()))
        }

    /** @covers SVG11.14.5.02 */
    @Test
    fun `a primitive that a zero disables keeps the group opacity`() =
        runTest {
            awaitSkiaRuntime()
            assertHalfOpacity("blur", graph(RenderEffectSpec.Blur(0f)))
            assertHalfOpacity("morphology", graph(RenderEffectSpec.Morphology(MorphologyOperator.Erode, rx = 0f, ry = 1f)))
        }

    /** @covers SVG11.14.5.02 */
    @Test
    fun `a primitive that Android does not draw keeps the group opacity`() =
        runTest {
            awaitSkiaRuntime()
            val identityTable = List(256) { it }.toPersistentList()
            val identityKernel =
                RenderEffectSpec.ConvolveMatrix(
                    orderX = 1,
                    orderY = 1,
                    kernel = persistentListOf(1f),
                    divisor = 1f,
                    bias = 0f,
                    targetX = 0,
                    targetY = 0,
                    edgeMode = ConvolveEdgeMode.None,
                    preserveAlpha = false,
                    disabled = false,
                )
            assertHalfOpacity("merge", graph(RenderEffectSpec.Merge))
            assertHalfOpacity("offset", graph(RenderEffectSpec.Offset(dx = 0f, dy = 0f)))
            assertHalfOpacity("morphology", graph(RenderEffectSpec.Morphology(MorphologyOperator.Dilate, rx = 1f, ry = 1f)))
            assertHalfOpacity(
                "component transfer",
                graph(RenderEffectSpec.ComponentTransfer(identityTable, identityTable, identityTable, identityTable)),
            )
            assertHalfOpacity("convolution", graph(identityKernel))
        }
}

private fun graph(op: RenderEffectSpec): FilterGraphSpec =
    FilterGraphSpec(persistentListOf(FilterNodeSpec(op, persistentListOf(FilterInputSpec.SourceGraphic))))

/** Two overlapping black bars at half opacity over white: one grey, also where they overlap. */
private fun assertHalfOpacity(
    name: String,
    effect: FilterGraphSpec,
) {
    val bitmap = ImageBitmap(WIDTH, HEIGHT)
    val size = Size(WIDTH.toFloat(), HEIGHT.toFloat())
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), size) {
        drawRect(Color.White)
        val bounds = Rect(0f, 0f, size.width, size.height)
        val pass = EffectPassContext(bounds, effect, EffectInputs(shaderEffectsOf(), {}, 0f), bounds, null)
        renderWithEffect(this, pass, opacity = 0.5f, drawNodes = {}) {
            drawRect(Color.Black, size = Size(8f, size.height))
            drawRect(Color.Black, topLeft = Offset(4f, 0f), size = Size(8f, size.height))
        }
    }
    val pixels = bitmap.toPixelMap()
    assertEquals(0.5f, pixels[2, 2].red, TOLERANCE, name)
    assertEquals(pixels[2, 2], pixels[6, 2], "$name, overlap")
}
