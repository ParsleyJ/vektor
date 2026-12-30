package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.FilterNodeSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.ShaderUniformScope
import com.parsleyj.vektor.render.internal.domain.EffectTriage
import com.parsleyj.vektor.render.internal.domain.canvasAxisScale
import com.parsleyj.vektor.render.internal.domain.isDisabledPassThrough
import com.parsleyj.vektor.render.internal.domain.sanitizeEffectScale
import com.parsleyj.vektor.render.internal.domain.shaderStepOrNull
import com.parsleyj.vektor.render.internal.domain.triageEffect
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorMatrix
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.impl.use
import kotlin.math.sqrt
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Rect as SkiaRect

private const val SHADER_BOX: String = "vkBox"
private const val SHADER_PIXEL_RATIO: String = "vkPixelRatio"
private const val SHADER_TIME: String = "vkTime"
private const val SHADER_CONTENT: String = "content"

/** The program child name a backdrop snapshot binds to (ADR-0037, Decision 2). */
private const val SHADER_BACKDROP: String = "backdrop"

/** Axis scales of the shader layer relative to document coordinates. */
internal data class ShaderLayerScale(
    val x: Float,
    val y: Float,
)

internal fun shaderFilter(
    op: RenderEffectSpec.Shader,
    input: ImageFilter?,
    localToDevice: Matrix33,
    pass: EffectPassContext,
    shaderScale: ShaderLayerScale,
): ImageFilter? {
    val effect = pass.effects.entries[op.effect]
    if (effect == null) {
        pass.onIssue(SvgIssue(Severity.Warning, "unknown shader effect '${op.effect}'", null))
        return input
    }
    val runtimeEffect =
        try {
            synchronized(shaderCacheLock) {
                shaderCache.getOrPut(effect.program) { RuntimeEffect.makeForShader(effect.program) }
            }
        } catch (failure: RuntimeException) {
            pass.onIssue(SvgIssue(Severity.Warning, "shader compile error: ${failure.message}", null))
            return input
        }
    return RuntimeShaderBuilder(runtimeEffect).use { builder ->
        builder.uniform(SHADER_BOX, pass.bounds.x, pass.bounds.y, pass.bounds.width, pass.bounds.height)
        val matrix = localToDevice.mat
        val xScale = canvasAxisScale(matrix[0], matrix[SKEW_Y_INDEX])
        val yScale = canvasAxisScale(matrix[1], matrix[SCALE_Y_INDEX])
        builder.uniform(SHADER_PIXEL_RATIO, sqrt(xScale * shaderScale.x * yScale * shaderScale.y))
        builder.uniform(SHADER_TIME, pass.timeSeconds)
        effect.uniforms(SkikoUniformScope(pass.documentBounds, builder, pass.timeSeconds))
        // The backdrop child binds only when the program declares it AND a
        // root's snapshot reached this reader; otherwise it stays unbound and
        // evaluates as transparent, exactly as before backdrop roots landed.
        val backdropFilter = pass.backdrop?.filter
        try {
            if (backdropFilter != null && declaresBackdrop(effect.program)) {
                bindBackdrop(builder, input, backdropFilter, shaderScale)
            } else {
                ImageFilter.makeRuntimeShader(builder, SHADER_CONTENT, input)
            }
        } catch (failure: RuntimeException) {
            pass.onIssue(SvgIssue(Severity.Warning, "shader effect cannot bind its inputs: ${failure.message}", null))
            input
        }
    }
}

private fun bindBackdrop(
    builder: RuntimeShaderBuilder,
    input: ImageFilter?,
    backdrop: ImageFilter,
    scale: ShaderLayerScale,
): ImageFilter {
    if (scale.x == 1f && scale.y == 1f) {
        return ImageFilter.makeRuntimeShader(builder, arrayOf(SHADER_CONTENT, SHADER_BACKDROP), arrayOf(input, backdrop))
    }
    return ImageFilter.makeMatrixTransform(Matrix33.makeScale(scale.x, scale.y), SamplingMode.LINEAR, backdrop).use {
        ImageFilter.makeRuntimeShader(builder, arrayOf(SHADER_CONTENT, SHADER_BACKDROP), arrayOf(input, it))
    }
}

private val shaderCacheLock = SynchronizedObject()
private val shaderCache = mutableMapOf<String, RuntimeEffect>()

private class SkikoUniformScope(
    override val bounds: Rect,
    private val builder: RuntimeShaderBuilder,
    override val timeSeconds: Float,
) : ShaderUniformScope {
    override fun uniform(
        name: String,
        value: Float,
    ) = builder.uniform(name, value)

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
    ) = builder.uniform(name, x, y)

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
    ) = builder.uniform(name, x, y, z)

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
        w: Float,
    ) = builder.uniform(name, x, y, z, w)

    override fun uniform(
        name: String,
        value: Int,
    ) = builder.uniform(name, value)
}
