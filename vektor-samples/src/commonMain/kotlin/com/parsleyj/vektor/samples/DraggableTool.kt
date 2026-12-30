package com.parsleyj.vektor.samples

import androidx.compose.ui.geometry.Offset
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderEffectEntry
import com.parsleyj.vektor.render.ShaderEffects
import com.parsleyj.vektor.render.shaderEffectsOf
import kotlin.math.abs
import kotlin.math.max

internal const val LENS_EFFECT: String = "lens"
private const val FROST_EFFECT: String = "frost"
private const val MOSAIC_EFFECT: String = "mosaic"
private const val RIPPLE_EFFECT: String = "ripple"
private const val CENTER_UNIFORM: String = "center"
private const val HALF_SIZE_UNIFORM: String = "halfSize"
private const val CORNER_UNIFORM: String = "cornerRadius"
private const val RADIUS_UNIFORM: String = "radius"
private const val BOX_WIDTH: Float = 360f
private const val BOX_HEIGHT: Float = 240f
private const val FROST_X: Float = 65f
private const val FROST_Y: Float = 45f
private const val FROST_HALF_WIDTH: Float = 60f
private const val FROST_HALF_HEIGHT: Float = 40f
private const val FROST_CORNER: Float = 12f
private const val MOSAIC_X: Float = 50f
private const val MOSAIC_Y: Float = 185f
private const val MOSAIC_HALF_SIZE: Float = 45f
private const val RIPPLE_RADIUS: Float = 45f
private const val RIPPLE_X: Float = 305f
private const val RIPPLE_Y: Float = 180f

// Includes the lens's original shadow, so every visible part is draggable.
private const val LENS_RADIUS: Float = 0.2552f

/** Initial draw order and geometry, in box fractions; centers may subsequently move. */
internal fun initialGlassTools(): List<DraggableTool> =
    listOf(
        DraggableTool(
            FROST_EFFECT,
            ToolShape.Rectangle(Offset(FROST_HALF_WIDTH / BOX_WIDTH, FROST_HALF_HEIGHT / BOX_HEIGHT), FROST_CORNER / BOX_HEIGHT),
            Offset(FROST_X / BOX_WIDTH, FROST_Y / BOX_HEIGHT),
            FROST_TOOL_SHADER,
        ),
        DraggableTool(
            MOSAIC_EFFECT,
            ToolShape.Rectangle(Offset(MOSAIC_HALF_SIZE / BOX_WIDTH, MOSAIC_HALF_SIZE / BOX_HEIGHT), 0f),
            Offset(MOSAIC_X / BOX_WIDTH, MOSAIC_Y / BOX_HEIGHT),
            MOSAIC_TOOL_SHADER,
        ),
        DraggableTool(
            RIPPLE_EFFECT,
            ToolShape.Circle(RIPPLE_RADIUS / BOX_HEIGHT),
            Offset(RIPPLE_X / BOX_WIDTH, RIPPLE_Y / BOX_HEIGHT),
            RIPPLE_TOOL_SHADER,
            animated = true,
        ),
        DraggableTool(
            LENS_EFFECT,
            ToolShape.Circle(LENS_RADIUS),
            Offset(0.5f, 0.5f),
            GLASS_LENS_SHADER,
            animated = true,
        ),
    )

/** Registers each tool's program with draw-time geometry from [tools]; tool names must remain stable. */
internal fun glassToolEffects(tools: List<DraggableTool>): ShaderEffects =
    shaderEffectsOf(
        *tools
            .map { tool ->
                ShaderEffectEntry(
                    tool.effect,
                    ShaderEffect(tool.program, animated = tool.animated) {
                        val current = tools.first { it.effect == tool.effect }
                        uniform(CENTER_UNIFORM, current.center.x, current.center.y)
                        when (val shape = current.shape) {
                            is ToolShape.Circle -> {
                                uniform(RADIUS_UNIFORM, shape.radius)
                            }

                            is ToolShape.Rectangle -> {
                                uniform(HALF_SIZE_UNIFORM, shape.halfSize.x, shape.halfSize.y)
                                uniform(CORNER_UNIFORM, shape.cornerRadius)
                            }
                        }
                    },
                )
            }.toTypedArray(),
    )

/** Shape dimensions are fractions of box height, except rectangle half-width, which uses box width. */
internal sealed interface ToolShape {
    /** A disc with radius as a fraction of box height. */
    public data class Circle(
        val radius: Float,
    ) : ToolShape

    /** A rounded rectangle; corner radius is a fraction of box height. */
    public data class Rectangle(
        val halfSize: Offset,
        val cornerRadius: Float,
    ) : ToolShape
}

/** A named shader tool, its program and frame policy, shape, and center in box fractions. */
internal data class DraggableTool(
    val effect: String,
    val shape: ToolShape,
    val center: Offset,
    val program: String,
    val animated: Boolean = false,
)

/** Adds a box-fraction drag delta, clamping the center to the box. */
internal fun moveTool(
    tool: DraggableTool,
    delta: Offset,
): DraggableTool = tool.copy(center = Offset((tool.center.x + delta.x).coerceIn(0f, 1f), (tool.center.y + delta.y).coerceIn(0f, 1f)))

/** Finds the topmost containing tool, or null; [aspectRatio] is box width divided by height. */
internal fun hitTool(
    tools: List<DraggableTool>,
    point: Offset,
    aspectRatio: Float,
): DraggableTool? =
    tools.asReversed().firstOrNull { tool ->
        val delta = point - tool.center
        when (val shape = tool.shape) {
            is ToolShape.Circle -> {
                Offset(delta.x * aspectRatio, delta.y).getDistance() <= shape.radius
            }

            is ToolShape.Rectangle -> {
                val x = abs(delta.x) * aspectRatio
                val y = abs(delta.y)
                val halfWidth = shape.halfSize.x * aspectRatio
                val halfHeight = shape.halfSize.y
                val corner = shape.cornerRadius
                x <= halfWidth &&
                    y <= halfHeight &&
                    Offset(max(x - halfWidth + corner, 0f), max(y - halfHeight + corner, 0f)).getDistance() <= corner
            }
        }
    }
