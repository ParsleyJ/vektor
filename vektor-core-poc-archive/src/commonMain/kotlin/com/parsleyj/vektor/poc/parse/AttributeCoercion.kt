package com.parsleyj.vektor.poc.parse

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color

internal enum class LengthUnit { USER, PX, PT, PC, MM, CM, IN, EM, EX, PERCENT }

internal data class Length(val value: Float, val unit: LengthUnit) {
    fun resolve(reference: Float = 0f, dpi: Float = 96f, emPx: Float = 16f): Float = when (unit) {
        LengthUnit.USER, LengthUnit.PX -> value
        LengthUnit.PT -> value * (dpi / 72f)
        LengthUnit.PC -> value * (dpi / 6f)
        LengthUnit.MM -> value * (dpi / 25.4f)
        LengthUnit.CM -> value * (dpi / 2.54f)
        LengthUnit.IN -> value * dpi
        LengthUnit.EM, LengthUnit.EX -> value * emPx
        LengthUnit.PERCENT -> value / 100f * reference
    }
}

internal object Coercion {

    fun parseLength(raw: String?): Length? {
        if (raw == null) return null
        val s = raw.trim()
        if (s.isEmpty()) return null
        val numEnd = findNumberEnd(s)
        if (numEnd == 0) return null
        val v = s.substring(0, numEnd).toFloatOrNull() ?: return null
        val suffix = s.substring(numEnd).lowercase()
        val unit = when (suffix) {
            "", "px" -> LengthUnit.PX
            "pt" -> LengthUnit.PT
            "pc" -> LengthUnit.PC
            "mm" -> LengthUnit.MM
            "cm" -> LengthUnit.CM
            "in" -> LengthUnit.IN
            "em" -> LengthUnit.EM
            "ex" -> LengthUnit.EX
            "%" -> LengthUnit.PERCENT
            else -> LengthUnit.USER
        }
        return Length(v, unit)
    }

    fun parseFloat(raw: String?): Float? = raw?.trim()?.toFloatOrNull()

    private fun findNumberEnd(s: String): Int {
        var i = 0
        if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
        var sawDigit = false
        while (i < s.length && s[i].isDigit()) { i++; sawDigit = true }
        if (i < s.length && s[i] == '.') {
            i++
            while (i < s.length && s[i].isDigit()) { i++; sawDigit = true }
        }
        if (sawDigit && i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            while (i < s.length && s[i].isDigit()) i++
        }
        return if (sawDigit) i else 0
    }

    fun parseColor(raw: String?): Color? {
        if (raw == null) return null
        val s = raw.trim()
        if (s.isEmpty() || s.equals("none", ignoreCase = true)) return null
        if (s.startsWith("#")) {
            val hex = s.substring(1)
            return when (hex.length) {
                3 -> Color(
                    red = hex[0].digitToIntOrNull(16)?.let { it * 17 } ?: return null,
                    green = hex[1].digitToIntOrNull(16)?.let { it * 17 } ?: return null,
                    blue = hex[2].digitToIntOrNull(16)?.let { it * 17 } ?: return null,
                )
                6 -> Color(
                    red = hex.substring(0, 2).toInt(16),
                    green = hex.substring(2, 4).toInt(16),
                    blue = hex.substring(4, 6).toInt(16),
                )
                8 -> Color(
                    red = hex.substring(0, 2).toInt(16),
                    green = hex.substring(2, 4).toInt(16),
                    blue = hex.substring(4, 6).toInt(16),
                    alpha = hex.substring(6, 8).toInt(16),
                )
                else -> null
            }
        }
        if (s.startsWith("rgb", ignoreCase = true)) {
            val open = s.indexOf('(')
            val close = s.indexOf(')', open + 1)
            if (open < 0 || close < 0) return null
            val parts = s.substring(open + 1, close).split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.size < 3) return null
            val r = parseChannel(parts[0]) ?: return null
            val g = parseChannel(parts[1]) ?: return null
            val b = parseChannel(parts[2]) ?: return null
            val a = if (parts.size >= 4) parts[3].toFloatOrNull() ?: 1f else 1f
            return Color(r / 255f, g / 255f, b / 255f, a.coerceIn(0f, 1f))
        }
        return NAMED_COLORS[s.lowercase()]
    }

    private fun parseChannel(p: String): Float? {
        return if (p.endsWith('%')) p.dropLast(1).toFloatOrNull()?.let { it / 100f * 255f }
        else p.toFloatOrNull()
    }

    fun parseViewBox(raw: String?): Rect? {
        if (raw == null) return null
        val parts = raw.trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
        if (parts.size != 4) return null
        return Rect(parts[0], parts[1], parts[0] + parts[2], parts[1] + parts[3])
    }

    fun parseTransform(raw: String?): FloatArray? {
        if (raw == null) return null
        var m = identity()
        var i = 0
        val s = raw.trim()
        while (i < s.length) {
            while (i < s.length && (s[i].isWhitespace() || s[i] == ',')) i++
            if (i >= s.length) break
            val nameEnd = run {
                var k = i
                while (k < s.length && (s[k].isLetter())) k++
                k
            }
            if (nameEnd == i) break
            val name = s.substring(i, nameEnd)
            val open = s.indexOf('(', nameEnd)
            val close = s.indexOf(')', open + 1)
            if (open < 0 || close < 0) break
            val args = s.substring(open + 1, close).split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
            val n = when (name) {
                "matrix" -> if (args.size >= 6) matrix(args[0], args[1], args[2], args[3], args[4], args[5]) else null
                "translate" -> translate(args.getOrElse(0) { 0f }, args.getOrElse(1) { 0f })
                "scale" -> scale(args.getOrElse(0) { 1f }, args.getOrElse(1) { args.getOrElse(0) { 1f } })
                "rotate" -> {
                    val a = args.getOrElse(0) { 0f }
                    if (args.size >= 3) {
                        multiply(translate(args[1], args[2]), multiply(rotate(a), translate(-args[1], -args[2])))
                    } else rotate(a)
                }
                "skewX" -> skewX(args.getOrElse(0) { 0f })
                "skewY" -> skewY(args.getOrElse(0) { 0f })
                else -> null
            } ?: break
            m = multiply(m, n)
            i = close + 1
        }
        return m
    }

    fun identity(): FloatArray = floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
    fun translate(tx: Float, ty: Float): FloatArray = floatArrayOf(1f, 0f, 0f, 1f, tx, ty)
    fun scale(sx: Float, sy: Float): FloatArray = floatArrayOf(sx, 0f, 0f, sy, 0f, 0f)
    fun matrix(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float): FloatArray = floatArrayOf(a, b, c, d, e, f)
    fun rotate(deg: Float): FloatArray {
        val r = deg * kotlin.math.PI.toFloat() / 180f
        val cs = kotlin.math.cos(r)
        val sn = kotlin.math.sin(r)
        return floatArrayOf(cs, sn, -sn, cs, 0f, 0f)
    }
    fun skewX(deg: Float): FloatArray = floatArrayOf(1f, 0f, kotlin.math.tan(deg * kotlin.math.PI.toFloat() / 180f), 1f, 0f, 0f)
    fun skewY(deg: Float): FloatArray = floatArrayOf(1f, kotlin.math.tan(deg * kotlin.math.PI.toFloat() / 180f), 0f, 1f, 0f, 0f)

    fun multiply(m1: FloatArray, m2: FloatArray): FloatArray = floatArrayOf(
        m1[0] * m2[0] + m1[2] * m2[1],
        m1[1] * m2[0] + m1[3] * m2[1],
        m1[0] * m2[2] + m1[2] * m2[3],
        m1[1] * m2[2] + m1[3] * m2[3],
        m1[0] * m2[4] + m1[2] * m2[5] + m1[4],
        m1[1] * m2[4] + m1[3] * m2[5] + m1[5],
    )

    fun parsePoints(raw: String?): List<Pair<Float, Float>> {
        if (raw == null) return emptyList()
        val nums = raw.trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
        val out = ArrayList<Pair<Float, Float>>(nums.size / 2)
        var i = 0
        while (i + 1 < nums.size) {
            out += nums[i] to nums[i + 1]
            i += 2
        }
        return out
    }

    fun parseStyle(raw: String?): Map<String, String> {
        if (raw == null) return emptyMap()
        return raw.split(';').mapNotNull { piece ->
            val idx = piece.indexOf(':')
            if (idx < 0) return@mapNotNull null
            val k = piece.substring(0, idx).trim()
            val v = piece.substring(idx + 1).trim()
            if (k.isEmpty()) null else k to v
        }.toMap()
    }

    private val NAMED_COLORS: Map<String, Color> = mapOf(
        "black" to Color(0xFF000000),
        "white" to Color(0xFFFFFFFF),
        "red" to Color(0xFFFF0000),
        "green" to Color(0xFF008000),
        "blue" to Color(0xFF0000FF),
        "yellow" to Color(0xFFFFFF00),
        "cyan" to Color(0xFF00FFFF),
        "magenta" to Color(0xFFFF00FF),
        "gray" to Color(0xFF808080),
        "grey" to Color(0xFF808080),
        "silver" to Color(0xFFC0C0C0),
        "maroon" to Color(0xFF800000),
        "olive" to Color(0xFF808000),
        "lime" to Color(0xFF00FF00),
        "aqua" to Color(0xFF00FFFF),
        "teal" to Color(0xFF008080),
        "navy" to Color(0xFF000080),
        "fuchsia" to Color(0xFFFF00FF),
        "purple" to Color(0xFF800080),
        "orange" to Color(0xFFFFA500),
        "transparent" to Color.Transparent,
    )
}
