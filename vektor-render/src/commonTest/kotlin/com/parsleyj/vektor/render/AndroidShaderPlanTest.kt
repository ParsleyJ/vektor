package com.parsleyj.vektor.render

import com.parsleyj.vektor.render.internal.domain.canRunAndroidShader
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidShaderPlanTest {
    @Test
    fun `runtime shaders need API 33 and a hardware canvas`() {
        assertTrue(actual = canRunAndroidShader(apiLevel = 33, hardwareAccelerated = true))
        assertFalse(actual = canRunAndroidShader(apiLevel = 32, hardwareAccelerated = true))
        assertFalse(actual = canRunAndroidShader(apiLevel = 33, hardwareAccelerated = false))
    }
}
