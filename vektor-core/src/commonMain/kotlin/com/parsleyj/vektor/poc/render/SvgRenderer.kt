package com.parsleyj.vektor.poc.render

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.parsleyj.vektor.poc.dom.SvgCircle
import com.parsleyj.vektor.poc.dom.SvgClipPath
import com.parsleyj.vektor.poc.dom.SvgContainerNode
import com.parsleyj.vektor.poc.dom.SvgDefs
import com.parsleyj.vektor.poc.dom.SvgDocument
import com.parsleyj.vektor.poc.dom.SvgEllipse
import com.parsleyj.vektor.poc.dom.SvgGroup
import com.parsleyj.vektor.poc.dom.SvgImage
import com.parsleyj.vektor.poc.dom.SvgLine
import com.parsleyj.vektor.poc.dom.SvgLinearGradient
import com.parsleyj.vektor.poc.dom.SvgNode
import com.parsleyj.vektor.poc.dom.SvgPath
import com.parsleyj.vektor.poc.dom.SvgPolygon
import com.parsleyj.vektor.poc.dom.SvgPolyline
import com.parsleyj.vektor.poc.dom.SvgRadialGradient
import com.parsleyj.vektor.poc.dom.SvgRect
import com.parsleyj.vektor.poc.dom.SvgStop
import com.parsleyj.vektor.poc.dom.SvgSvg
import com.parsleyj.vektor.poc.dom.SvgText
import com.parsleyj.vektor.poc.dom.SvgTspan
import com.parsleyj.vektor.poc.dom.SvgUnknown
import com.parsleyj.vektor.poc.dom.SvgUse
import com.parsleyj.vektor.poc.io.DefaultFontFamilyResolver
import com.parsleyj.vektor.poc.io.FontFamilyResolver
import com.parsleyj.vektor.poc.parse.Coercion
import kotlin.math.max
import kotlin.math.min

data class SlotPlacement internal constructor(
    val node: SvgNode,
    val bbox: Rect,
    val matrix: FloatArray,
    val composable: @Composable () -> Unit,
)

internal class SvgRenderer(
    private val document: SvgDocument,
    private val fontFamilyResolver: FontFamilyResolver = DefaultFontFamilyResolver,
    private val textMeasurer: TextMeasurer? = null,
    private val slotResolver: ((SvgNode) -> (@Composable () -> Unit)?)? = null,
) {
    private val defs: Map<String, SvgNode> = buildDefs()

    val slots: SnapshotStateList<SlotPlacement> = mutableStateListOf()

    fun render(scope: DrawScope, canvasSize: Size) {
        slots.clear()
        val root = document.root
        val viewBox = Coercion.parseViewBox(root.attributes["viewBox"])
            ?: rootDimensionsAsViewBox(root, canvasSize)
        val sx = canvasSize.width / viewBox.width
        val sy = canvasSize.height / viewBox.height
        val s = min(sx, sy)
        val offX = (canvasSize.width - viewBox.width * s) / 2f - viewBox.left * s
        val offY = (canvasSize.height - viewBox.height * s) / 2f - viewBox.top * s
        val initial = Coercion.multiply(
            Coercion.translate(offX, offY),
            Coercion.scale(s, s),
        )
        drawContainer(scope, root, PaintState(), initial)
    }

    private fun rootDimensionsAsViewBox(root: SvgSvg, canvasSize: Size): Rect {
        val w = Coercion.parseLength(root.attributes["width"])?.resolve(canvasSize.width) ?: canvasSize.width
        val h = Coercion.parseLength(root.attributes["height"])?.resolve(canvasSize.height) ?: canvasSize.height
        return Rect(0f, 0f, w, h)
    }

    private fun drawNode(scope: DrawScope, node: SvgNode, parentPaint: PaintState, ctm: FloatArray) {
        val paint = inheritPaint(parentPaint, node)
        val nodeMatrix = Coercion.parseTransform(node.attributes["transform"])
        val world = if (nodeMatrix != null) Coercion.multiply(ctm, nodeMatrix) else ctm

        // Slot dispatch — if user wants this node to be a composable, capture and skip drawing
        val slot = slotResolver?.invoke(node)
        if (slot != null) {
            val local = nodeLocalBoundingBox(node)
            if (local != null) {
                slots += SlotPlacement(node, local, world.copyOf(), slot)
            } else {
                slots += SlotPlacement(node, Rect.Zero, world.copyOf(), slot)
            }
            return
        }

        when (node) {
            is SvgSvg, is SvgGroup -> drawContainer(scope, node as SvgContainerNode, paint, world)
            is SvgDefs, is SvgClipPath -> Unit
            is SvgRect -> drawRect(scope, node, paint, world)
            is SvgCircle -> drawCircle(scope, node, paint, world)
            is SvgEllipse -> drawEllipse(scope, node, paint, world)
            is SvgLine -> drawLine(scope, node, paint, world)
            is SvgPolygon -> drawPolygon(scope, node, paint, world, close = true)
            is SvgPolyline -> drawPolygon(scope, node, paint, world, close = false)
            is SvgPath -> drawPath(scope, node, paint, world)
            is SvgUse -> drawUse(scope, node, paint, world)
            is SvgText -> drawText(scope, node, paint, world)
            is SvgImage -> drawImage(scope, node, paint, world)
            is SvgTspan, is SvgStop, is SvgLinearGradient, is SvgRadialGradient -> Unit
            is SvgUnknown -> Unit
        }
    }

    private fun drawContainer(scope: DrawScope, node: SvgContainerNode, paint: PaintState, ctm: FloatArray) {
        for (child in node.children) drawNode(scope, child, paint, ctm)
    }

    private fun inheritPaint(parent: PaintState, node: SvgNode): PaintState {
        val a = node.attributes
        return parent.copy(
            fill = parsePaintRef(a["fill"]) ?: parent.fill,
            stroke = parsePaintRef(a["stroke"]) ?: parent.stroke,
            strokeWidth = Coercion.parseLength(a["stroke-width"])?.resolve() ?: parent.strokeWidth,
            strokeCap = when (a["stroke-linecap"]) {
                "round" -> StrokeCap.Round
                "square" -> StrokeCap.Square
                "butt" -> StrokeCap.Butt
                else -> parent.strokeCap
            },
            strokeJoin = when (a["stroke-linejoin"]) {
                "round" -> StrokeJoin.Round
                "bevel" -> StrokeJoin.Bevel
                "miter" -> StrokeJoin.Miter
                else -> parent.strokeJoin
            },
            strokeMiter = Coercion.parseFloat(a["stroke-miterlimit"]) ?: parent.strokeMiter,
            fillOpacity = Coercion.parseFloat(a["fill-opacity"]) ?: parent.fillOpacity,
            strokeOpacity = Coercion.parseFloat(a["stroke-opacity"]) ?: parent.strokeOpacity,
            opacity = Coercion.parseFloat(a["opacity"]) ?: parent.opacity,
            fillRule = when (a["fill-rule"]) {
                "evenodd" -> PathFillType.EvenOdd
                "nonzero" -> PathFillType.NonZero
                else -> parent.fillRule
            },
            fontFamily = a["font-family"] ?: parent.fontFamily,
            fontSize = Coercion.parseLength(a["font-size"])?.resolve() ?: parent.fontSize,
            fontWeight = a["font-weight"]?.toIntOrNull() ?: parent.fontWeight,
            textAnchor = when (a["text-anchor"]) {
                "middle" -> TextAnchor.Middle
                "end" -> TextAnchor.End
                "start" -> TextAnchor.Start
                else -> parent.textAnchor
            },
        )
    }

    private fun parsePaintRef(raw: String?): PaintRef? {
        if (raw == null) return null
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s.equals("none", ignoreCase = true)) return PaintRef.None
        if (s.startsWith("url(")) {
            val close = s.indexOf(')', 4)
            if (close > 4) {
                val href = s.substring(4, close).trim().trimStart('#')
                return PaintRef.Ref(href)
            }
        }
        return Coercion.parseColor(s)?.let { PaintRef.Solid(it) }
    }

    private fun buildDefs(): Map<String, SvgNode> {
        val map = HashMap<String, SvgNode>()
        document.walk { n ->
            val id = n.id
            if (id != null) map[id] = n
        }
        return map
    }

    private fun resolveBrush(ref: PaintRef, bounds: Rect, opacity: Float): Brush? = when (ref) {
        PaintRef.None -> null
        is PaintRef.Solid -> SolidColor(ref.color.copy(alpha = ref.color.alpha * opacity))
        is PaintRef.Ref -> {
            when (val def = defs[ref.id]) {
                is SvgLinearGradient -> buildLinearGradient(def, bounds, opacity)
                is SvgRadialGradient -> buildRadialGradient(def, bounds, opacity)
                else -> null
            }
        }
    }

    private fun gradientStops(grad: SvgContainerNode, opacity: Float): Pair<FloatArray, Array<Color>> {
        val stops = grad.children.filterIsInstance<SvgStop>()
        if (stops.isEmpty()) return floatArrayOf(0f, 1f) to arrayOf(Color.Transparent, Color.Transparent)
        val offsets = FloatArray(stops.size)
        val colors = Array(stops.size) { Color.Black }
        stops.forEachIndexed { i, st ->
            val off = st.attributes["offset"]?.let { off ->
                if (off.endsWith("%")) off.dropLast(1).toFloatOrNull()?.div(100f) else off.toFloatOrNull()
            } ?: (i.toFloat() / max(1, stops.size - 1))
            offsets[i] = off.coerceIn(0f, 1f)
            val col = Coercion.parseColor(st.attributes["stop-color"]) ?: Color.Black
            val a = (Coercion.parseFloat(st.attributes["stop-opacity"]) ?: 1f) * opacity
            colors[i] = col.copy(alpha = col.alpha * a)
        }
        return offsets to colors
    }

    private fun buildLinearGradient(grad: SvgLinearGradient, bounds: Rect, opacity: Float): Brush {
        val (off, colors) = gradientStops(grad, opacity)
        val units = grad.attributes["gradientUnits"] ?: "objectBoundingBox"
        val (x1, y1, x2, y2) = if (units == "userSpaceOnUse") {
            arrayOf(
                Coercion.parseLength(grad.attributes["x1"])?.resolve(bounds.width) ?: 0f,
                Coercion.parseLength(grad.attributes["y1"])?.resolve(bounds.height) ?: 0f,
                Coercion.parseLength(grad.attributes["x2"])?.resolve(bounds.width) ?: bounds.width,
                Coercion.parseLength(grad.attributes["y2"])?.resolve(bounds.height) ?: 0f,
            )
        } else {
            arrayOf(
                bounds.left + (Coercion.parseLength(grad.attributes["x1"])?.resolve(1f) ?: 0f) * bounds.width,
                bounds.top + (Coercion.parseLength(grad.attributes["y1"])?.resolve(1f) ?: 0f) * bounds.height,
                bounds.left + (Coercion.parseLength(grad.attributes["x2"])?.resolve(1f) ?: 1f) * bounds.width,
                bounds.top + (Coercion.parseLength(grad.attributes["y2"])?.resolve(1f) ?: 0f) * bounds.height,
            )
        }
        val stops: Array<Pair<Float, Color>> = Array(off.size) { off[it] to colors[it] }
        return Brush.linearGradient(*stops, start = Offset(x1, y1), end = Offset(x2, y2))
    }

    private fun buildRadialGradient(grad: SvgRadialGradient, bounds: Rect, opacity: Float): Brush {
        val (off, colors) = gradientStops(grad, opacity)
        val units = grad.attributes["gradientUnits"] ?: "objectBoundingBox"
        val (cx, cy, r) = if (units == "userSpaceOnUse") {
            Triple(
                Coercion.parseLength(grad.attributes["cx"])?.resolve(bounds.width) ?: bounds.center.x,
                Coercion.parseLength(grad.attributes["cy"])?.resolve(bounds.height) ?: bounds.center.y,
                Coercion.parseLength(grad.attributes["r"])?.resolve(max(bounds.width, bounds.height)) ?: max(bounds.width, bounds.height) / 2f,
            )
        } else {
            Triple(
                bounds.left + (Coercion.parseLength(grad.attributes["cx"])?.resolve(1f) ?: 0.5f) * bounds.width,
                bounds.top + (Coercion.parseLength(grad.attributes["cy"])?.resolve(1f) ?: 0.5f) * bounds.height,
                (Coercion.parseLength(grad.attributes["r"])?.resolve(1f) ?: 0.5f) * max(bounds.width, bounds.height),
            )
        }
        val stops: Array<Pair<Float, Color>> = Array(off.size) { off[it] to colors[it] }
        return Brush.radialGradient(*stops, center = Offset(cx, cy), radius = r)
    }

    private fun fillAndStroke(scope: DrawScope, path: Path, paint: PaintState) {
        val bounds = path.getBounds()
        val fillBrush = resolveBrush(paint.fill, bounds, paint.fillOpacity * paint.opacity)
        val strokeBrush = resolveBrush(paint.stroke, bounds, paint.strokeOpacity * paint.opacity)
        path.fillType = paint.fillRule
        if (fillBrush != null) scope.drawPath(path, fillBrush)
        if (strokeBrush != null) {
            scope.drawPath(
                path,
                strokeBrush,
                style = Stroke(
                    width = paint.strokeWidth,
                    cap = paint.strokeCap,
                    join = paint.strokeJoin,
                    miter = paint.strokeMiter,
                ),
            )
        }
    }

    private fun ctmToMatrix(ctm: FloatArray): Matrix {
        val m = Matrix()
        m.values[Matrix.ScaleX] = ctm[0]
        m.values[Matrix.SkewY] = ctm[1]
        m.values[Matrix.SkewX] = ctm[2]
        m.values[Matrix.ScaleY] = ctm[3]
        m.values[Matrix.TranslateX] = ctm[4]
        m.values[Matrix.TranslateY] = ctm[5]
        return m
    }

    private inline fun withCtm(scope: DrawScope, ctm: FloatArray, block: () -> Unit) {
        val m = ctmToMatrix(ctm)
        scope.withTransform({ transform(m) }) { block() }
    }

    private fun drawRect(scope: DrawScope, n: SvgRect, paint: PaintState, ctm: FloatArray) {
        val x = Coercion.parseLength(n.attributes["x"])?.resolve() ?: 0f
        val y = Coercion.parseLength(n.attributes["y"])?.resolve() ?: 0f
        val w = Coercion.parseLength(n.attributes["width"])?.resolve() ?: 0f
        val h = Coercion.parseLength(n.attributes["height"])?.resolve() ?: 0f
        if (w <= 0f || h <= 0f) return
        val rx = (Coercion.parseLength(n.attributes["rx"])?.resolve() ?: 0f).coerceAtMost(w / 2)
        val ry = (Coercion.parseLength(n.attributes["ry"])?.resolve() ?: rx).coerceAtMost(h / 2)
        val path = Path()
        if (rx > 0f || ry > 0f) {
            path.addRoundRect(androidx.compose.ui.geometry.RoundRect(x, y, x + w, y + h, rx, ry))
        } else {
            path.addRect(Rect(x, y, x + w, y + h))
        }
        withCtm(scope, ctm) { fillAndStroke(scope, path, paint) }
    }

    private fun drawCircle(scope: DrawScope, n: SvgCircle, paint: PaintState, ctm: FloatArray) {
        val cx = Coercion.parseLength(n.attributes["cx"])?.resolve() ?: 0f
        val cy = Coercion.parseLength(n.attributes["cy"])?.resolve() ?: 0f
        val r = Coercion.parseLength(n.attributes["r"])?.resolve() ?: 0f
        if (r <= 0f) return
        val path = Path().apply { addOval(Rect(cx - r, cy - r, cx + r, cy + r)) }
        withCtm(scope, ctm) { fillAndStroke(scope, path, paint) }
    }

    private fun drawEllipse(scope: DrawScope, n: SvgEllipse, paint: PaintState, ctm: FloatArray) {
        val cx = Coercion.parseLength(n.attributes["cx"])?.resolve() ?: 0f
        val cy = Coercion.parseLength(n.attributes["cy"])?.resolve() ?: 0f
        val rx = Coercion.parseLength(n.attributes["rx"])?.resolve() ?: 0f
        val ry = Coercion.parseLength(n.attributes["ry"])?.resolve() ?: 0f
        if (rx <= 0f || ry <= 0f) return
        val path = Path().apply { addOval(Rect(cx - rx, cy - ry, cx + rx, cy + ry)) }
        withCtm(scope, ctm) { fillAndStroke(scope, path, paint) }
    }

    private fun drawLine(scope: DrawScope, n: SvgLine, paint: PaintState, ctm: FloatArray) {
        val x1 = Coercion.parseLength(n.attributes["x1"])?.resolve() ?: 0f
        val y1 = Coercion.parseLength(n.attributes["y1"])?.resolve() ?: 0f
        val x2 = Coercion.parseLength(n.attributes["x2"])?.resolve() ?: 0f
        val y2 = Coercion.parseLength(n.attributes["y2"])?.resolve() ?: 0f
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val onlyStroke = paint.copy(fill = PaintRef.None)
        withCtm(scope, ctm) { fillAndStroke(scope, path, onlyStroke) }
    }

    private fun drawPolygon(scope: DrawScope, n: SvgNode, paint: PaintState, ctm: FloatArray, close: Boolean) {
        val pts = Coercion.parsePoints(n.attributes["points"])
        if (pts.isEmpty()) return
        val path = Path().apply {
            moveTo(pts[0].first, pts[0].second)
            for (i in 1 until pts.size) lineTo(pts[i].first, pts[i].second)
            if (close) close()
        }
        withCtm(scope, ctm) { fillAndStroke(scope, path, paint) }
    }

    private fun drawPath(scope: DrawScope, n: SvgPath, paint: PaintState, ctm: FloatArray) {
        val d = n.attributes["d"] ?: return
        val path = PathDataParser.parse(d)
        withCtm(scope, ctm) { fillAndStroke(scope, path, paint) }
    }

    private fun drawUse(scope: DrawScope, n: SvgUse, paint: PaintState, ctm: FloatArray) {
        val href = (n.attributes["href"] ?: n.attributes["xlink:href"]) ?: return
        val id = href.trimStart('#')
        val target = defs[id] ?: return
        val tx = Coercion.parseLength(n.attributes["x"])?.resolve() ?: 0f
        val ty = Coercion.parseLength(n.attributes["y"])?.resolve() ?: 0f
        val m = Coercion.multiply(ctm, Coercion.translate(tx, ty))
        drawNode(scope, target, paint, m)
    }

    private fun drawText(scope: DrawScope, n: SvgText, paint: PaintState, ctm: FloatArray) {
        val measurer = textMeasurer ?: return
        val text = n.content ?: n.children.filterIsInstance<SvgTspan>().joinToString("") { it.content ?: "" }
        if (text.isEmpty()) return
        val x = Coercion.parseLength(n.attributes["x"])?.resolve() ?: 0f
        val y = Coercion.parseLength(n.attributes["y"])?.resolve() ?: 0f
        val style = TextStyle(
            color = (paint.fill as? PaintRef.Solid)?.color?.copy(alpha = paint.fillOpacity * paint.opacity) ?: Color.Black,
            fontSize = paint.fontSize.sp,
            fontFamily = fontFamilyResolver.resolve(paint.fontFamily),
            fontWeight = FontWeight(paint.fontWeight),
        )
        val layout = measurer.measure(text, style)
        val anchorOffset = when (paint.textAnchor) {
            TextAnchor.Start -> 0f
            TextAnchor.Middle -> -layout.size.width / 2f
            TextAnchor.End -> -layout.size.width.toFloat()
        }
        val baselineFix = layout.firstBaseline
        withCtm(scope, ctm) {
            scope.drawText(layout, topLeft = Offset(x + anchorOffset, y - baselineFix))
        }
    }

    private fun drawImage(scope: DrawScope, n: SvgImage, paint: PaintState, ctm: FloatArray) {
        val bmp = n.bitmap ?: return
        val x = Coercion.parseLength(n.attributes["x"])?.resolve() ?: 0f
        val y = Coercion.parseLength(n.attributes["y"])?.resolve() ?: 0f
        val w = Coercion.parseLength(n.attributes["width"])?.resolve() ?: bmp.width.toFloat()
        val h = Coercion.parseLength(n.attributes["height"])?.resolve() ?: bmp.height.toFloat()
        withCtm(scope, ctm) {
            scope.drawImage(
                image = bmp,
                dstOffset = androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt()),
                dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()),
            )
        }
    }

    private fun nodeLocalBoundingBox(node: SvgNode): Rect? = when (node) {
        is SvgRect -> {
            val x = Coercion.parseLength(node.attributes["x"])?.resolve() ?: 0f
            val y = Coercion.parseLength(node.attributes["y"])?.resolve() ?: 0f
            val w = Coercion.parseLength(node.attributes["width"])?.resolve() ?: 0f
            val h = Coercion.parseLength(node.attributes["height"])?.resolve() ?: 0f
            Rect(x, y, x + w, y + h)
        }
        is SvgCircle -> {
            val cx = Coercion.parseLength(node.attributes["cx"])?.resolve() ?: 0f
            val cy = Coercion.parseLength(node.attributes["cy"])?.resolve() ?: 0f
            val r = Coercion.parseLength(node.attributes["r"])?.resolve() ?: 0f
            Rect(cx - r, cy - r, cx + r, cy + r)
        }
        is SvgEllipse -> {
            val cx = Coercion.parseLength(node.attributes["cx"])?.resolve() ?: 0f
            val cy = Coercion.parseLength(node.attributes["cy"])?.resolve() ?: 0f
            val rx = Coercion.parseLength(node.attributes["rx"])?.resolve() ?: 0f
            val ry = Coercion.parseLength(node.attributes["ry"])?.resolve() ?: 0f
            Rect(cx - rx, cy - ry, cx + rx, cy + ry)
        }
        is SvgImage -> {
            val x = Coercion.parseLength(node.attributes["x"])?.resolve() ?: 0f
            val y = Coercion.parseLength(node.attributes["y"])?.resolve() ?: 0f
            val w = Coercion.parseLength(node.attributes["width"])?.resolve() ?: 0f
            val h = Coercion.parseLength(node.attributes["height"])?.resolve() ?: 0f
            Rect(x, y, x + w, y + h)
        }
        is SvgPath -> {
            val d = node.attributes["d"] ?: return null
            PathDataParser.parse(d).getBounds()
        }
        is SvgText -> {
            val x = Coercion.parseLength(node.attributes["x"])?.resolve() ?: 0f
            val y = Coercion.parseLength(node.attributes["y"])?.resolve() ?: 0f
            Rect(x, y - 16f, x + 100f, y)
        }
        else -> null
    }
}

