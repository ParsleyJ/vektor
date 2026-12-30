package com.parsleyj.vektor.render.internal.outbound

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShaderUniformDeclarationsTest {
    @Test
    fun `recognizes float declarations at the start`() {
        val declarations = scanShaderUniforms("uniform float value;")
        assertTrue(declarations.hasFloats("value", 1))
        assertFalse(declarations.hasFloats("value", 2))
    }

    @Test
    fun `recognizes each supported type and exact shape`() {
        val declarations =
            scanShaderUniforms(
                "uniform half h; uniform float2 f2; uniform half2 h2; uniform float3 f3; uniform half3 h3; " +
                    "uniform float4 f4; uniform half4 h4; uniform int i; uniform shader s;",
            )
        for (case in listOf("h" to 1, "f2" to 2, "h2" to 2, "f3" to 3, "h3" to 3, "f4" to 4, "h4" to 4)) {
            assertTrue(declarations.hasFloats(case.first, case.second), case.first)
            assertFalse(declarations.hasFloats(case.first, case.second % 4 + 1), case.first)
        }
        assertTrue(declarations.hasInt("i"))
        assertTrue(declarations.hasShader("s"))
        assertFalse(declarations.hasInt("s"))
        assertFalse(declarations.hasShader("i"))
    }

    @Test
    fun `comments cannot declare uniforms or hide following declarations`() {
        val declarations =
            scanShaderUniforms(
                """
                // uniform float4 vkBox;
                /* uniform shader backdrop; } */
                uniform /* comment */ float value;
                """.trimIndent(),
            )
        assertFalse(declarations.hasFloats("vkBox", 4))
        assertFalse(declarations.hasShader("backdrop"))
        assertTrue(declarations.hasFloats("value", 1))
    }

    @Test
    fun `only complete unqualified declarations count`() {
        val declarations =
            scanShaderUniforms(
                """
                layout(color) uniform half4 color;
                uniform float array[2];
                uniform float a, b;
                uniform float4x4 matrix;
                void main() {} uniform
                  float2
                  afterBrace  ;
                uniform float unfinished
                """.trimIndent(),
            )
        assertFalse(declarations.hasFloats("color", 4))
        assertFalse(declarations.hasFloats("array", 1))
        assertFalse(declarations.hasFloats("a", 1))
        assertFalse(declarations.hasFloats("b", 1))
        assertFalse(declarations.hasFloats("matrix", 4))
        assertTrue(declarations.hasFloats("afterBrace", 2))
        assertFalse(declarations.hasFloats("unfinished", 1))
    }
}
