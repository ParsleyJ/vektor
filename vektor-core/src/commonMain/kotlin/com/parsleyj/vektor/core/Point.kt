package com.parsleyj.vektor.core

import kotlin.jvm.JvmInline

@JvmInline
value class Point(val packed: Long) {
    val x: Float get() = Float.fromBits((packed ushr 32).toInt())
    val y: Float get() = Float.fromBits(packed.toInt())

    companion object
}

fun Point(x: Float, y: Float): Point {
    val hi = (x.toRawBits().toLong() and 0xFFFFFFFFL) shl 32
    val lo = y.toRawBits().toLong() and 0xFFFFFFFFL
    return Point(hi or lo)
}
