package com.parsleyj.vektor.core

data class Rect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height
    val isEmpty: Boolean get() = width <= 0f || height <= 0f

    fun union(other: Rect): Rect = when {
        isEmpty -> other
        other.isEmpty -> this
        else -> {
            val l = minOf(x, other.x)
            val t = minOf(y, other.y)
            val r = maxOf(right, other.right)
            val b = maxOf(bottom, other.bottom)
            Rect(l, t, r - l, b - t)
        }
    }

    fun intersect(other: Rect): Rect? {
        val l = maxOf(x, other.x)
        val t = maxOf(y, other.y)
        val r = minOf(right, other.right)
        val b = minOf(bottom, other.bottom)
        if (r <= l || b <= t) return null
        return Rect(l, t, r - l, b - t)
    }

    fun contains(p: Point): Boolean =
        p.x >= x && p.x < right && p.y >= y && p.y < bottom
}
