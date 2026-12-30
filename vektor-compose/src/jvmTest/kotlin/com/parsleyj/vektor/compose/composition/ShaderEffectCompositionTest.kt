package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderEffectEntry
import com.parsleyj.vektor.render.shaderEffectsOf
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ShaderEffectCompositionTest {
    @Test
    fun `full view backdrop remains visible at two times zoom`() =
        runComposeUiTest {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 1500 1500">
                  <g enable-background="new">
                    <rect width="1500" height="1500" fill="red" fill-opacity="0.5"/>
                    <rect width="1500" height="1500" vk:effect="copy"/>
                  </g>
                </svg>
                """.trimIndent()
            val document = VektorParser.parse(svg).doc
            val program = "uniform shader content; uniform shader backdrop; half4 main(float2 p) { return backdrop.eval(p); }"
            val effects = shaderEffectsOf(ShaderEffectEntry("copy", ShaderEffect(program)))
            val issues = mutableListOf<SvgIssue>()
            setContent {
                val view = remember { VektorViewState().apply { viewTransform = Affine.scale(2f, 2f) } }
                Vektor(
                    document,
                    modifier = Modifier.requiredSize(1500.dp).testTag("drawing"),
                    effects = effects,
                    viewState = view,
                    onIssue = issues::add,
                )
            }
            val pixels = onNodeWithTag("drawing").captureToImage().toPixelMap()
            val pixel = pixels[pixels.width / 2, pixels.height / 2]
            assertTrue(pixel.red > 0.9f && pixel.green < 0.35f, "expected copied red backdrop, got $pixel")
            assertTrue(issues.none { it.message.contains("pixel budget") }, "$issues")
        }

    @Test
    fun `recreating an animated registry does not restart view time`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 32 32">
                  <rect width="32" height="32" vk:effect="time"/>
                </svg>
                """.trimIndent()
            val document = VektorParser.parse(svg).doc
            val revision = mutableStateOf(0)
            var time = -1f
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            setContent {
                val current = revision.value
                Vektor(
                    document,
                    modifier = Modifier.size((32 + current).dp),
                    effects = shaderEffectsOf(ShaderEffectEntry("time", ShaderEffect(program, animated = true) { time = timeSeconds })),
                )
            }
            mainClock.advanceTimeBy(600)
            waitForIdle()
            val before = time
            assertTrue(before > 0.3f)
            runOnIdle { revision.value++ }
            mainClock.advanceTimeBy(250)
            waitForIdle()
            assertTrue(time > before + 0.1f, "view time restarted at $time after $before")
        }

    @Test
    fun `later effects read the same running view time`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val prefix = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 32 32">"""
            val firstNode = """<rect width="16" height="32" fill="red" vk:effect="first"/>"""
            val secondNode = """<rect x="16" width="16" height="32" fill="red" vk:effect="second"/>"""
            val firstDocument = VektorParser.parse("$prefix$firstNode</svg>").doc
            val secondDocument = VektorParser.parse("$prefix$firstNode$secondNode</svg>").doc
            var firstTime = -1f
            var secondTime = -1f
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry("first", ShaderEffect(program, animated = true) { firstTime = timeSeconds }),
                    ShaderEffectEntry("second", ShaderEffect(program, animated = true) { secondTime = timeSeconds }),
                )
            val document = mutableStateOf(firstDocument)
            setContent { Vektor(document.value, modifier = Modifier.size(32.dp), effects = effects) }
            mainClock.advanceTimeBy(600)
            waitForIdle()
            val before = firstTime
            assertTrue(before > 0.3f)
            runOnIdle { document.value = secondDocument }
            mainClock.advanceTimeBy(100)
            waitForIdle()
            assertTrue(firstTime >= before, "view time restarted at $firstTime")
            kotlin.test.assertEquals(firstTime, secondTime)
        }

    @Test
    fun `removing an animated effect stops its frame loop`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="time"/></svg>
                """.trimIndent()
            val document = VektorParser.parse(svg).doc
            var draws = 0
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val animated = shaderEffectsOf(ShaderEffectEntry("time", ShaderEffect(program, animated = true) { draws++ }))
            val still = shaderEffectsOf(ShaderEffectEntry("time", ShaderEffect(program) { draws++ }))
            val selected = mutableStateOf(animated)
            setContent { Vektor(document, modifier = Modifier.size(32.dp), effects = selected.value) }
            mainClock.advanceTimeBy(100)
            waitForIdle()
            runOnIdle { selected.value = still }
            mainClock.advanceTimeBy(100)
            waitForIdle()
            val before = draws
            mainClock.advanceTimeBy(500)
            waitForIdle()
            kotlin.test.assertEquals(before, draws)
        }

    @Test
    fun `static shader does not redraw as clock advances`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="still"/></svg>
                """.trimIndent()
            val document = VektorParser.parse(svg).doc
            var draws = 0
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val effects = shaderEffectsOf(ShaderEffectEntry("still", ShaderEffect(program) { draws++ }))
            setContent { Vektor(document, modifier = Modifier.size(32.dp), effects = effects) }
            mainClock.advanceTimeBy(100)
            waitForIdle()
            val before = draws
            assertTrue(before > 0)
            mainClock.advanceTimeBy(500)
            waitForIdle()
            kotlin.test.assertEquals(before, draws)
        }

    @Test
    fun `animated shader advances without recomposition`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="time"/></svg>
                """.trimIndent()
            val document = VektorParser.parse(svg).doc
            val times = mutableListOf<Float>()
            val program =
                """
                uniform shader content; uniform float vkTime;
                half4 main(float2 p) { return content.eval(p) * (1.0 - vkTime * 0.1); }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry("time", ShaderEffect(program, animated = true) { times.add(timeSeconds) }))
            var compositions = 0
            setContent {
                SideEffect { compositions++ }
                Vektor(document, modifier = Modifier.size(32.dp), effects = effects)
            }
            mainClock.advanceTimeBy(100)
            waitForIdle()
            val before = compositions
            val first = times.last()
            mainClock.advanceTimeBy(500)
            waitForIdle()
            assertTrue(times.last() > first + 0.3f, "expected advancing time, got $times")
            kotlin.test.assertEquals(before, compositions)
        }

    @Test
    fun `missing shader reports once across redraws`() =
        runComposeUiTest {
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
    fun `text overload paints registered shader`() =
        runComposeUiTest {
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
    fun `uniform state repaints without recomposing`() =
        runComposeUiTest {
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
    fun `Vektor paints registered shader`() =
        runComposeUiTest {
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
