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
import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Text in a slot is Compose's business; the template's own text is vektor's and is not disturbed. */
@OptIn(ExperimentalTestApi::class)
class SlotTextTest {
    /**
     * R33: `BasicText` in a slot is measured with fixed constraints of the box's on-screen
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
                    Box(Modifier.size(CANVAS_DP.dp).testTag("slotted").background(Color.White)) {
                        Vektor(svg = TEMPLATE, modifier = Modifier.fillMaxSize(), viewState = viewState, fontResolver = slotted) {
                            Slot(
                                key = "text",
                                placement = SlotPlacement.Element("photo"),
                                geometry = { SlotGeometry(BOX, rotationDegrees = ROTATION_DEGREES) },
                            ) {
                                BasicText(
                                    "Slot text",
                                    Modifier.layout { measurable, constraints ->
                                        seen = constraints
                                        val placeable = measurable.measure(constraints)
                                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                                    },
                                )
                            }
                        }
                    }
                    Box(Modifier.size(CANVAS_DP.dp)) {
                        Vektor(svg = TEMPLATE, modifier = Modifier.fillMaxSize(), fontResolver = bare)
                    }
                }
            }
            for (zoom in listOf(1f, ZOOM)) {
                viewState.viewTransform = Affine.scale(zoom, zoom)
                waitForIdle()
                val width = (BOX.width * zoom).roundToInt()
                val height = (BOX.height * zoom).roundToInt()
                assertEquals(Constraints.fixed(width, height), seen, "fixed on-screen constraints at zoom $zoom")
            }
            val darkPixels =
                pixels("slotted").let { px ->
                    (0 until px.height).sumOf { y -> (0 until px.width).count { x -> px[x, y].red < DARK && px[x, y].green < DARK } }
                }
            assertTrue(darkPixels > 0, "the slot's text painted")
            assertEquals(bare.families.toSet(), slotted.families.toSet(), "the slot asked the resolver for no font")
        }

    /**
     * R34: pixels of the template outside the slot's region are bit-identical with and without
     * the slot, template text included.
     */
    @Test
    fun template_text_unchanged_by_slots() =
        runComposeUiTest {
            val resolver = RecordingResolver()
            setContent {
                PixelRow {
                    Box(Modifier.size(CANVAS_DP.dp).testTag("slotted").background(Color.White)) {
                        Vektor(svg = TEMPLATE, modifier = Modifier.fillMaxSize(), fontResolver = resolver) {
                            Slot("text", SlotPlacement.Element("photo")) { Fill(SlotBlue) }
                        }
                    }
                    Box(Modifier.size(CANVAS_DP.dp).testTag("bare").background(Color.White)) {
                        Vektor(svg = TEMPLATE, modifier = Modifier.fillMaxSize(), fontResolver = resolver)
                    }
                }
            }
            waitForIdle()
            val slotted = pixels("slotted")
            val bare = pixels("bare")
            var compared = 0
            for (y in 0 until slotted.height) {
                for (x in 0 until slotted.width) {
                    val inRegion =
                        x in (BOX.x - MARGIN).toInt()..(BOX.x + BOX.width + MARGIN).toInt() &&
                            y in (BOX.y - MARGIN).toInt()..(BOX.y + BOX.height + MARGIN).toInt()
                    if (!inRegion) {
                        assertEquals(bare[x, y], slotted[x, y], "pixel ($x, $y) outside the slot region")
                        compared++
                    }
                }
            }
            assertTrue(compared > slotted.width * slotted.height / 2, "most of the canvas was compared")
        }
}

/** A row in which a dp is a pixel on every device, so the numbers of the template are pixels. */
@Composable
private fun PixelRow(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides Density(1f)) {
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
private val BOX: Rect = Rect(50f, 50f, 40f, 30f)

private const val TEMPLATE: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
        """<rect x="0" y="0" width="100" height="100" fill="#ffffff"/>""" +
        """<text x="5" y="25" font-family="Brand" font-size="14" fill="#000000">Hello</text>""" +
        """<rect id="photo" x="50" y="50" width="40" height="30" fill="#ff0000"/></svg>"""
