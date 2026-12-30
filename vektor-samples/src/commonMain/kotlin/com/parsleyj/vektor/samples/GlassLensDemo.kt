package com.parsleyj.vektor.samples

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderEffectEntry
import com.parsleyj.vektor.render.shaderEffectsOf

private const val LENS_ASPECT_RATIO: Float = 1.5f
private const val LENS_EFFECT: String = "lens"
private const val LENS_CENTER: String = "lensCenter"
private const val AUTO_DRIFT: String = "autoDrift"
private const val LENS_CAPTION: String = "Drag the lens"

/** Displays an animated backdrop lens which follows a drag after its first gesture. */
@Composable
internal fun GlassLensDemo() {
    val center = remember { mutableStateOf(Offset(0.5f, 0.5f)) }
    val autoDrift = remember { mutableFloatStateOf(1f) }
    val effects =
        remember {
            shaderEffectsOf(
                ShaderEffectEntry(
                    LENS_EFFECT,
                    ShaderEffect(GLASS_LENS_SHADER, animated = true) {
                        uniform(LENS_CENTER, center.value.x, center.value.y)
                        uniform(AUTO_DRIFT, autoDrift.floatValue)
                    },
                ),
            )
        }
    Column {
        Vektor(
            GLASS_LENS_DOCUMENT,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(LENS_ASPECT_RATIO)
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            if (size.width > 0 && size.height > 0) {
                                center.value =
                                    Offset(
                                        (change.position.x / size.width).coerceIn(0f, 1f),
                                        (change.position.y / size.height).coerceIn(0f, 1f),
                                    )
                                autoDrift.floatValue = 0f
                                change.consume()
                            }
                        }
                    },
            effects = effects,
        )
        Text(LENS_CAPTION)
    }
}

/** Layered scene for the backdrop-reading lens. */
internal const val GLASS_LENS_DOCUMENT: String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
      <defs>
        <linearGradient id="sky" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stop-color="#102658"/><stop offset="1" stop-color="#ff995e"/>
        </linearGradient>
        <radialGradient id="sun">
          <stop offset="0" stop-color="#fff5c3"/><stop offset="1" stop-color="#ffa44d"/>
        </radialGradient>
        <pattern id="water" width="8" height="6" patternUnits="userSpaceOnUse">
          <rect width="8" height="6" fill="#204b65"/><path d="M0 1 H8 M0 4 H8" stroke="#81bbbd" stroke-width="1"/>
        </pattern>
      </defs>
      <g enable-background="new">
        <rect width="360" height="240" fill="url(#sky)"/>
        <circle cx="235" cy="82" r="32" fill="url(#sun)"/>
        <path d="M0 177 L65 102 L115 154 L169 95 L236 165 L300 110 L360 170 V240 H0 Z" fill="#68708a" opacity="0.7"/>
        <path d="M0 184 Q65 137 130 188 Q210 135 280 183 Q320 160 360 180 V240 H0 Z" fill="#273c58"/>
        <rect y="194" width="360" height="46" fill="url(#water)"/>
        <g fill="#fff3ce">
          <circle cx="30" cy="29" r="2"/><circle cx="82" cy="55" r="1.5"/><circle cx="132" cy="24" r="2"/>
          <circle cx="189" cy="48" r="1.5"/><circle cx="293" cy="32" r="2"/><circle cx="334" cy="70" r="1.5"/>
        </g>
        <rect width="360" height="240" fill="#ffffff" vk:effect="lens"/>
      </g>
    </svg>
    """

/** Runtime shader for the glass lens. */
internal const val GLASS_LENS_SHADER: String =
    """
    uniform shader content;
    uniform shader backdrop;
    uniform float4 vkBox;
    uniform float vkPixelRatio;
    uniform float vkTime;
    uniform float2 lensCenter;
    uniform float autoDrift;
    half4 main(float2 p) {
        float2 drift = float2(0.5 + 0.28 * sin(vkTime * 0.35), 0.5 + 0.22 * sin(vkTime * 0.47));
        float2 center = vkBox.xy + mix(lensCenter, drift, autoDrift) * vkBox.zw;
        float radius = vkBox.w * 0.22;
        float2 delta = p - center;
        float t = length(delta) / radius;
        if (t < 1.0) {
            float scale = (1.0 + 0.14 * t * t + 0.01 * sin(vkTime * 2.0 + t * 18.0)) / 1.8;
            float fringe = 0.012 * t * t;
            half4 r = backdrop.eval(center + delta * (scale + fringe));
            half4 g = backdrop.eval(center + delta * scale);
            half4 b = backdrop.eval(center + delta * (scale - fringe));
            half4 refracted = half4(min(r.r, g.a), g.g, min(b.b, g.a), g.a);
            float rim = smoothstep(0.94, 0.985, t) * 0.75;
            return (refracted * (1.0 - rim) + half4(1.0) * rim) * content.eval(p).a;
        }
        float shadow = (1.0 - smoothstep(1.0, 1.16, t)) * 0.35;
        if (shadow > 0.0) return half4(0.0, 0.0, 0.0, shadow) * content.eval(p).a;
        return half4(0.0);
    }
    """
