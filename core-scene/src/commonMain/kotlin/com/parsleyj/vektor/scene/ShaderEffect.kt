package com.parsleyj.vektor.scene

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.anyNode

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
public class ShaderEffects @InternalVektorApi public constructor(
    @InternalVektorApi
    public val entries: Map<String, ShaderEffect>,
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

/**
 * [this] op as a shader step (`vk:effect`), or `null` for every filter primitive. An exhaustive `when` with no
 * `else`, so a new [RenderEffectSpec] subtype forces a decision here instead of silently counting as a filter
 * primitive.
 */
@InternalVektorApi
public fun RenderEffectSpec.shaderStepOrNull(): RenderEffectSpec.Shader? =
    when (this) {
        is RenderEffectSpec.Shader -> this

        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.Offset,
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.ConvolveMatrix,
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        -> null
    }
