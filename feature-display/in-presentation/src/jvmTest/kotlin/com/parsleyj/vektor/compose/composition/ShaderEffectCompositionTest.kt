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
import com.parsleyj.vektor.compose.TestVektorParser
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.scene.ShaderEffect
import com.parsleyj.vektor.scene.ShaderEffectEntry
import com.parsleyj.vektor.scene.shaderEffectsOf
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
            val document = TestVektorParser.parse(xml = svg).doc
            val program = "uniform shader content; uniform shader backdrop; half4 main(float2 p) { return backdrop.eval(p); }"
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "copy", effect = ShaderEffect(program = program)))
            val issues = mutableListOf<SvgIssue>()
            setContent {
                val view = remember { VektorViewState().apply { viewTransform = Affine.scale(sx = 2f, sy = 2f) } }
                Vektor(
                    document = document,
                    modifier = Modifier.requiredSize(size = 1500.dp).testTag(tag = "drawing"),
                    effects = effects,
                    viewState = view,
                    onIssue = issues::add,
                )
            }
            val pixels = onNodeWithTag(testTag = "drawing").captureToImage().toPixelMap()
            val pixel = pixels[pixels.width / 2, pixels.height / 2]
            assertTrue(
                actual = pixel.red > 0.9f && pixel.green < 0.35f,
                message = "expected copied red backdrop, got $pixel",
            )
            assertTrue(actual = issues.none { it.message.contains(other = "pixel budget") }, message = "$issues")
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
            val document = TestVektorParser.parse(xml = svg).doc
            val revision = mutableStateOf(value = 0)
            var time = -1f
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            setContent {
                val current = revision.value
                Vektor(
                    document = document,
                    modifier = Modifier.size(size = (32 + current).dp),
                    effects =
                        shaderEffectsOf(
                            ShaderEffectEntry(
                                name = "time",
                                effect =
                                    ShaderEffect(program = program, animated = true) {
                                        time =
                                            timeSeconds
                                    },
                            ),
                        ),
                )
            }
            mainClock.advanceTimeBy(milliseconds = 600)
            waitForIdle()
            val before = time
            assertTrue(actual = before > 0.3f)
            runOnIdle { revision.value++ }
            mainClock.advanceTimeBy(milliseconds = 250)
            waitForIdle()
            assertTrue(actual = time > before + 0.1f, message = "view time restarted at $time after $before")
        }

    @Test
    fun `later effects read the same running view time`() =
        runComposeUiTest {
            mainClock.autoAdvance = false
            val prefix = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 32 32">"""
            val firstNode = """<rect width="16" height="32" fill="red" vk:effect="first"/>"""
            val secondNode = """<rect x="16" width="16" height="32" fill="red" vk:effect="second"/>"""
            val firstDocument = TestVektorParser.parse(xml = "$prefix$firstNode</svg>").doc
            val secondDocument = TestVektorParser.parse(xml = "$prefix$firstNode$secondNode</svg>").doc
            var firstTime = -1f
            var secondTime = -1f
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(
                        name = "first",
                        effect =
                            ShaderEffect(program = program, animated = true) {
                                firstTime =
                                    timeSeconds
                            },
                    ),
                    ShaderEffectEntry(
                        name = "second",
                        effect =
                            ShaderEffect(program = program, animated = true) {
                                secondTime =
                                    timeSeconds
                            },
                    ),
                )
            val document = mutableStateOf(value = firstDocument)
            setContent { Vektor(document = document.value, modifier = Modifier.size(size = 32.dp), effects = effects) }
            mainClock.advanceTimeBy(milliseconds = 600)
            waitForIdle()
            val before = firstTime
            assertTrue(actual = before > 0.3f)
            runOnIdle { document.value = secondDocument }
            mainClock.advanceTimeBy(milliseconds = 100)
            waitForIdle()
            assertTrue(actual = firstTime >= before, message = "view time restarted at $firstTime")
            kotlin.test.assertEquals(expected = firstTime, actual = secondTime)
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
            val document = TestVektorParser.parse(xml = svg).doc
            var draws = 0
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val animated =
                shaderEffectsOf(
                    ShaderEffectEntry(
                        name = "time",
                        effect = ShaderEffect(program = program, animated = true) { draws++ },
                    ),
                )
            val still =
                shaderEffectsOf(ShaderEffectEntry(name = "time", effect = ShaderEffect(program = program) { draws++ }))
            val selected = mutableStateOf(value = animated)
            setContent { Vektor(document = document, modifier = Modifier.size(size = 32.dp), effects = selected.value) }
            mainClock.advanceTimeBy(milliseconds = 100)
            waitForIdle()
            runOnIdle { selected.value = still }
            mainClock.advanceTimeBy(milliseconds = 100)
            waitForIdle()
            val before = draws
            mainClock.advanceTimeBy(milliseconds = 500)
            waitForIdle()
            kotlin.test.assertEquals(expected = before, actual = draws)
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
            val document = TestVektorParser.parse(xml = svg).doc
            var draws = 0
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val effects =
                shaderEffectsOf(ShaderEffectEntry(name = "still", effect = ShaderEffect(program = program) { draws++ }))
            setContent { Vektor(document = document, modifier = Modifier.size(size = 32.dp), effects = effects) }
            mainClock.advanceTimeBy(milliseconds = 100)
            waitForIdle()
            val before = draws
            assertTrue(actual = before > 0)
            mainClock.advanceTimeBy(milliseconds = 500)
            waitForIdle()
            kotlin.test.assertEquals(expected = before, actual = draws)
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
            val document = TestVektorParser.parse(xml = svg).doc
            val times = mutableListOf<Float>()
            val program =
                """
                uniform shader content; uniform float vkTime;
                half4 main(float2 p) { return content.eval(p) * (1.0 - vkTime * 0.1); }
                """.trimIndent()
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(
                        name = "time",
                        effect =
                            ShaderEffect(
                                program = program,
                                animated = true,
                            ) {
                                times.add(element = timeSeconds)
                            },
                    ),
                )
            var compositions = 0
            setContent {
                SideEffect { compositions++ }
                Vektor(document = document, modifier = Modifier.size(size = 32.dp), effects = effects)
            }
            mainClock.advanceTimeBy(milliseconds = 100)
            waitForIdle()
            val before = compositions
            val first = times.last()
            mainClock.advanceTimeBy(milliseconds = 500)
            waitForIdle()
            assertTrue(actual = times.last() > first + 0.3f, message = "expected advancing time, got $times")
            kotlin.test.assertEquals(expected = before, actual = compositions)
        }

    @Test
    fun `missing shader reports once across redraws`() =
        runComposeUiTest {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="missing"/></svg>
                """.trimIndent()
            val document = TestVektorParser.parse(xml = svg).doc
            val size = mutableFloatStateOf(value = 32f)
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Vektor(
                    document = document,
                    modifier = Modifier.size(size = size.floatValue.dp).testTag(tag = "drawing"),
                    onIssue = issues::add,
                )
            }
            onNodeWithTag(testTag = "drawing").captureToImage()
            runOnIdle { size.floatValue = 40f }
            onNodeWithTag(testTag = "drawing").captureToImage()
            kotlin.test.assertEquals(expected = 1, actual = issues.count { it.message.contains(other = "missing") })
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
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "swap", effect = ShaderEffect(program = program)))
            setContent {
                Vektor(svg = svg, modifier = Modifier.size(size = 32.dp).testTag(tag = "drawing"), effects = effects)
            }

            val pixels = onNodeWithTag(testTag = "drawing").captureToImage().toPixelMap()
            val pixel = pixels[pixels.width / 2, pixels.height / 2]
            assertTrue(actual = pixel.blue > 0.9f && pixel.red < 0.1f, message = "expected blue, got $pixel")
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
            val document = TestVektorParser.parse(xml = svg).doc
            val amount = mutableFloatStateOf(value = 1f)
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(
                        name = "tint",
                        effect =
                            ShaderEffect(program = program) {
                                uniform(name = "amount", value = amount.floatValue)
                            },
                    ),
                )
            var compositions = 0
            setContent {
                SideEffect { compositions++ }
                Vektor(
                    document = document,
                    modifier = Modifier.size(size = 32.dp).testTag(tag = "drawing"),
                    effects = effects,
                )
            }
            val first = onNodeWithTag(testTag = "drawing").captureToImage().toPixelMap()
            assertTrue(actual = first[first.width / 2, first.height / 2].red > 0.9f)
            val before = compositions
            runOnIdle { amount.floatValue = 0f }
            val second = onNodeWithTag(testTag = "drawing").captureToImage().toPixelMap()
            assertTrue(actual = second[second.width / 2, second.height / 2].blue > 0.9f)
            kotlin.test.assertEquals(expected = before, actual = compositions)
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
            val document = TestVektorParser.parse(xml = svg).doc
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "swap", effect = ShaderEffect(program = program)))
            setContent {
                Vektor(
                    document = document,
                    modifier = Modifier.size(size = 32.dp).testTag(tag = "drawing"),
                    effects = effects,
                )
            }

            val pixels = onNodeWithTag(testTag = "drawing").captureToImage().toPixelMap()
            val pixel = pixels[pixels.width / 2, pixels.height / 2]
            assertTrue(actual = pixel.blue > 0.9f && pixel.red < 0.1f, message = "expected blue, got $pixel")
        }
}
