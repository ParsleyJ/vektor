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
import com.parsleyj.vektor.core.geometry.Rect
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

private const val BLEND_MULTIPLY: String = "multiply"
private const val BLEND_NORMAL: String = "normal"

/** The spread with the gutter gradient painted normally instead of multiplied. */
internal val REFERENCE_SPREAD_NORMAL_BLEND_SVG: String = REFERENCE_SPREAD_SVG.replace(BLEND_MULTIPLY, BLEND_NORMAL)

/** Aspect ratio (width over height) of the spread's 200 by 100 viewBox. */
internal const val SPREAD_ASPECT_RATIO: Float = 2f

/** Template id of the decor group, the paper element and the overlay group of [REFERENCE_SPREAD_SVG]. */
internal const val DECOR_GROUP_ID: String = "decor"
internal const val PAPER_ID: String = "bg"
internal const val OVERLAY_GROUP_ID: String = "overlay"
internal const val PLACEHOLDER_ID: String = "placeholder"

/** One photo frame of the spread: its template element id, its box in template units and its fill. */
internal data class SpreadPhoto(
    val id: String,
    val box: Rect,
    val color: Color,
) {
    /** The element's own geometry moved by ([dx], [dy]) template units. */
    internal fun geometryAt(
        dx: Float,
        dy: Float,
    ): SlotGeometry = SlotGeometry(Rect(box.x + dx, box.y + dy, box.width, box.height))
}

/** The six photos of [REFERENCE_SPREAD_SVG]; the colours repeat the template fills. */
internal val SPREAD_PHOTOS: ImmutableList<SpreadPhoto> =
    persistentListOf(
        SpreadPhoto("photo1", Rect(8f, 8f, 40f, 36f), Color(0xFF6C9AC4)),
        SpreadPhoto("photo2", Rect(52f, 8f, 30f, 36f), Color(0xFF8FBF8F)),
        SpreadPhoto("photo3", Rect(84f, 20f, 32f, 40f), Color(0xFFE0A458)),
        SpreadPhoto("photo4", Rect(8f, 52f, 40f, 40f), Color(0xFFC47A8A)),
        SpreadPhoto("photo5", Rect(120f, 8f, 34f, 36f), Color(0xFF9A8CC4)),
        SpreadPhoto("photo6", Rect(158f, 8f, 34f, 40f), Color(0xFF5FB3B3)),
    )

/** Slot content standing in for a photo: a flat [color] fill, with [label] centred when given. */
@Composable
internal fun PhotoFill(
    color: Color,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    Box(modifier.fillMaxSize().background(color), contentAlignment = Alignment.Center) {
        if (label != null) {
            Text(label, color = Color.White)
        }
    }
}
