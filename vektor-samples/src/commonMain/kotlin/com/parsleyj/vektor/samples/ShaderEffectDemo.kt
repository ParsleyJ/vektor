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

/** A registered shader takes its tint from draw-time state. */
@Composable
internal fun ShaderEffectDemo() {
    val amount = remember { mutableFloatStateOf(value = 0f) }
    val effects =
        remember {
            shaderEffectsOf(
                ShaderEffectEntry(
                    name = TINT_NAME,
                    effect =
                        ShaderEffect(program = TINT_SHADER, animated = true) {
                            uniform(name = AMOUNT_NAME, value = amount.floatValue)
                        },
                ),
            )
        }
    Column {
        Vektor(
            svg = SHADER_DOCUMENT,
            modifier = Modifier.fillMaxWidth().height(height = SHADER_HEIGHT_DP.dp),
            effects = effects,
        )
        Text(text = TINT_LABEL)
        Slider(value = amount.floatValue, onValueChange = { amount.floatValue = it })
    }
}
