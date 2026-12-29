package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderEffectEntry
import com.parsleyj.vektor.render.shaderEffectsOf
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ShaderEffectCompositionTest {
    @Test
    fun `missing shader reports once across redraws`() = runComposeUiTest {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="missing"/></svg>
            """.trimIndent()
        val document = VektorParser.parse(svg).doc
        val size = mutableFloatStateOf(32f)
        val issues = mutableListOf<SvgIssue>()
        setContent {
            Vektor(document, modifier = Modifier.size(size.floatValue.dp).testTag("drawing"), onIssue = issues::add)
        }
        onNodeWithTag("drawing").captureToImage()
        runOnIdle { size.floatValue = 40f }
        onNodeWithTag("drawing").captureToImage()
        kotlin.test.assertEquals(1, issues.count { it.message.contains("missing") })
    }

    @Test
    fun `text overload paints registered shader`() = runComposeUiTest {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="swap"/></svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            half4 main(float2 p) {
                half4 c = content.eval(p);
                return half4(c.b, c.g, c.r, c.a);
            }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry("swap", ShaderEffect(program)))
        setContent {
            Vektor(svg, modifier = Modifier.size(32.dp).testTag("drawing"), effects = effects)
        }

        val pixels = onNodeWithTag("drawing").captureToImage().toPixelMap()
        val pixel = pixels[pixels.width / 2, pixels.height / 2]
        assertTrue(pixel.blue > 0.9f && pixel.red < 0.1f, "expected blue, got $pixel")
    }

    @Test
    fun `uniform state repaints without recomposing`() = runComposeUiTest {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="tint"/></svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform float amount;
            half4 main(float2 p) {
                half4 c = content.eval(p);
                return half4(c.r * amount, 0, c.r * (1 - amount), c.a);
            }
            """.trimIndent()
        val document = VektorParser.parse(svg).doc
        val amount = mutableFloatStateOf(1f)
        val effects = shaderEffectsOf(ShaderEffectEntry("tint", ShaderEffect(program) { uniform("amount", amount.floatValue) }))
        var compositions = 0
        setContent {
            SideEffect { compositions++ }
            Vektor(document, modifier = Modifier.size(32.dp).testTag("drawing"), effects = effects)
        }
        val first = onNodeWithTag("drawing").captureToImage().toPixelMap()
        assertTrue(first[first.width / 2, first.height / 2].red > 0.9f)
        val before = compositions
        runOnIdle { amount.floatValue = 0f }
        val second = onNodeWithTag("drawing").captureToImage().toPixelMap()
        assertTrue(second[second.width / 2, second.height / 2].blue > 0.9f)
        kotlin.test.assertEquals(before, compositions)
    }

    @Test
    fun `Vektor paints registered shader`() = runComposeUiTest {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="swap"/></svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            half4 main(float2 p) {
                half4 c = content.eval(p);
                return half4(c.b, c.g, c.r, c.a);
            }
            """.trimIndent()
        val document = VektorParser.parse(svg).doc
        val effects = shaderEffectsOf(ShaderEffectEntry("swap", ShaderEffect(program)))
        setContent {
            Vektor(document, modifier = Modifier.size(32.dp).testTag("drawing"), effects = effects)
        }

        val pixels = onNodeWithTag("drawing").captureToImage().toPixelMap()
        val pixel = pixels[pixels.width / 2, pixels.height / 2]
        assertTrue(pixel.blue > 0.9f && pixel.red < 0.1f, "expected blue, got $pixel")
    }
}
