package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.FontResolver
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Text in a slot is Compose's business; the template's own text is vektor's and is not disturbed. */
@OptIn(ExperimentalTestApi::class)
class SlotTextTest {
    /**
     * `BasicText` in a slot is measured with fixed constraints of the box's on-screen
     * pixel size, whatever the slot's rotation; it paints; and vektor asks the font resolver
     * for nothing on its behalf (same lookups as without the slot).
     */
    @Test
    fun text_slot_gets_box_and_transform_only() =
        runComposeUiTest {
            val slotted = RecordingResolver()
            val bare = RecordingResolver()
            val viewState = VektorViewState()
            var seen = Constraints()
            setContent {
                PixelRow {
                    Box(
                        modifier =
                            Modifier
                                .size(
                                    size = CANVAS_DP.dp,
                                ).testTag(tag = "slotted")
                                .background(color = Color.White),
                    ) {
                        Vektor(
                            svg = TEMPLATE,
                            modifier = Modifier.fillMaxSize(),
                            viewState = viewState,
                            fontResolver = slotted,
                        ) {
                            Slot(
                                key = "text",
                                placement = SlotPlacement.Element(id = "tile"),
                                geometry = { SlotGeometry(box = BOX, rotationDegrees = ROTATION_DEGREES) },
                            ) {
                                BasicText(
                                    text = "Slot text",
                                    modifier =
                                        Modifier.layout { measurable, constraints ->
                                            seen = constraints
                                            val placeable = measurable.measure(constraints = constraints)
                                            layout(
                                                width = placeable.width,
                                                height = placeable.height,
                                            ) { placeable.place(x = 0, y = 0) }
                                        },
                                )
                            }
                        }
                    }
                    Box(modifier = Modifier.size(size = CANVAS_DP.dp)) {
                        Vektor(svg = TEMPLATE, modifier = Modifier.fillMaxSize(), fontResolver = bare)
                    }
                }
            }
            for (zoom in listOf(1f, ZOOM)) {
                viewState.viewTransform = Affine.scale(sx = zoom, sy = zoom)
                waitForIdle()
                val width = (BOX.width * zoom).roundToInt()
                val height = (BOX.height * zoom).roundToInt()
                assertEquals(
                    expected = Constraints.fixed(width = width, height = height),
                    actual = seen,
                    message = "fixed on-screen constraints at zoom $zoom",
                )
            }
            val darkPixels =
                pixels(tag = "slotted").let { px ->
                    (0 until px.height).sumOf { y ->
                        (0 until px.width).count { x ->
                            px[x, y].red < DARK &&
                                px[x, y].green < DARK
                        }
                    }
                }
            assertTrue(actual = darkPixels > 0, message = "the slot's text painted")
            assertEquals(
                expected = bare.families.toSet(),
                actual = slotted.families.toSet(),
                message = "the slot asked the resolver for no font",
            )
        }

    /**
     * Pixels of the template outside the slot's region are bit-identical with and without
     * the slot, template text included.
     */
    @Test
    fun template_text_unchanged_by_slots() =
        runComposeUiTest {
            val resolver = RecordingResolver()
            setContent {
                PixelRow {
                    Box(
                        modifier =
                            Modifier
                                .size(
                                    size = CANVAS_DP.dp,
                                ).testTag(tag = "slotted")
                                .background(color = Color.White),
                    ) {
                        Vektor(svg = TEMPLATE, modifier = Modifier.fillMaxSize(), fontResolver = resolver) {
                            Slot(
                                key = "text",
                                placement = SlotPlacement.Element(id = "tile"),
                            ) { Fill(color = SlotBlue) }
                        }
                    }
                    Box(
                        modifier =
                            Modifier
                                .size(
                                    size = CANVAS_DP.dp,
                                ).testTag(tag = "bare")
                                .background(color = Color.White),
                    ) {
                        Vektor(svg = TEMPLATE, modifier = Modifier.fillMaxSize(), fontResolver = resolver)
                    }
                }
            }
            waitForIdle()
            val slotted = pixels(tag = "slotted")
            val bare = pixels(tag = "bare")
            var compared = 0
            for (y in 0 until slotted.height) {
                for (x in 0 until slotted.width) {
                    val inRegion =
                        x in (BOX.x - MARGIN).toInt()..(BOX.x + BOX.width + MARGIN).toInt() &&
                            y in (BOX.y - MARGIN).toInt()..(BOX.y + BOX.height + MARGIN).toInt()
                    if (!inRegion) {
                        assertEquals(
                            expected = bare[x, y],
                            actual = slotted[x, y],
                            message = "pixel ($x, $y) outside the slot region",
                        )
                        compared++
                    }
                }
            }
            assertTrue(
                actual = compared > slotted.width * slotted.height / 2,
                message = "most of the canvas was compared",
            )
        }
}

/** A row in which a dp is a pixel on every device, so the numbers of the template are pixels. */
@Composable
private fun PixelRow(content: @Composable () -> Unit) {
    CompositionLocalProvider(value = LocalDensity provides Density(density = 1f)) {
        Row { content() }
    }
}

private class RecordingResolver : FontResolver {
    val families: MutableList<String> = mutableListOf()

    override fun resolve(
        family: String,
        weight: FontWeight,
        style: FontStyle,
    ): FontFamily? {
        families += family
        return FontFamily.Monospace
    }
}

private const val CANVAS_DP = 100
private const val ZOOM = 2f
private const val ROTATION_DEGREES = 20f
private const val MARGIN = 2f
private const val DARK = 0.5f
private val BOX: Rect = Rect(x = 50f, y = 50f, width = 40f, height = 30f)

private const val TEMPLATE: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
        """<rect x="0" y="0" width="100" height="100" fill="#ffffff"/>""" +
        """<text x="5" y="25" font-family="Brand" font-size="14" fill="#000000">Hello</text>""" +
        """<rect id="tile" x="50" y="50" width="40" height="30" fill="#ff0000"/></svg>"""
