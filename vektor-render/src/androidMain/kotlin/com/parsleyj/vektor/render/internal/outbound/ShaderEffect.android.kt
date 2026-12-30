package com.parsleyj.vektor.render.internal.outbound

import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderUniformScope
import kotlin.math.sqrt

private const val MIN_SHADER_API: Int = 33
private const val SHADER_NODE_NAME: String = "vektor-shader"
private const val CONTENT: String = "content"
private const val BACKDROP: String = "backdrop"
private const val BOX: String = "vkBox"
private const val PIXEL_RATIO: String = "vkPixelRatio"
private const val TIME: String = "vkTime"

@RequiresApi(MIN_SHADER_API)
internal fun renderAndroidShader(
    scope: DrawScope,
    effect: ShaderEffect,
    opacity: Float,
    pass: EffectPassContext,
    drawChildren: DrawScope.() -> Unit,
): Boolean {
    val compiled =
        try {
            synchronized(shaderCache) {
                shaderCache.getOrPut(effect.program) { compileShader(effect.program) }
            }
        } catch (failure: IllegalArgumentException) {
            pass.onIssue(SvgIssue(Severity.Warning, "shader compile error: ${failure.message}", null))
            return false
        }
    if (!compiled.uniforms.hasShader(CONTENT)) {
        pass.onIssue(SvgIssue(Severity.Warning, "shader effect cannot bind content: content is not declared as a shader", null))
        return false
    }
    val geometry = deviceEffectLayerGeometry(scope, pass.bounds)
    synchronized(compiled) {
        val shader =
            if (compiled.uniforms.hasShader(BACKDROP)) {
                RuntimeShader(effect.program)
            } else {
                compiled.shader
            }
        val node = RenderNode(SHADER_NODE_NAME)
        node.setPosition(0, 0, geometry.bitmapWidth, geometry.bitmapHeight)
        node.alpha = opacity
        val recording = node.beginRecording()
        try {
            drawEffectLayerContent(scope, geometry, Canvas(recording), drawChildren)
        } finally {
            node.endRecording()
        }
        setBuiltInUniforms(shader, compiled, pass, geometry)
        effect.uniforms(AndroidUniformScope(pass.documentBounds, shader, compiled.uniforms, pass.timeSeconds, pass.onIssue))
        if (compiled.uniforms.hasShader(BACKDROP)) {
            shader.setInputShader(
                BACKDROP,
                pass.backdrop?.shaderForLayer(
                    Affine.scale(geometry.scaleX, geometry.scaleY) * Affine.translate(geometry.recordDx, geometry.recordDy),
                )
                    ?: LinearGradient(0f, 0f, 1f, 0f, Color.TRANSPARENT, Color.TRANSPARENT, Shader.TileMode.CLAMP),
            )
        }
        val filter =
            try {
                RenderEffect.createRuntimeShaderEffect(shader, CONTENT)
            } catch (failure: IllegalArgumentException) {
                pass.onIssue(SvgIssue(Severity.Warning, "shader effect cannot bind content: ${failure.message}", null))
                return false
            }
        node.setRenderEffect(filter)
        drawEffectLayer(scope, geometry) { canvas -> canvas.drawRenderNode(node) }
    }
    return true
}

@RequiresApi(MIN_SHADER_API)
private fun setBuiltInUniforms(
    shader: RuntimeShader,
    compiled: CompiledShader,
    pass: EffectPassContext,
    geometry: com.parsleyj.vektor.render.internal.domain.EffectLayerGeometry,
) {
    if (compiled.uniforms.hasFloats(BOX, UniformType.FLOAT4.floatCount)) {
        shader.setFloatUniform(
            BOX,
            (pass.bounds.x + geometry.recordDx) * geometry.scaleX,
            (pass.bounds.y + geometry.recordDy) * geometry.scaleY,
            pass.bounds.width * geometry.scaleX,
            pass.bounds.height * geometry.scaleY,
        )
    }
    if (compiled.uniforms.hasFloats(PIXEL_RATIO, UniformType.FLOAT.floatCount)) {
        shader.setFloatUniform(PIXEL_RATIO, sqrt(geometry.scaleX * geometry.scaleY))
    }
    if (compiled.uniforms.hasFloats(TIME, UniformType.FLOAT.floatCount)) {
        shader.setFloatUniform(TIME, pass.timeSeconds)
    }
}

@RequiresApi(MIN_SHADER_API)
private fun compileShader(program: String): CompiledShader {
    val shader = RuntimeShader(program)
    return CompiledShader(shader, scanShaderUniforms(program))
}

@RequiresApi(MIN_SHADER_API)
private class CompiledShader(
    val shader: RuntimeShader,
    val uniforms: ShaderUniformDeclarations,
)

@RequiresApi(MIN_SHADER_API)
private class AndroidUniformScope(
    override val bounds: Rect,
    private val shader: RuntimeShader,
    private val declarations: ShaderUniformDeclarations,
    override val timeSeconds: Float,
    private val onIssue: (SvgIssue) -> Unit,
) : ShaderUniformScope {
    override fun uniform(
        name: String,
        value: Float,
    ) = set(name, declarations.hasFloats(name, UniformType.FLOAT.floatCount)) { shader.setFloatUniform(name, value) }

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
    ) = set(name, declarations.hasFloats(name, UniformType.FLOAT2.floatCount)) { shader.setFloatUniform(name, x, y) }

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
    ) = set(name, declarations.hasFloats(name, UniformType.FLOAT3.floatCount)) { shader.setFloatUniform(name, x, y, z) }

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
        w: Float,
    ) = set(name, declarations.hasFloats(name, UniformType.FLOAT4.floatCount)) { shader.setFloatUniform(name, x, y, z, w) }

    override fun uniform(
        name: String,
        value: Int,
    ) = set(name, declarations.hasInt(name)) { shader.setIntUniform(name, value) }

    private inline fun set(
        name: String,
        declared: Boolean,
        setter: () -> Unit,
    ) {
        if (!declared) {
            onIssue(SvgIssue(Severity.Warning, "shader uniform '$name' is not declared by the program", null))
            return
        }
        try {
            setter()
        } catch (_: IllegalArgumentException) {
            onIssue(SvgIssue(Severity.Warning, "shader uniform '$name' is not declared by the program", null))
        }
    }
}

private val shaderCache = mutableMapOf<String, CompiledShader>()
