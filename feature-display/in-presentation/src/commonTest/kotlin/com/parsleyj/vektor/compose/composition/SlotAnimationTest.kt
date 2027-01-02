package com.parsleyj.vektor.compose.composition

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.test.Test

/** A slot whose geometry changes every frame stays layered under the overlay and inside its clip. */
@OptIn(ExperimentalTestApi::class)
class SlotAnimationTest {
    /**
     * With the clock driven by hand, at five sampled frames the slot's pixels are at the
     * interpolated position, the template overlay above still covers them, and the element's clip
     * edges hold while the slot slides through them.
     */
    @Test
    fun animated_geometry_layered_and_clipped_each_frame() =
        runComposeUiTest {
            var x by mutableFloatStateOf(value = START_X)
            mainClock.autoAdvance = false
            setContent {
                Canvas100(svg = TEMPLATE) {
                    Slot(key = "slide", placement = SlotPlacement.Element(id = "tile"), geometry = {
                        SlotGeometry(box = Rect(x = x, y = BOX_Y, width = BOX_SIZE, height = BOX_SIZE))
                    }) {
                        Fill(color = SlotBlue)
                    }
                }
            }
            repeat(times = WARMUP_FRAMES) { mainClock.advanceTimeByFrame() }
            for (step in 0 until SAMPLES) {
                x = START_X + (END_X - START_X) * step / (SAMPLES - 1)
                mainClock.advanceTimeByFrame()
                val frame = pixels(tag = "c")
                val label = "frame $step, box at x=$x"
                frame.assertColorAt(
                    x = OVERLAY_X + 1f,
                    y = ROW,
                    expected = Color.Red,
                    tolerance = TOLERANCE,
                    what = "$label: overlay stays above the slot",
                )
                frame.assertColorAt(
                    x = ROW,
                    y = CLIP_TOP_ROW,
                    expected = Color.Green,
                    tolerance = TOLERANCE,
                    what = "$label: nothing outside the box rows",
                )
                for (probe in PROBES) {
                    val covered = x <= probe && probe < x + BOX_SIZE
                    val visible =
                        covered && probe in CLIP_LEFT..CLIP_RIGHT && probe !in OVERLAY_X..OVERLAY_X + OVERLAY_W
                    val expected =
                        if (visible) {
                            SlotBlue
                        } else if (probe in OVERLAY_X..OVERLAY_X + OVERLAY_W) {
                            Color.Red
                        } else {
                            Color.Green
                        }
                    frame.assertColorAt(
                        x = probe,
                        y = ROW,
                        expected = expected,
                        tolerance = TOLERANCE,
                        what = "$label: probe column $probe",
                    )
                }
            }
        }
}

private const val TOLERANCE: Float = 3f / 255f
private const val WARMUP_FRAMES = 5
private const val SAMPLES = 5
private const val START_X = 0f
private const val END_X = 70f
private const val BOX_Y = 40f
private const val BOX_SIZE = 20f
private const val ROW = 50f
private const val CLIP_TOP_ROW = 20f
private const val CLIP_LEFT = 20f
private const val CLIP_RIGHT = 80f
private const val OVERLAY_X = 40f
private const val OVERLAY_W = 10f

/** Columns sampled on the slot's row: on both sides of each clip edge and of the overlay. */
private val PROBES: List<Float> = listOf(10f, 18f, 22f, 35f, 45f, 55f, 78f, 82f, 90f)

private const val TEMPLATE: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
        """<defs><clipPath id="window"><rect x="20" y="0" width="60" height="100"/></clipPath></defs>""" +
        """<rect id="base" x="0" y="0" width="100" height="100" fill="#00ff00"/>""" +
        """<rect id="tile" x="0" y="40" width="20" height="20" fill="#ff0000" clip-path="url(#window)"/>""" +
        """<rect id="overlay" x="40" y="0" width="10" height="100" fill="#ff0000"/></svg>"""
