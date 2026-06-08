package com.parsleyj.vektor.poc

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas as GraphicsCanvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.poc.dom.SvgDocument
import com.parsleyj.vektor.poc.dom.SvgNode
import com.parsleyj.vektor.poc.io.DefaultFontFamilyResolver
import com.parsleyj.vektor.poc.io.FontFamilyResolver
import com.parsleyj.vektor.poc.parse.ParseResult
import com.parsleyj.vektor.poc.parse.SvgParser
import com.parsleyj.vektor.poc.render.SlotPlacement
import com.parsleyj.vektor.poc.render.SvgRenderer
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

object Vektor {
    fun parse(xml: String, strict: Boolean = false): ParseResult = SvgParser.parse(xml, strict)
}

@Composable
fun Vektor(
    document: SvgDocument,
    modifier: Modifier = Modifier,
    fontFamilyResolver: FontFamilyResolver = DefaultFontFamilyResolver,
    slotResolver: ((SvgNode) -> (@Composable () -> Unit)?)? = null,
) {
    var version by remember(document) { mutableStateOf(0) }
    LaunchedEffect(document) {
        document.changes.collect { version++ }
    }
    val measurer = rememberTextMeasurer()
    val renderer = remember(document, slotResolver, fontFamilyResolver, measurer) {
        SvgRenderer(document, fontFamilyResolver, measurer, slotResolver)
    }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION")
            version
            renderer.render(this, size)
        }
        for (slot in renderer.slots) {
            SlotBox(slot)
        }
    }
}

@Composable
private fun SlotBox(slot: SlotPlacement) {
    val m = slot.matrix
    val a = m[0]; val b = m[1]; val c = m[2]; val d = m[3]; val e = m[4]; val f = m[5]
    val sx = sqrt(a * a + b * b).coerceAtLeast(1e-6f)
    val rotDeg = atan2(b, a) * 180f / PI.toFloat()
    val sy = (a * d - b * c) / max(sx, 1e-6f)
    val tlxLocal = slot.bbox.left
    val tlyLocal = slot.bbox.top
    val tlxWorld = a * tlxLocal + c * tlyLocal + e
    val tlyWorld = b * tlxLocal + d * tlyLocal + f
    val w = slot.bbox.width
    val h = slot.bbox.height
    Box(
        Modifier
            .layout { measurable, _ ->
                val px = measurable.measure(
                    androidx.compose.ui.unit.Constraints.fixed(
                        w.toInt().coerceAtLeast(1),
                        h.toInt().coerceAtLeast(1),
                    )
                )
                layout(px.width, px.height) {
                    px.placeRelative(IntOffset(tlxWorld.roundToInt(), tlyWorld.roundToInt()))
                }
            }
            .graphicsLayer {
                rotationZ = rotDeg
                scaleX = sx
                scaleY = sy
                transformOrigin = TransformOrigin(0f, 0f)
            },
    ) {
        slot.composable()
    }
}

suspend fun rasterize(
    document: SvgDocument,
    size: IntSize,
    density: Density = Density(1f),
    fontFamilyResolver: FontFamilyResolver = DefaultFontFamilyResolver,
    textMeasurer: TextMeasurer? = null,
): ImageBitmap {
    val bmp = ImageBitmap(size.width, size.height)
    val canvas = GraphicsCanvas(bmp)
    val drawScope = CanvasDrawScope()
    drawScope.draw(
        density = density,
        layoutDirection = LayoutDirection.Ltr,
        canvas = canvas,
        size = Size(size.width.toFloat(), size.height.toFloat()),
    ) {
        SvgRenderer(document, fontFamilyResolver, textMeasurer).render(this, this.size)
    }
    return bmp
}
