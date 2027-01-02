package com.parsleyj.vektor.render.internal.outbound

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShaderUniformDeclarationsTest {
    @Test
    fun `recognizes float declarations at the start`() {
        val declarations = scanShaderUniforms(program = "uniform float value;")
        assertTrue(actual = declarations.hasFloats(name = "value", count = 1))
        assertFalse(actual = declarations.hasFloats(name = "value", count = 2))
    }

    @Test
    fun `recognizes each supported type and exact shape`() {
        val declarations =
            scanShaderUniforms(
                program =
                    "uniform half h; uniform float2 f2; uniform half2 h2; uniform float3 f3; uniform half3 h3; " +
                        "uniform float4 f4; uniform half4 h4; uniform int i; uniform shader s;",
            )
        for (case in listOf("h" to 1, "f2" to 2, "h2" to 2, "f3" to 3, "h3" to 3, "f4" to 4, "h4" to 4)) {
            assertTrue(actual = declarations.hasFloats(name = case.first, count = case.second), message = case.first)
            assertFalse(
                actual = declarations.hasFloats(name = case.first, count = case.second % 4 + 1),
                message = case.first,
            )
        }
        assertTrue(actual = declarations.hasInt(name = "i"))
        assertTrue(actual = declarations.hasShader(name = "s"))
        assertFalse(actual = declarations.hasInt(name = "s"))
        assertFalse(actual = declarations.hasShader(name = "i"))
    }

    @Test
    fun `comments cannot declare uniforms or hide following declarations`() {
        val declarations =
            scanShaderUniforms(
                program =
                    """
                    // uniform float4 vkBox;
                    /* uniform shader backdrop; } */
                    uniform /* comment */ float value;
                    """.trimIndent(),
            )
        assertFalse(actual = declarations.hasFloats(name = "vkBox", count = 4))
        assertFalse(actual = declarations.hasShader(name = "backdrop"))
        assertTrue(actual = declarations.hasFloats(name = "value", count = 1))
    }

    @Test
    fun `only complete unqualified declarations count`() {
        val declarations =
            scanShaderUniforms(
                program =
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
        assertFalse(actual = declarations.hasFloats(name = "color", count = 4))
        assertFalse(actual = declarations.hasFloats(name = "array", count = 1))
        assertFalse(actual = declarations.hasFloats(name = "a", count = 1))
        assertFalse(actual = declarations.hasFloats(name = "b", count = 1))
        assertFalse(actual = declarations.hasFloats(name = "matrix", count = 4))
        assertTrue(actual = declarations.hasFloats(name = "afterBrace", count = 2))
        assertFalse(actual = declarations.hasFloats(name = "unfinished", count = 1))
    }
}
