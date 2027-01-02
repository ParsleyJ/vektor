package com.parsleyj.vektor.samples

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import com.parsleyj.vektor.compose.Vektor
import kotlin.math.sin

private const val LENS_ASPECT_RATIO: Float = 1.5f
private const val LENS_CAPTION: String = "Drag any tool. Later tools see the earlier ones: put the lens over the mosaic."
private const val LENS_LABEL: String = "Lens: magnifies"
private const val FROST_LABEL: String = "Frost: blurs"
private const val MOSAIC_LABEL: String = "Mosaic: pixelates"
private const val RIPPLE_LABEL: String = "Ripple: waves"
private const val NANOS_PER_SECOND: Float = 1_000_000_000f
private const val DRIFT_X_AMPLITUDE: Float = 0.28f
private const val DRIFT_Y_AMPLITUDE: Float = 0.22f
private const val DRIFT_X_SPEED: Float = 0.35f
private const val DRIFT_Y_SPEED: Float = 0.47f

internal const val RIPPLE_TOOL_SHADER: String =
    """
    uniform shader content;
    uniform shader backdrop;
    uniform float4 vkBox;
    uniform float vkTime;
    uniform float2 center;
    uniform float radius;
    half4 main(float2 p) {
        float2 delta = p - (vkBox.xy + center * vkBox.zw);
        float distance = length(delta);
        float t = distance / (radius * vkBox.w);
        if (t >= 1.0) return half4(0.0);
        float wave = sin(t * 25.0 - vkTime * 4.0) * (1.0 - t);
        float2 unit = vkBox.zw / float2(360.0, 240.0);
        half4 sample = backdrop.eval(p + delta / max(distance, 0.001) * wave * 5.0 * unit);
        float shade = wave * 0.2;
        half4 tint = half4(half3(max(shade, 0.0) * sample.a), abs(shade) * sample.a);
        return (sample * (1.0 - abs(shade)) + tint) * content.eval(p).a;
    }
    """

internal const val MOSAIC_TOOL_SHADER: String =
    """
    uniform shader content;
    uniform shader backdrop;
    uniform float4 vkBox;
    uniform float2 center;
    uniform float2 halfSize;
    uniform float cornerRadius;
    half4 main(float2 p) {
        float2 delta = p - (vkBox.xy + center * vkBox.zw);
        float2 halfExtent = halfSize * vkBox.zw;
        float corner = cornerRadius * vkBox.w;
        float2 edge = abs(delta);
        float d = length(max(edge - halfExtent + corner, 0.0)) - corner;
        if (d > 0.0 || edge.x > halfExtent.x || edge.y > halfExtent.y) return half4(0.0);
        float cell = vkBox.w * 0.0375;
        float2 grid = (p - vkBox.xy) / cell;
        float2 samplePoint = vkBox.xy + (floor(grid) + 0.5) * cell;
        float2 within = fract(grid);
        float grout = step(within.x, 0.07) + step(within.y, 0.07);
        return backdrop.eval(samplePoint) * (1.0 - min(grout, 1.0) * 0.6) * content.eval(p).a;
    }
    """

internal const val FROST_TOOL_SHADER: String =
    """
    uniform shader content;
    uniform shader backdrop;
    uniform float4 vkBox;
    uniform float2 center;
    uniform float2 halfSize;
    uniform float cornerRadius;
    half4 main(float2 p) {
        float2 delta = abs(p - (vkBox.xy + center * vkBox.zw));
        float2 halfExtent = halfSize * vkBox.zw;
        float2 unit = vkBox.zw / float2(360.0, 240.0);
        float corner = vkBox.w * cornerRadius;
        float d = length(max(delta - halfExtent + corner, 0.0)) - corner;
        if (d > 0.0 || delta.x > halfExtent.x || delta.y > halfExtent.y) return half4(0.0);
        half4 sum = half4(0.0);
        for (int i = -4; i <= 4; i++) {
            for (int j = -4; j <= 4; j++) {
                sum += backdrop.eval(p + float2(float(i), float(j)) * 1.5 * unit);
            }
        }
        float edge = smoothstep(-3.0 * unit.y, 0.0, d) * 0.25;
        return (sum * ((0.7 - edge) / 81.0) + half4(1.0) * (0.3 + edge)) * content.eval(p).a;
    }
    """

/** Displays four draggable backdrop shaders; the lens drifts until dragged. */
@Composable
internal fun GlassLensDemo() {
    val tools = remember { mutableStateListOf(*initialGlassTools().toTypedArray()) }
    val drifting = remember { mutableStateOf(value = true) }
    LaunchedEffect(key1 = Unit) {
        var start = 0L
        while (drifting.value) {
            withFrameNanos { time ->
                if (start == 0L) {
                    start = time
                }
                if (drifting.value) {
                    val seconds = (time - start) / NANOS_PER_SECOND
                    val index = tools.indexOfFirst { it.effect == LENS_EFFECT }
                    tools[index] =
                        tools[index].copy(
                            center =
                                Offset(
                                    x = 0.5f + DRIFT_X_AMPLITUDE * sin(x = seconds * DRIFT_X_SPEED),
                                    y = 0.5f + DRIFT_Y_AMPLITUDE * sin(x = seconds * DRIFT_Y_SPEED),
                                ),
                        )
                }
            }
        }
    }
    val effects = remember { glassToolEffects(tools = tools) }
    Column {
        Vektor(
            svg = GLASS_LENS_DOCUMENT,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(ratio = LENS_ASPECT_RATIO)
                    .pointerInput(key1 = Unit) {
                        var selected: String? = null
                        detectDragGestures(
                            onDragStart = { point ->
                                if (size.width > 0 && size.height > 0) {
                                    selected =
                                        hitTool(
                                            tools = tools,
                                            point = Offset(x = point.x / size.width, y = point.y / size.height),
                                            aspectRatio = size.width.toFloat() / size.height,
                                        )?.effect
                                    if (selected == LENS_EFFECT) {
                                        drifting.value = false
                                    }
                                }
                            },
                            onDragEnd = { selected = null },
                            onDragCancel = { selected = null },
                        ) { change, delta ->
                            val index = tools.indexOfFirst { it.effect == selected }
                            if (index >= 0 && size.width > 0 && size.height > 0) {
                                tools[index] =
                                    moveTool(
                                        tool = tools[index],
                                        delta =
                                            Offset(
                                                x = delta.x / size.width,
                                                y =
                                                    delta.y / size.height,
                                            ),
                                    )
                                change.consume()
                            }
                        }
                    },
            effects = effects,
        )
        Text(text = LENS_LABEL)
        Text(text = FROST_LABEL)
        Text(text = MOSAIC_LABEL)
        Text(text = RIPPLE_LABEL)
        Text(text = LENS_CAPTION)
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
        <rect width="360" height="240" fill="#ffffff" vk:effect="frost"/>
        <rect width="360" height="240" fill="#ffffff" vk:effect="mosaic"/>
        <rect width="360" height="240" fill="#ffffff" vk:effect="ripple"/>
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
    uniform float vkTime;
    uniform float2 center;
    uniform float radius;
    half4 main(float2 p) {
        float2 lensCenter = vkBox.xy + center * vkBox.zw;
        float2 delta = p - lensCenter;
        float t = length(delta) * 1.16 / (radius * vkBox.w);
        if (t < 1.0) {
            float scale = (1.0 + 0.14 * t * t + 0.01 * sin(vkTime * 2.0 + t * 18.0)) / 1.8;
            float fringe = 0.012 * t * t;
            half4 r = backdrop.eval(lensCenter + delta * (scale + fringe));
            half4 g = backdrop.eval(lensCenter + delta * scale);
            half4 b = backdrop.eval(lensCenter + delta * (scale - fringe));
            half4 refracted = half4(min(r.r, g.a), g.g, min(b.b, g.a), g.a);
            float rim = smoothstep(0.94, 0.985, t) * 0.75;
            return (refracted * (1.0 - rim) + half4(1.0) * rim) * content.eval(p).a;
        }
        float shadow = (1.0 - smoothstep(1.0, 1.16, t)) * 0.35;
        if (shadow > 0.0) return half4(0.0, 0.0, 0.0, shadow) * content.eval(p).a;
        return half4(0.0);
    }
    """
