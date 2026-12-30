package com.parsleyj.vektor.render.internal.domain

private const val SHADER_MIN_API: Int = 33

internal fun canRunAndroidShader(
    apiLevel: Int,
    hardwareAccelerated: Boolean,
): Boolean = hardwareAccelerated && apiLevel >= SHADER_MIN_API
