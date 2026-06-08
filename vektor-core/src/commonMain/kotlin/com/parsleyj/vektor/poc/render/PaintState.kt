package com.parsleyj.vektor.poc.render

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin

internal data class PaintState(
    val fill: PaintRef = PaintRef.Solid(Color.Black),
    val stroke: PaintRef = PaintRef.None,
    val strokeWidth: Float = 1f,
    val strokeCap: StrokeCap = StrokeCap.Butt,
    val strokeJoin: StrokeJoin = StrokeJoin.Miter,
    val strokeMiter: Float = 4f,
    val fillOpacity: Float = 1f,
    val strokeOpacity: Float = 1f,
    val opacity: Float = 1f,
    val fillRule: PathFillType = PathFillType.NonZero,
    val fontFamily: String? = null,
    val fontSize: Float = 16f,
    val fontWeight: Int = 400,
    val textAnchor: TextAnchor = TextAnchor.Start,
)

internal enum class TextAnchor { Start, Middle, End }

internal sealed class PaintRef {
    object None : PaintRef()
    data class Solid(val color: Color) : PaintRef()
    data class Ref(val id: String) : PaintRef()
}
