package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.anyNode
import com.parsleyj.vektor.render.internal.domain.shaderStepOrNull

/**
 * An app-supplied SkSL/AGSL [program] and its draw-time [uniforms].
 *
 * The program takes the node's pixels through `uniform shader content`. It may use
 * `vkBox`, `vkPixelRatio` and `vkTime`; colours are encoded sRGB. Samples from `content.eval`
 * and `backdrop.eval`, and the colour `main` returns, are premultiplied by alpha.
 * The block runs on every draw, so state read in it can invalidate drawing without
 * a new projection. Compilation is platform-specific; a failure reports an issue
 * and keeps the input. [animated] requests frames while the effect is used by a view;
 * otherwise it never schedules frames. `vkTime` is shared view time in seconds since the
 * view's animation loop started; effects added later read the same time. Headless callers
 * supply time explicitly.
 */
public class ShaderEffect(
    /** SkSL/AGSL source, supplied by the app rather than the document. */
    public val program: String,
    /** Whether the view requests animation frames for this effect; defaults to false. */
    public val animated: Boolean = false,
    /** Supplies application uniforms during each draw. */
    public val uniforms: ShaderUniformScope.() -> Unit = {},
)

/** Registers [effect] under the document-visible [name]. */
public class ShaderEffectEntry(
    /** Name referenced by `vk:effect`. */
    public val name: String,
    /** App-owned program and draw-time uniforms. */
    public val effect: ShaderEffect,
)

/** Named effects available to a draw; create one with [shaderEffectsOf]. */
public class ShaderEffects internal constructor(
    internal val entries: Map<String, ShaderEffect>,
) {
    /**
     * Whether [tree] names a registered animated shader. Unknown and static effects do not match.
     * Walks container children, not masks, and stops at the first match.
     */
    public fun hasAnimatedEffect(tree: List<Renderable>): Boolean =
        tree.anyNode { node ->
            when (node) {
                is Container -> {
                    node.effect?.nodes?.any { entry ->
                        entry.op.shaderStepOrNull()?.let { step -> entries[step.effect]?.animated } == true
                    } == true
                }

                is PathLike, is ImageLike, is TextLike, is SlotMarker -> {
                    false
                }
            }
        }
}

private val EMPTY_SHADER_EFFECTS = ShaderEffects(entries = emptyMap())

/** Creates a registry from [entries]; later entries replace earlier entries with the same name. Empty means no effects. */
public fun shaderEffectsOf(vararg entries: ShaderEffectEntry): ShaderEffects =
    if (entries.isEmpty()) {
        EMPTY_SHADER_EFFECTS
    } else {
        ShaderEffects(entries = entries.associate { it.name to it.effect })
    }

/**
 * Supplies values to an effect at draw time. [bounds] is the affected node's box in document units.
 * Uniform names and types must match the app's program; the block runs again on each draw.
 */
public interface ShaderUniformScope {
    /** Shared view animation time in seconds, or the time supplied to a headless draw (zero by default). */
    public val timeSeconds: Float

    /** The affected node's bounds in document units. */
    public val bounds: Rect

    /** Sets a scalar float uniform. */
    public fun uniform(
        name: String,
        value: Float,
    )

    /** Sets a two-component float uniform. */
    public fun uniform(
        name: String,
        x: Float,
        y: Float,
    )

    /** Sets a three-component float uniform. */
    public fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
    )

    /** Sets a four-component float uniform. */
    public fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
        w: Float,
    )

    /** Sets a scalar integer uniform. */
    public fun uniform(
        name: String,
        value: Int,
    )
}
