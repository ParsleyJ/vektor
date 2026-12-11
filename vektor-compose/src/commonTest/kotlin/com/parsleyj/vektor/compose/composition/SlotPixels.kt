package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import kotlin.math.abs
import kotlin.math.max
import kotlin.test.assertTrue

/** The slot content colour the pixel tests paint; the same as `SLOT_HEX`. */
internal val SlotBlue: Color = Color(0xFF0000FF)

/** [SlotBlue] as an SVG colour, for the template-shape reference documents. */
internal const val SLOT_HEX: String = "#0000ff"

/** Side of the square test canvases, in dp; the test documents use a 100×100 viewBox. */
private const val CANVAS_DP = 100

/**
 * Mounts [svg] with a slot of solid [SlotBlue] content replacing element `photo`, on a white
 * 100.dp canvas tagged [tag].
 */
@Composable
internal fun SlottedCanvas(
    svg: String,
    tag: String,
    clipping: SlotClipping = SlotClipping.Template,
    content: @Composable () -> Unit = { Box(Modifier.fillMaxSize().background(SlotBlue)) },
) {
    Box(Modifier.size(CANVAS_DP.dp).testTag(tag).background(Color.White)) {
        Vektor(svg = svg, modifier = Modifier.fillMaxSize()) {
            Slot(key = "photo", placement = SlotPlacement.Element("photo"), clipping = clipping, content = content)
        }
    }
}

/** Mounts [svg] with no slots on a white 100.dp canvas tagged [tag]. */
@Composable
internal fun TemplateCanvas(
    svg: String,
    tag: String,
) {
    Box(Modifier.size(CANVAS_DP.dp).testTag(tag).background(Color.White)) {
        Vektor(svg = svg, modifier = Modifier.fillMaxSize())
    }
}

/**
 * Mounts [slotted] with a [SlotBlue] slot replacing `photo`, and [reference] (the same
 * template with a [SLOT_HEX] shape in place of the slot), side by side.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.mountParity(
    slotted: String,
    reference: String,
) {
    setContent {
        Row {
            SlottedCanvas(slotted, "slotted")
            TemplateCanvas(reference, "reference")
        }
    }
    waitForIdle()
}

/** The pixels of the node tagged [tag]. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.pixels(tag: String): PixelMap = onNodeWithTag(tag).captureToImage().toPixelMap()

/** The pixel at viewBox point ([x], [y]) of a 100×100-viewBox capture. */
internal fun PixelMap.at(
    x: Float,
    y: Float,
): Color = this[(x / CANVAS_DP * width).toInt(), (y / CANVAS_DP * height).toInt()]

/** Largest channel difference between [a] and [b], alpha included. */
internal fun channelDelta(
    a: Color,
    b: Color,
): Float = max(max(abs(a.red - b.red), abs(a.green - b.green)), max(abs(a.blue - b.blue), abs(a.alpha - b.alpha)))

/** Asserts that the pixel at ([x], [y]) is [expected] within [tolerance] per channel. */
internal fun PixelMap.assertColorAt(
    x: Float,
    y: Float,
    expected: Color,
    tolerance: Float,
    what: String,
) {
    val actual = at(x, y)
    assertTrue(channelDelta(actual, expected) <= tolerance, "$what at ($x, $y): expected $expected, got $actual")
}

/**
 * Parity of [slotted] against [reference]: per-pixel max channel delta ≤ 3/255 on ≥ 99.5 % of
 * pixels and ≤ 32/255 on the rest (resampling and anti-aliased edges).
 */
internal fun assertParity(
    slotted: PixelMap,
    reference: PixelMap,
    what: String,
) {
    assertTrue(slotted.width == reference.width && slotted.height == reference.height, "$what: capture sizes differ")
    var close = 0
    var worst = 0f
    for (y in 0 until slotted.height) {
        for (x in 0 until slotted.width) {
            val delta = channelDelta(slotted[x, y], reference[x, y])
            if (delta <= 3f / 255f) {
                close++
            }
            worst = max(worst, delta)
        }
    }
    val total = slotted.width * slotted.height
    assertTrue(close >= total * 0.995f, "$what: only $close of $total pixels within 3/255")
    assertTrue(worst <= 32f / 255f, "$what: worst channel delta ${worst * 255f}/255")
}
