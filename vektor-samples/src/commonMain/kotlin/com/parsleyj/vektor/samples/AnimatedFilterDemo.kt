package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.FilterUnits
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

internal const val BOB_AMPLITUDE: Float = 40f
private const val BOB_RADIUS: Float = 18f
private const val BOB_CENTRE_Y: Float = 150f
private const val BOB_PERIOD_SECONDS: Float = 1.8f
private const val BOB_CSS = "#2ec4b6"
private const val FILTER_ID = "bobShadow"
private const val SHADOW_BASE_OFFSET: Float = 4f
private const val SHADOW_OFFSET_PER_HEIGHT: Float = 0.25f
private const val SHADOW_BASE_BLUR: Float = 1f
private const val SHADOW_BLUR_PER_HEIGHT: Float = 0.2f
private const val SHADOW_OPACITY: Float = 0.45f

/**
 * **Animated filter** demo: a drop-shadowed circle bobs up and down while its
 * shadow's `dy` and blur follow its height. The filter's primitives are mutated
 * in place, so the effect must re-render from the live document rather than a
 * cached result.
 */
@Composable
internal fun AnimatedFilterDemo() {
    var scene by remember { mutableStateOf(value = buildFilterScene()) }
    var phase by remember { mutableFloatStateOf(value = 0f) }
    var playing by remember { mutableStateOf(value = true) }
    PlaybackFrames(playing = playing) { delta ->
        phase += delta
        scene = applyFilterFrame(scene = scene, phase = phase)
    }
    Column(verticalArrangement = Arrangement.spacedBy(space = ANIMATED_CONTROL_GAP_DP.dp)) {
        AnimatedCanvas(doc = scene.doc)
        SvgSourceBox(document = scene.doc)
        PlayPauseButton(playing = playing) { playing = !playing }
    }
}

/** Bob height in `[0, BOB_AMPLITUDE]` after [phase] seconds. */
internal fun bobHeight(phase: Float): Float =
    BOB_AMPLITUDE *
        easeInOutSine(progress = triangleWave(progress = periodicProgress(phase = phase, period = BOB_PERIOD_SECONDS)))

/** Shadow geometry for the drop shadow: vertical offset and blur sigma. */
internal data class ShadowParams(
    val offsetY: Float,
    val blur: Float,
)

/**
 * The drop shadow for a shape lifted [height] units off the ground: higher
 * means a larger offset and a softer (wider) blur.
 */
internal fun shadowForHeight(height: Float): ShadowParams =
    ShadowParams(
        offsetY = SHADOW_BASE_OFFSET + height * SHADOW_OFFSET_PER_HEIGHT,
        blur = SHADOW_BASE_BLUR + height * SHADOW_BLUR_PER_HEIGHT,
    )

/** Filter scene: the document plus the ids of the bobbing shape and its filter. */
private class FilterScene(
    val doc: SvgDocument,
    val bobId: NodeId,
    val filterId: NodeId,
)

private fun buildFilterScene(): FilterScene {
    val bob =
        Build.circle(
            cx = ANIMATED_CANVAS_CENTRE,
            cy = BOB_CENTRE_Y,
            r = BOB_RADIUS,
            style =
                Style(
                    fill = Paint.Solid(color = color(css = BOB_CSS)),
                    filter = FilterValue.Ref(id = FILTER_ID),
                ),
        )
    val filter =
        Build.filter(
            id = FILTER_ID,
            primitives = shadowPrimitives(shadow = shadowForHeight(height = 0f)),
            filterUnits = FilterUnits.USER_SPACE_ON_USE,
            x = Length(value = 0f, unit = LengthUnit.USER),
            y = Length(value = 0f, unit = LengthUnit.USER),
            width = Length(value = ANIMATED_CANVAS_SIZE, unit = LengthUnit.USER),
            height = Length(value = ANIMATED_CANVAS_SIZE, unit = LengthUnit.USER),
        )
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = ANIMATED_CANVAS_SIZE, height = ANIMATED_CANVAS_SIZE),
            children = persistentListOf<SvgNode>(Build.defs(children = persistentListOf<SvgNode>(filter)), bob),
        )
    return FilterScene(doc = Build.document(root = root), bobId = bob.nodeId, filterId = filter.nodeId)
}

private fun applyFilterFrame(
    scene: FilterScene,
    phase: Float,
): FilterScene {
    val height = bobHeight(phase = phase)
    val doc =
        scene.doc
            .set(id = scene.bobId, attr = Attributes.Transform, value = Affine.translate(tx = 0f, ty = -height))
            .set(
                id = scene.filterId,
                attr = SvgFilter.Primitives,
                value = shadowPrimitives(shadow = shadowForHeight(height = height)),
            )
    return FilterScene(doc = doc, bobId = scene.bobId, filterId = scene.filterId)
}

private fun shadowPrimitives(shadow: ShadowParams): ImmutableList<FilterPrimitive> =
    persistentListOf(
        FilterPrimitive.DropShadow(
            dx = 0f,
            dy = shadow.offsetY,
            stdDeviation = shadow.blur,
            floodColor = Color.Resolved(r = 0f, g = 0f, b = 0f, a = OPAQUE_ALPHA),
            floodOpacity = SHADOW_OPACITY,
        ),
    )
