package com.parsleyj.vektor.core

enum class LengthUnit {
    USER, PX, PT, PC, MM, CM, IN, EM, EX, PERCENT,
}

data class Length(val value: Float, val unit: LengthUnit)

data class LengthContext(
    val viewportRefLength: Float,
    val fontSize: Float,
    val dpi: Float = 96f,
)

fun Length.resolve(ctx: LengthContext): Float = when (unit) {
    LengthUnit.USER, LengthUnit.PX -> value
    LengthUnit.PT -> value * (ctx.dpi / 72f)
    LengthUnit.PC -> value * (ctx.dpi / 6f)
    LengthUnit.MM -> value * (ctx.dpi / 25.4f)
    LengthUnit.CM -> value * (ctx.dpi / 2.54f)
    LengthUnit.IN -> value * ctx.dpi
    LengthUnit.EM -> value * ctx.fontSize
    LengthUnit.EX -> value * ctx.fontSize * 0.5f
    LengthUnit.PERCENT -> value / 100f * ctx.viewportRefLength
}
