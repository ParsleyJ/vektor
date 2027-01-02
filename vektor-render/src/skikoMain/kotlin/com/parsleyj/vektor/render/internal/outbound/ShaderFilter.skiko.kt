package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.FilterNodeSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.ShaderUniformScope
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
        pass.onIssue(
            SvgIssue(severity = Severity.Warning, message = "unknown shader effect '${op.effect}'", source = null),
        )
        return input
    }
    val runtimeEffect =
        try {
            synchronized(lock = shaderCacheLock) {
                shaderCache.getOrPut(key = effect.program) { RuntimeEffect.makeForShader(sksl = effect.program) }
            }
        } catch (failure: RuntimeException) {
            pass.onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "shader compile error: ${failure.message}",
                    source = null,
                ),
            )
            return input
        }
    return RuntimeShaderBuilder(effect = runtimeEffect).use { builder ->
        builder.uniform(
            name = SHADER_BOX,
            value1 = pass.bounds.x,
            value2 = pass.bounds.y,
            value3 = pass.bounds.width,
            value4 = pass.bounds.height,
        )
        val matrix = localToDevice.mat
        val xScale = canvasAxisScale(a = matrix[0], b = matrix[SKEW_Y_INDEX])
        val yScale = canvasAxisScale(a = matrix[1], b = matrix[SCALE_Y_INDEX])
        builder.uniform(name = SHADER_PIXEL_RATIO, value = sqrt(x = xScale * shaderScale.x * yScale * shaderScale.y))
        builder.uniform(name = SHADER_TIME, value = pass.timeSeconds)
        effect.uniforms(
            SkikoUniformScope(bounds = pass.documentBounds, builder = builder, timeSeconds = pass.timeSeconds),
        )
        // The backdrop child binds only when the program declares it AND a
        // root's snapshot reached this reader; otherwise it stays unbound and
        // evaluates as transparent, exactly as before backdrop roots landed.
        val backdropFilter = pass.backdrop?.filter
        try {
            if (backdropFilter != null && declaresBackdrop(program = effect.program)) {
                bindBackdrop(builder = builder, input = input, backdrop = backdropFilter, scale = shaderScale)
            } else {
                ImageFilter.makeRuntimeShader(
                    runtimeShaderBuilder = builder,
                    shaderName = SHADER_CONTENT,
                    input = input,
                )
            }
        } catch (failure: RuntimeException) {
            pass.onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "shader effect cannot bind its inputs: ${failure.message}",
                    source = null,
                ),
            )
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
        return ImageFilter.makeRuntimeShader(
            runtimeShaderBuilder = builder,
            shaderNames = arrayOf(SHADER_CONTENT, SHADER_BACKDROP),
            inputs = arrayOf(input, backdrop),
        )
    }
    return ImageFilter
        .makeMatrixTransform(
            matrix = Matrix33.makeScale(sx = scale.x, sy = scale.y),
            mode = SamplingMode.LINEAR,
            input = backdrop,
        ).use {
            ImageFilter.makeRuntimeShader(
                runtimeShaderBuilder = builder,
                shaderNames = arrayOf(SHADER_CONTENT, SHADER_BACKDROP),
                inputs = arrayOf(input, it),
            )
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
    ) = builder.uniform(name = name, value = value)

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
    ) = builder.uniform(name = name, value1 = x, value2 = y)

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
    ) = builder.uniform(name = name, value1 = x, value2 = y, value3 = z)

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
        w: Float,
    ) = builder.uniform(name = name, value1 = x, value2 = y, value3 = z, value4 = w)

    override fun uniform(
        name: String,
        value: Int,
    ) = builder.uniform(name = name, value = value)
}
