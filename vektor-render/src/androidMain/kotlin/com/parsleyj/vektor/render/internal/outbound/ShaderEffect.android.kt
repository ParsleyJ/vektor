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
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.ShaderEffect
import com.parsleyj.vektor.scene.ShaderUniformScope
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
            synchronized(lock = shaderCache) {
                shaderCache.getOrPut(key = effect.program) { compileShader(program = effect.program) }
            }
        } catch (failure: IllegalArgumentException) {
            pass.onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "shader compile error: ${failure.message}",
                    source = null,
                ),
            )
            return false
        }
    if (!compiled.uniforms.hasShader(name = CONTENT)) {
        pass.onIssue(
            SvgIssue(
                severity = Severity.Warning,
                message = "shader effect cannot bind content: content is not declared as a shader",
                source = null,
            ),
        )
        return false
    }
    val geometry = deviceEffectLayerGeometry(scope = scope, bounds = pass.bounds)
    synchronized(lock = compiled) {
        val shader =
            if (compiled.uniforms.hasShader(name = BACKDROP)) {
                RuntimeShader(effect.program)
            } else {
                compiled.shader
            }
        val node = RenderNode(SHADER_NODE_NAME)
        node.setPosition(0, 0, geometry.bitmapWidth, geometry.bitmapHeight)
        node.alpha = opacity
        val recording = node.beginRecording()
        try {
            drawEffectLayerContent(
                scope = scope,
                geom = geometry,
                target = Canvas(c = recording),
                drawContent = drawChildren,
            )
        } finally {
            node.endRecording()
        }
        setBuiltInUniforms(shader = shader, compiled = compiled, pass = pass, geometry = geometry)
        effect.uniforms(
            AndroidUniformScope(
                bounds = pass.documentBounds,
                shader = shader,
                declarations = compiled.uniforms,
                timeSeconds = pass.timeSeconds,
                onIssue = pass.onIssue,
            ),
        )
        if (compiled.uniforms.hasShader(name = BACKDROP)) {
            shader.setInputShader(
                BACKDROP,
                pass.backdrop?.shaderForLayer(
                    userToLayer =
                        Affine.scale(sx = geometry.scaleX, sy = geometry.scaleY) *
                            Affine.translate(tx = geometry.recordDx, ty = geometry.recordDy),
                )
                    ?: LinearGradient(0f, 0f, 1f, 0f, Color.TRANSPARENT, Color.TRANSPARENT, Shader.TileMode.CLAMP),
            )
        }
        val filter =
            try {
                RenderEffect.createRuntimeShaderEffect(shader, CONTENT)
            } catch (failure: IllegalArgumentException) {
                pass.onIssue(
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "shader effect cannot bind content: ${failure.message}",
                        source = null,
                    ),
                )
                return false
            }
        node.setRenderEffect(filter)
        drawEffectLayer(scope = scope, geom = geometry) { canvas -> canvas.drawRenderNode(node) }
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
    if (compiled.uniforms.hasFloats(name = BOX, count = UniformType.FLOAT4.floatCount)) {
        shader.setFloatUniform(
            BOX,
            (pass.bounds.x + geometry.recordDx) * geometry.scaleX,
            (pass.bounds.y + geometry.recordDy) * geometry.scaleY,
            pass.bounds.width * geometry.scaleX,
            pass.bounds.height * geometry.scaleY,
        )
    }
    if (compiled.uniforms.hasFloats(name = PIXEL_RATIO, count = UniformType.FLOAT.floatCount)) {
        shader.setFloatUniform(PIXEL_RATIO, sqrt(x = geometry.scaleX * geometry.scaleY))
    }
    if (compiled.uniforms.hasFloats(name = TIME, count = UniformType.FLOAT.floatCount)) {
        shader.setFloatUniform(TIME, pass.timeSeconds)
    }
}

@RequiresApi(MIN_SHADER_API)
private fun compileShader(program: String): CompiledShader {
    val shader = RuntimeShader(program)
    return CompiledShader(shader = shader, uniforms = scanShaderUniforms(program = program))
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
    ) = set(name = name, declared = declarations.hasFloats(name = name, count = UniformType.FLOAT.floatCount)) {
        shader.setFloatUniform(name, value)
    }

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
    ) = set(name = name, declared = declarations.hasFloats(name = name, count = UniformType.FLOAT2.floatCount)) {
        shader.setFloatUniform(name, x, y)
    }

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
    ) = set(name = name, declared = declarations.hasFloats(name = name, count = UniformType.FLOAT3.floatCount)) {
        shader.setFloatUniform(name, x, y, z)
    }

    override fun uniform(
        name: String,
        x: Float,
        y: Float,
        z: Float,
        w: Float,
    ) = set(name = name, declared = declarations.hasFloats(name = name, count = UniformType.FLOAT4.floatCount)) {
        shader.setFloatUniform(name, x, y, z, w)
    }

    override fun uniform(
        name: String,
        value: Int,
    ) = set(name = name, declared = declarations.hasInt(name = name)) { shader.setIntUniform(name, value) }

    private inline fun set(
        name: String,
        declared: Boolean,
        setter: () -> Unit,
    ) {
        if (!declared) {
            onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "shader uniform '$name' is not declared by the program",
                    source = null,
                ),
            )
            return
        }
        try {
            setter()
        } catch (_: IllegalArgumentException) {
            onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "shader uniform '$name' is not declared by the program",
                    source = null,
                ),
            )
        }
    }
}

private val shaderCache = mutableMapOf<String, CompiledShader>()
