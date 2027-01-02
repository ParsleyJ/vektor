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
import com.parsleyj.vektor.document.geometry.Affine

private const val OVERSIZE_DP: Int = 400
private const val IRREGULAR_TILE_ID: String = "tile3"

/** Slots over the board: the template's slate rings are drawn above the tile slots, and taps still reach the tiles. */
@Composable
internal fun RingOverTileDemo() {
    var taps by remember { mutableIntStateOf(value = 0) }
    DemoColumn(
        caption = "Tap a tile, also on its slate ring: the ring is drawn over the tile, and the 'tile taps' count goes up.",
    ) {
        Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.boardFrame()) {
            TileSlots { tile ->
                TileFill(color = tile.color, modifier = Modifier.clickable { taps++ }, label = tile.id)
            }
        }
        Text(text = "tile taps: $taps")
    }
}

/** The band gradient is multiplied over the template, so it shades the tiles across the board. */
@Composable
internal fun MultiplyShadingDemo() {
    var multiply by remember { mutableStateOf(value = true) }
    DemoColumn(caption = "Flip the switch: the shadow over the tiles beneath the band, appears and disappears.") {
        LabeledSwitch(label = "Multiply the band shade", checked = multiply) { multiply = it }
        Vektor(
            svg = shadingSvg(multiply = multiply),
            modifier = Modifier.boardFrame(),
        ) {
            TileSlots { tile -> TileFill(color = tile.color) }
        }
    }
}

/** Tiles 3 and 5 have irregular clip corners; tile 3's content is oversized and shows past them when unclipped. */
@Composable
internal fun ClipCornersDemo() {
    var crop by remember { mutableStateOf(value = false) }
    val viewState = rememberVektorViewState()
    DemoColumn(
        caption = "Pinch to zoom on the board: the notched and rounded corners stay smooth. Switch on Crop mode: tile 3 spills past its frame.",
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LabeledSwitch(label = "Crop mode (no clipping)", checked = crop) { crop = it }
            Button(onClick = { viewState.viewTransform = Affine.identity() }) { Text(text = "Reset zoom") }
        }
        Vektor(
            svg = REFERENCE_BOARD_SVG,
            modifier = Modifier.boardFrame().panZoomGestures(viewState = viewState),
            viewState = viewState,
        ) {
            TileSlots(clippingOf = { tile ->
                if (tile.id == IRREGULAR_TILE_ID &&
                    crop
                ) {
                    SlotClipping.None
                } else {
                    SlotClipping.Template
                }
            }) { tile ->
                if (tile.id == IRREGULAR_TILE_ID) {
                    Box(
                        modifier =
                            Modifier
                                .requiredSize(size = OVERSIZE_DP.dp)
                                .background(
                                    brush = Brush.linearGradient(colors = listOf(tile.color, Color.Red, Color.Blue)),
                                ),
                    )
                } else {
                    TileFill(color = tile.color)
                }
            }
        }
    }
}

private fun shadingSvg(multiply: Boolean): String {
    if (multiply) {
        return REFERENCE_BOARD_SVG
    }
    return REFERENCE_BOARD_NORMAL_BLEND_SVG
}
