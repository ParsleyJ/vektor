package com.parsleyj.vektor.core

data class Size(val width: Float, val height: Float) {
    val isEmpty: Boolean get() = width <= 0f || height <= 0f
}
