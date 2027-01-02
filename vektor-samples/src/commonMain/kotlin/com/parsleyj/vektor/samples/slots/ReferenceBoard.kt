package com.parsleyj.vektor.samples.slots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.document.geometry.Rect
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

private const val BLEND_MULTIPLY: String = "multiply"
private const val BLEND_NORMAL: String = "normal"

/** The board with the band gradient painted normally instead of multiplied. */
internal val REFERENCE_BOARD_NORMAL_BLEND_SVG: String =
    REFERENCE_BOARD_SVG.replace(
        oldValue = BLEND_MULTIPLY,
        newValue = BLEND_NORMAL,
    )

/** Aspect ratio (width over height) of the board's 200 by 100 viewBox. */
internal const val BOARD_ASPECT_RATIO: Float = 2f

/** Template id of the decor group, the background element and the overlay group of [REFERENCE_BOARD_SVG]. */
internal const val DECOR_GROUP_ID: String = "decor"
internal const val BACKGROUND_ID: String = "bg"
internal const val OVERLAY_GROUP_ID: String = "overlay"
internal const val PLACEHOLDER_ID: String = "placeholder"

/** One tile frame of the board: its template element id, its box in template units and its fill. */
internal data class BoardTile(
    val id: String,
    val box: Rect,
    val color: Color,
) {
    /** The element's own geometry moved by ([dx], [dy]) template units. */
    internal fun geometryAt(
        dx: Float,
        dy: Float,
    ): SlotGeometry = SlotGeometry(box = Rect(x = box.x + dx, y = box.y + dy, width = box.width, height = box.height))
}

/** The six tiles of [REFERENCE_BOARD_SVG]; the colours repeat the template fills. */
internal val BOARD_TILES: ImmutableList<BoardTile> =
    persistentListOf(
        BoardTile(
            id = "tile1",
            box = Rect(x = 8f, y = 8f, width = 40f, height = 36f),
            color = Color(color = 0xFF6C9AC4),
        ),
        BoardTile(
            id = "tile2",
            box = Rect(x = 52f, y = 8f, width = 30f, height = 36f),
            color = Color(color = 0xFF8FBF8F),
        ),
        BoardTile(
            id = "tile3",
            box = Rect(x = 84f, y = 20f, width = 32f, height = 40f),
            color = Color(color = 0xFFE0A458),
        ),
        BoardTile(
            id = "tile4",
            box = Rect(x = 8f, y = 52f, width = 40f, height = 40f),
            color = Color(color = 0xFFC47A8A),
        ),
        BoardTile(
            id = "tile5",
            box = Rect(x = 120f, y = 8f, width = 34f, height = 36f),
            color = Color(color = 0xFF9A8CC4),
        ),
        BoardTile(
            id = "tile6",
            box = Rect(x = 158f, y = 8f, width = 34f, height = 40f),
            color = Color(color = 0xFF5FB3B3),
        ),
    )

/** Slot content standing in for a tile: a flat [color] fill, with [label] centred when given. */
@Composable
internal fun TileFill(
    color: Color,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    Box(modifier = modifier.fillMaxSize().background(color = color), contentAlignment = Alignment.Center) {
        if (label != null) {
            Text(text = label, color = Color.White)
        }
    }
}
