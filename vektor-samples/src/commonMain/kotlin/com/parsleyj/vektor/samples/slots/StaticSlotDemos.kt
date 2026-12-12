package com.parsleyj.vektor.samples.slots

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberVektorViewState
import com.parsleyj.vektor.core.geometry.Affine

private const val OVERSIZE_DP: Int = 400
private const val IRREGULAR_PHOTO_ID: String = "photo3"

/** Slots over the spread: the template's gold rings are drawn above the photo slots, and taps still reach the photos. */
@Composable
internal fun FrameOverPhotoDemo() {
    var taps by remember { mutableIntStateOf(0) }
    DemoColumn("Tap a photo, also on its gold ring: the ring is drawn over the photo, and the 'photo taps' count goes up.") {
        Vektor(svg = REFERENCE_SPREAD_SVG, modifier = Modifier.spreadFrame()) {
            PhotoSlots { photo -> PhotoFill(photo.color, Modifier.clickable { taps++ }, label = photo.id) }
        }
        Text("photo taps: $taps")
    }
}

/** The gutter gradient is multiplied over the template, so it shades photo 3 where it crosses the spine. */
@Composable
internal fun GutterShadingDemo() {
    var multiply by remember { mutableStateOf(value = true) }
    DemoColumn("Flip the switch: the shadow over the middle photo, where it crosses the spine, appears and disappears.") {
        LabeledSwitch("Multiply the gutter shade", multiply) { multiply = it }
        Vektor(
            svg = gutterSvg(multiply),
            modifier = Modifier.spreadFrame(),
        ) {
            PhotoSlots { photo -> PhotoFill(photo.color) }
        }
    }
}

/** Photos 3 and 5 have irregular clip corners; photo 3's content is oversized and shows past them when unclipped. */
@Composable
internal fun ClipCornersDemo() {
    var crop by remember { mutableStateOf(value = false) }
    val viewState = rememberVektorViewState()
    DemoColumn(
        "Pinch to zoom on the spread: the notched and rounded corners stay smooth. Switch on Crop mode: photo 3 spills past its frame.",
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LabeledSwitch("Crop mode (no clipping)", crop) { crop = it }
            Button(onClick = { viewState.viewTransform = Affine.identity() }) { Text("Reset zoom") }
        }
        Vektor(
            svg = REFERENCE_SPREAD_SVG,
            modifier = Modifier.spreadFrame().panZoomGestures(viewState),
            viewState = viewState,
        ) {
            PhotoSlots(clippingOf = { photo ->
                if (photo.id == IRREGULAR_PHOTO_ID &&
                    crop
                ) {
                    SlotClipping.None
                } else {
                    SlotClipping.Template
                }
            }) { photo ->
                if (photo.id == IRREGULAR_PHOTO_ID) {
                    Box(
                        Modifier
                            .requiredSize(OVERSIZE_DP.dp)
                            .background(Brush.linearGradient(listOf(photo.color, Color.Red, Color.Blue))),
                    )
                } else {
                    PhotoFill(photo.color)
                }
            }
        }
    }
}

private fun gutterSvg(multiply: Boolean): String {
    if (multiply) {
        return REFERENCE_SPREAD_SVG
    }
    return REFERENCE_SPREAD_NORMAL_BLEND_SVG
}
