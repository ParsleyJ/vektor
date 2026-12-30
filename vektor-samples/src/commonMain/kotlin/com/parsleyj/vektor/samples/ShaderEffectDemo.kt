package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderEffectEntry
import com.parsleyj.vektor.render.shaderEffectsOf

private const val SHADER_HEIGHT_DP: Int = 200
private const val TINT_NAME: String = "tint"
private const val AMOUNT_NAME: String = "amount"
private const val TINT_LABEL: String = "Shader tint"
private const val FROST_NAME: String = "frost"
private const val FROST_LABEL: String = "Frosted glass over a backdrop root"
private const val FROST_HEIGHT_DP: Int = 200
private const val SHADER_DOCUMENT: String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 160 100">
      <rect x="10" y="10" width="140" height="80" rx="18" fill="#ff8040" vk:effect="tint"/>
    </svg>
    """
private const val TINT_SHADER: String =
    """
    uniform shader content;
    uniform float amount;
    uniform float vkTime;
    half4 main(float2 p) {
        half4 c = content.eval(p);
        float shimmer = 0.5 + 0.5 * sin(p.x * 0.08 - vkTime * 2.0);
        return half4(mix(c.rgb, c.bgr, amount) * (0.7 + 0.3 * shimmer), c.a);
    }
    """
private const val FROST_DOCUMENT: String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 160 100">
      <g enable-background="new">
        <rect x="0" y="0" width="160" height="100" fill="#203040"/>
        <circle cx="40" cy="50" r="30" fill="#ff8040"/>
        <circle cx="80" cy="50" r="30" fill="#40c0ff"/>
        <circle cx="120" cy="50" r="30" fill="#80ff80"/>
        <rect x="55" y="25" width="50" height="50" rx="10" fill="#ffffff" vk:effect="frost"/>
      </g>
    </svg>
    """

// Skia runtime shaders work in premultiplied alpha: eval() returns premultiplied
// samples and main()'s return is read as premultiplied, so the frost scales whole
// half4s by alpha instead of rebuilding rgb and alpha separately.
private const val FROST_SHADER: String =
    """
    uniform shader content;
    uniform shader backdrop;
    half4 main(float2 p) {
        half4 c = content.eval(p);
        half4 sum = half4(0.0);
        for (int i = -2; i <= 2; i++) {
            for (int j = -2; j <= 2; j++) {
                sum += backdrop.eval(p + float2(float(i), float(j)) * 2.0);
            }
        }
        half4 blurred = sum * 0.04;
        half4 frost = half4(1.0, 1.0, 1.0, 1.0) * 0.3 + blurred * 0.7;
        return frost * c.a;
    }
    """

/** A registered shader takes its tint from draw-time state. */
@Composable
internal fun ShaderEffectDemo() {
    val amount = remember { mutableFloatStateOf(0f) }
    val effects =
        remember {
            shaderEffectsOf(
                ShaderEffectEntry(TINT_NAME, ShaderEffect(TINT_SHADER, animated = true) { uniform(AMOUNT_NAME, amount.floatValue) }),
            )
        }
    Column {
        Vektor(SHADER_DOCUMENT, modifier = Modifier.fillMaxWidth().height(SHADER_HEIGHT_DP.dp), effects = effects)
        Text(TINT_LABEL)
        Slider(value = amount.floatValue, onValueChange = { amount.floatValue = it })
    }
}

/** A frosted-glass panel blurs what its `enable-background` backdrop root drew below it. */
@Composable
internal fun FrostedGlassDemo() {
    val effects = remember { shaderEffectsOf(ShaderEffectEntry(FROST_NAME, ShaderEffect(FROST_SHADER))) }
    Column {
        Vektor(FROST_DOCUMENT, modifier = Modifier.fillMaxWidth().height(FROST_HEIGHT_DP.dp), effects = effects)
        Text(FROST_LABEL)
    }
}
