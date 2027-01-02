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
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.ConvolveEdgeMode
import com.parsleyj.vektor.document.model.MorphologyOperator
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.FilterNodeSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.render.awaitSkiaRuntime
import com.parsleyj.vektor.scene.shaderEffectsOf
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
            assertHalfOpacity(name = "empty", effect = FilterGraphSpec(nodes = persistentListOf()))
        }

    /** @covers SVG11.14.5.02 */
    @Test
    fun `a primitive that a zero disables keeps the group opacity`() =
        runTest {
            awaitSkiaRuntime()
            assertHalfOpacity(name = "blur", effect = graph(op = RenderEffectSpec.Blur(radius = 0f)))
            assertHalfOpacity(
                name = "morphology",
                effect = graph(op = RenderEffectSpec.Morphology(operator = MorphologyOperator.Erode, rx = 0f, ry = 1f)),
            )
        }

    /** @covers SVG11.14.5.02 */
    @Test
    fun `a primitive that Android does not draw keeps the group opacity`() =
        runTest {
            awaitSkiaRuntime()
            val identityTable = List(size = 256) { it }.toPersistentList()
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
            assertHalfOpacity(name = "merge", effect = graph(op = RenderEffectSpec.Merge))
            assertHalfOpacity(name = "offset", effect = graph(op = RenderEffectSpec.Offset(dx = 0f, dy = 0f)))
            assertHalfOpacity(
                name = "morphology",
                effect =
                    graph(
                        op = RenderEffectSpec.Morphology(operator = MorphologyOperator.Dilate, rx = 1f, ry = 1f),
                    ),
            )
            assertHalfOpacity(
                name = "component transfer",
                effect =
                    graph(
                        op =
                            RenderEffectSpec.ComponentTransfer(
                                tableR = identityTable,
                                tableG = identityTable,
                                tableB = identityTable,
                                tableA = identityTable,
                            ),
                    ),
            )
            assertHalfOpacity(name = "convolution", effect = graph(op = identityKernel))
        }
}

private fun graph(op: RenderEffectSpec): FilterGraphSpec =
    FilterGraphSpec(
        nodes = persistentListOf(FilterNodeSpec(op = op, inputs = persistentListOf(FilterInputSpec.SourceGraphic))),
    )

/** Two overlapping black bars at half opacity over white: one grey, also where they overlap. */
private fun assertHalfOpacity(
    name: String,
    effect: FilterGraphSpec,
) {
    val bitmap = ImageBitmap(width = WIDTH, height = HEIGHT)
    val size = Size(width = WIDTH.toFloat(), height = HEIGHT.toFloat())
    CanvasDrawScope().draw(
        density = Density(density = 1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = Canvas(image = bitmap),
        size = size,
    ) {
        drawRect(color = Color.White)
        val bounds = Rect(x = 0f, y = 0f, width = size.width, height = size.height)
        val pass =
            EffectPassContext(
                bounds = bounds,
                effect = effect,
                inputs =
                    EffectInputs(effects = shaderEffectsOf(), onIssue = {
                    }, timeSeconds = 0f),
                documentBounds = bounds,
                backdrop = null,
            )
        renderWithEffect(scope = this, pass = pass, opacity = 0.5f, drawNodes = {}) {
            drawRect(color = Color.Black, size = Size(width = 8f, height = size.height))
            drawRect(
                color = Color.Black,
                topLeft = Offset(x = 4f, y = 0f),
                size = Size(width = 8f, height = size.height),
            )
        }
    }
    val pixels = bitmap.toPixelMap()
    assertEquals(expected = 0.5f, actual = pixels[2, 2].red, absoluteTolerance = TOLERANCE, message = name)
    assertEquals(expected = pixels[2, 2], actual = pixels[6, 2], message = "$name, overlap")
}
