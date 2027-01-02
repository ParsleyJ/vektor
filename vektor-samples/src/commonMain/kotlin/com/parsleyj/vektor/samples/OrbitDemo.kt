package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf

private const val ORBIT_SUN_RADIUS: Float = 16f
private const val ORBIT_EARTH_ORBIT_RADIUS: Float = 60f
private const val ORBIT_EARTH_RADIUS: Float = 7f
private const val ORBIT_MOON_ORBIT_RADIUS: Float = 16f
private const val ORBIT_MOON_RADIUS: Float = 3f
private const val ORBIT_MARS_ORBIT_RADIUS: Float = 88f
private const val ORBIT_MARS_RADIUS: Float = 5f
private const val ORBIT_EARTH_PERIOD_SECONDS: Float = 6f
private const val ORBIT_MOON_PERIOD_SECONDS: Float = 1.5f
private const val ORBIT_MARS_PERIOD_SECONDS: Float = 14f
private const val ORBIT_SPEED_MIN: Float = 0.25f
private const val ORBIT_SPEED_MAX: Float = 4f
private const val ORBIT_SPEED_DEFAULT: Float = 1f
private const val ORBIT_SUN_CSS = "#ffcc33"
private const val ORBIT_EARTH_CSS = "#3a86ff"
private const val ORBIT_MOON_CSS = "#cfd8dc"
private const val ORBIT_MARS_CSS = "#e4572e"
private const val ORBIT_RING_CSS = "#888899"
private const val SPEED_LABEL = "Speed"

private val ORBIT_CENTRE: Point = Point(x = ANIMATED_CANVAS_CENTRE, y = ANIMATED_CANVAS_CENTRE)

/**
 * **Orbit & hierarchy** demo: an earth group orbits the sun and carries its
 * own moon group; a mars group orbits separately. Each body is positioned only
 * by its parent group's rotation, so moving the earth group moves its moon too.
 * A slider scales simulated time.
 */
@Composable
internal fun OrbitHierarchyDemo() {
    var scene by remember { mutableStateOf(value = buildOrbitScene()) }
    var phase by remember { mutableFloatStateOf(value = 0f) }
    var playing by remember { mutableStateOf(value = true) }
    var speed by remember { mutableFloatStateOf(value = ORBIT_SPEED_DEFAULT) }
    PlaybackFrames(playing = playing) { delta ->
        phase = advancePhase(phase = phase, deltaSeconds = delta, speed = speed)
        scene = applyOrbitFrame(scene = scene, phase = phase)
    }
    Column(verticalArrangement = Arrangement.spacedBy(space = ANIMATED_CONTROL_GAP_DP.dp)) {
        AnimatedCanvas(doc = scene.doc)
        SvgSourceBox(document = scene.doc)
        PlayPauseButton(playing = playing) { playing = !playing }
        Text(text = SPEED_LABEL)
        Slider(
            value = speed,
            onValueChange = { speed = it },
            valueRange = ORBIT_SPEED_MIN..ORBIT_SPEED_MAX,
        )
    }
}

/** Orbit scene: the document plus the ids of the three transformed groups. */
private class OrbitScene(
    val doc: SvgDocument,
    val earthGroupId: NodeId,
    val moonGroupId: NodeId,
    val marsGroupId: NodeId,
)

private fun buildOrbitScene(): OrbitScene {
    val ringStyle =
        Style(stroke = Paint.Solid(color = color(css = ORBIT_RING_CSS)), strokeWidth = 1f, fill = Paint.None)
    val earthPosition = orbitPoint(centre = ORBIT_CENTRE, radius = ORBIT_EARTH_ORBIT_RADIUS, angle = 0f)
    val moonPosition = orbitPoint(centre = earthPosition, radius = ORBIT_MOON_ORBIT_RADIUS, angle = 0f)
    val marsPosition = orbitPoint(centre = ORBIT_CENTRE, radius = ORBIT_MARS_ORBIT_RADIUS, angle = 0f)

    val sun =
        Build.circle(
            cx = ORBIT_CENTRE.x,
            cy = ORBIT_CENTRE.y,
            r = ORBIT_SUN_RADIUS,
            style = Style(fill = Paint.Solid(color = color(css = ORBIT_SUN_CSS))),
        )
    val earthOrbit =
        Build.circle(cx = ORBIT_CENTRE.x, cy = ORBIT_CENTRE.y, r = ORBIT_EARTH_ORBIT_RADIUS, style = ringStyle)
    val marsOrbit =
        Build.circle(cx = ORBIT_CENTRE.x, cy = ORBIT_CENTRE.y, r = ORBIT_MARS_ORBIT_RADIUS, style = ringStyle)
    val moonOrbit =
        Build.circle(cx = earthPosition.x, cy = earthPosition.y, r = ORBIT_MOON_ORBIT_RADIUS, style = ringStyle)
    val earthBody =
        Build.circle(
            cx = earthPosition.x,
            cy = earthPosition.y,
            r = ORBIT_EARTH_RADIUS,
            style = Style(fill = Paint.Solid(color = color(css = ORBIT_EARTH_CSS))),
        )
    val moonBody =
        Build.circle(
            cx = moonPosition.x,
            cy = moonPosition.y,
            r = ORBIT_MOON_RADIUS,
            style = Style(fill = Paint.Solid(color = color(css = ORBIT_MOON_CSS))),
        )
    val marsBody =
        Build.circle(
            cx = marsPosition.x,
            cy = marsPosition.y,
            r = ORBIT_MARS_RADIUS,
            style = Style(fill = Paint.Solid(color = color(css = ORBIT_MARS_CSS))),
        )
    val moonGroup = Build.g(children = persistentListOf<SvgNode>(moonBody))
    val earthGroup =
        Build.g(children = persistentListOf<SvgNode>(moonOrbit, earthBody, moonGroup))
    val marsGroup = Build.g(children = persistentListOf<SvgNode>(marsBody))
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = ANIMATED_CANVAS_SIZE, height = ANIMATED_CANVAS_SIZE),
            children = persistentListOf<SvgNode>(earthOrbit, marsOrbit, sun, earthGroup, marsGroup),
        )
    return applyOrbitFrame(
        scene =
            OrbitScene(
                doc = Build.document(root = root),
                earthGroupId = earthGroup.nodeId,
                moonGroupId = moonGroup.nodeId,
                marsGroupId = marsGroup.nodeId,
            ),
        phase = 0f,
    )
}

private fun applyOrbitFrame(
    scene: OrbitScene,
    phase: Float,
): OrbitScene {
    val earthPosition = orbitPoint(centre = ORBIT_CENTRE, radius = ORBIT_EARTH_ORBIT_RADIUS, angle = 0f)
    val doc =
        scene.doc
            .set(
                id = scene.earthGroupId,
                attr = Attributes.Transform,
                value =
                    Affine.rotate(
                        radians = orbitAngleRadians(phase = phase, periodSeconds = ORBIT_EARTH_PERIOD_SECONDS),
                        cx = ORBIT_CENTRE.x,
                        cy = ORBIT_CENTRE.y,
                    ),
            ).set(
                id = scene.moonGroupId,
                attr = Attributes.Transform,
                value =
                    Affine.rotate(
                        radians = orbitAngleRadians(phase = phase, periodSeconds = ORBIT_MOON_PERIOD_SECONDS),
                        cx = earthPosition.x,
                        cy = earthPosition.y,
                    ),
            ).set(
                id = scene.marsGroupId,
                attr = Attributes.Transform,
                value =
                    Affine.rotate(
                        radians = orbitAngleRadians(phase = phase, periodSeconds = ORBIT_MARS_PERIOD_SECONDS),
                        cx = ORBIT_CENTRE.x,
                        cy = ORBIT_CENTRE.y,
                    ),
            )
    return OrbitScene(
        doc = doc,
        earthGroupId = scene.earthGroupId,
        moonGroupId = scene.moonGroupId,
        marsGroupId = scene.marsGroupId,
    )
}
