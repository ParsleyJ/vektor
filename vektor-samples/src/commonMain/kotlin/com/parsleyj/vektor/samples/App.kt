package com.parsleyj.vektor.samples

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.arcTo
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.ellipse
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.line
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.linearGradient
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.polygon
import com.parsleyj.vektor.build.polyline
import com.parsleyj.vektor.build.radialGradient
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.text
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.compose.SlotResolver
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.compose.slotResolver
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI

/**
 * The sample composable consumed by every demo app.
 *
 * Holds a multi-shape [SvgDocument] in `mutableStateOf` and drives the
 * centre `<circle>`'s radius from a Material slider. The constant sibling
 * `Text` element below the slider does *not* recompose during slider
 * drags — proof that the structural-sharing invariant from
 * [SvgDocument.set] is preserved end-to-end through the Compose adapter.
 *
 * A [ContentScaleSwitcher] above the canvas selects the [ContentScale]
 * passed to [Vektor]; the canvas itself is a wide, fixed-height frame
 * whose aspect ratio differs from the square 200x200 viewBox, so the
 * Fit / Crop / FillBounds / None fits are visibly distinct.
 *
 * The document exercises a broad slice of the rendering pipeline:
 *  - the basic shapes, plus a dashed-stroked `<line>` and a
 *    `currentColor` fill inherited from the root `<svg>`;
 *  - a rotated nested `<g>` whose children inherit the group's fill
 *    through the cascade, whose inner group's translate composes onto
 *    the outer CTM, and whose half-opacity group composites its
 *    overlapping children as one layer (no double-darkening);
 *  - a `<path>` heart whose lobes are elliptical arcs (arc-to-cubic at
 *    render time);
 *  - a `<clipPath>`-masked rect — an amber square visible only through a
 *    circular window;
 *  - one `<symbol>` star placed three times via `<use>` at different
 *    positions, sizes, and tilts;
 *  - gradient paints referenced from `<defs>` by id: a
 *    `<linearGradient>`-filled circle and a rect under a focal
 *    `<radialGradient>` (exact two-point conical on Skiko targets);
 *  - an `<image>` with an embedded base64 `data:` URI, decoded
 *    asynchronously inside [Vektor] by the default
 *    [com.parsleyj.vektor.core.DataUriAssetResolver];
 *  - `<text>`: a middle-anchored caption, a label whose `<tspan>`
 *    switches to italic crimson mid-text, and a tilted label inside a
 *    rotated `<g>` (text CTM composition);
 *  - a slot-dispatched control: an `id="slotButton"` `<rect>` replaced by
 *    a real Compose [Button] via [Vektor]'s `slotResolver`, sized and
 *    clipped to the rect's place — clicking it increments the counter
 *    below the canvas, so pointer input is shown flowing through the slot.
 */
@Composable
fun App() {
    MaterialTheme {
        Surface {
            val initial = remember { buildInitialDocument() }
            var doc by remember { mutableStateOf(initial.doc) }
            val circleId = initial.circleId
            var contentScale by remember { mutableStateOf<ContentScale>(ContentScale.Fit) }
            var slotClicks by remember { mutableStateOf(0) }
            // Replace the `id="slotButton"` <rect> with a Compose Button.
            // remembered (no keys) so the resolver and its content lambda
            // keep stable identity across recompositions — the SlotBox
            // stays skip-eligible during slider drags.
            val slotResolver: SlotResolver =
                remember {
                    slotResolver { node ->
                        if (node.id == SLOT_BUTTON_ID) {
                            { _ -> SlotDemoButton(onClick = { slotClicks++ }) }
                        } else {
                            null
                        }
                    }
                }

            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        // Keep content clear of the status bar, navigation bar,
                        // and display cutouts. The Surface stays full-bleed
                        // behind the bars; only the content is inset. No-op on
                        // platforms without system insets (desktop/web).
                        .safeDrawingPadding()
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ContentScaleSwitcher(
                    selected = contentScale,
                    onSelect = { contentScale = it },
                )
                // A wide, fixed-height frame whose aspect ratio differs
                // from the square 200x200 viewBox, so Fit / Crop /
                // FillBounds / None visibly diverge as the switcher
                // changes.
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline),
                    contentAlignment = Alignment.Center,
                ) {
                    Vektor(
                        document = doc,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = contentScale,
                        slotResolver = slotResolver,
                    )
                }
                // AC3 (issue #65): same document rendered via the Painter API —
                // `Image` consumes `rememberSvgPainter` exactly like any other
                // Compose Painter (no slot support; use `Vektor` for slots).
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        painter = rememberSvgPainter(doc, contentScale = contentScale),
                        contentDescription = "VeKTor sample via SvgPainter",
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                // Dash-reveal animation: a stroked path self-draws by
                // animating strokeDashOffset len → 0 each loop.
                DashRevealSample()
                Text(
                    text = "Animated dash reveal — strokeDashOffset",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    modifier = Modifier.fillMaxWidth(),
                    value = doc.get(circleId, SvgCircle.R),
                    onValueChange = { newR ->
                        doc = doc.set(circleId, SvgCircle.R, newR)
                    },
                    valueRange = MIN_R..MAX_R,
                )
                Text(
                    text = "constant",
                    style = MaterialTheme.typography.bodyMedium,
                )
                BasicText(text = "(sibling does not recompose during slider drag)")
                Text(
                    text = "Slot button clicks: $slotClicks",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/**
 * Minimal inline-SVG sample: render a static SVG string directly via
 * the [Vektor] string overload, with no [SvgDocument] management.
 * Demonstrates the zero-boilerplate path for static artwork.
 */
@Composable
fun InlineSvgSample() {
    MaterialTheme {
        Surface {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline),
                contentAlignment = Alignment.Center,
            ) {
                Vektor(
                    svg = INLINE_SVG_SAMPLE,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** A tiny inline SVG with a circle and a rect — used by [InlineSvgSample]. */
private const val INLINE_SVG_SAMPLE: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
        """<rect x="5" y="5" width="90" height="90" rx="8" fill="#4A90D9"/>""" +
        """<circle cx="50" cy="50" r="28" fill="#F5A623"/>""" +
        """</svg>"""

/**
 * The Compose [Button] that slot dispatch overlays onto the
 * `id="slotButton"` `<rect>`: the rect itself never paints — [Vektor]
 * replaces it with this real Material button, sized and clipped to the
 * rect's bounds, and forwards pointer input so [onClick] fires.
 */
@Composable
private fun SlotDemoButton(onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxSize()) {
        Text("Slot!")
    }
}

/**
 * A compact row of selectable labels that picks the [ContentScale]
 * applied to the demo canvas, so a viewer can watch the same document
 * fit a non-square frame four different ways.
 *
 * The options are reference-identity singletons on [ContentScale]
 * (`Fit`, `Crop`, `FillBounds`, `None`); the [selected] one is rendered
 * filled, the rest tonal.
 */
@Composable
private fun ContentScaleSwitcher(
    selected: ContentScale,
    onSelect: (ContentScale) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((label, scale) in CONTENT_SCALE_OPTIONS) {
            val isSelected = scale === selected
            val background =
                if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            val foreground =
                if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            Surface(
                color = background,
                shape = RoundedCornerShape(8.dp),
                modifier =
                    Modifier
                        .weight(1f)
                        .clickable { onSelect(scale) },
            ) {
                Text(
                    text = label,
                    color = foreground,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * The ContentScale options offered by [ContentScaleSwitcher], in display
 * order. Held as an ordered `(label, scale)` list rather than switched
 * over, because [ContentScale] is an open Compose interface (its members
 * are reference-identity singletons), not a Kotlin sealed type.
 */
private val CONTENT_SCALE_OPTIONS: List<Pair<String, ContentScale>> =
    listOf(
        "Fit" to ContentScale.Fit,
        "Crop" to ContentScale.Crop,
        "FillBounds" to ContentScale.FillBounds,
        "None" to ContentScale.None,
    )

/**
 * Initial-document fixture: every shape arranged in a
 * 200x200 viewBox around the slider-driven green circle —
 * sharp and rounded rects up top, an ellipse and a triangle mid-way,
 * a filled polyline zig-zag at the bottom, and a dashed stroked
 * `<line>` (its stroke is rendered). The top-left rect
 * inherits its fill from the root `<svg>` `color` via `currentColor`,
 * exercising the paint-inheritance cascade.
 */
private data class InitialDocument(
    val doc: SvgDocument,
    val circleId: NodeId,
)

private fun solid(
    r: Float,
    g: Float,
    b: Float,
): Style = Style(fill = Paint.Solid(Color.Resolved(r, g, b, 1f)))

/**
 * A stroke-only style: no fill, a solid stroke of [r], [g], [b] at
 * [width] user units, optionally dashed by [dash] (interval lengths).
 * Used for the `<line>`, which has no fillable area.
 */
private fun stroked(
    r: Float,
    g: Float,
    b: Float,
    width: Float,
    dash: ImmutableList<Float> = persistentListOf(),
): Style =
    Style(
        fill = Paint.None,
        stroke = Paint.Solid(Color.Resolved(r, g, b, 1f)),
        strokeWidth = width,
        strokeDashArray = dash,
    )

private fun buildInitialDocument(): InitialDocument {
    var circleNodeId: NodeId? = null
    val doc =
        Build.document {
            // The root <svg> sets `color` to a deep crimson; the top-left
            // rect below inherits it via `fill=currentColor`, showcasing the
            // paint-inheritance cascade.
            svg(
                viewBox = Rect(0f, 0f, VIEWBOX_SIZE, VIEWBOX_SIZE),
                style = Style(color = Color.Resolved(0.8f, 0.1f, 0.25f, 1f)),
            ) {
                title("VeKTor basic-shapes sample")
                // Inherits its fill from the <svg> `color` via currentColor.
                rect(
                    x = 10f,
                    y = 10f,
                    width = 50f,
                    height = 35f,
                    style = Style(fill = Paint.CurrentColor),
                )
                rect(
                    x = 140f,
                    y = 10f,
                    width = 50f,
                    height = 35f,
                    rx = 10f,
                    style = solid(0.2f, 0.45f, 0.85f),
                )
                ellipse(cx = 35f, cy = 100f, rx = 25f, ry = 14f, style = solid(0.95f, 0.7f, 0.1f))
                polygon(
                    points = persistentListOf(Point(140f, 115f), Point(165f, 75f), Point(190f, 115f)),
                    style = solid(0.55f, 0.25f, 0.7f),
                )
                polyline(
                    points =
                        persistentListOf(
                            Point(10f, 185f),
                            Point(35f, 160f),
                            Point(60f, 185f),
                            Point(85f, 160f),
                            Point(110f, 185f),
                        ),
                    style = solid(0.2f, 0.6f, 0.5f),
                )
                // A dashed stroked line; exercises the stroke path.
                line(
                    x1 = 120f,
                    y1 = 160f,
                    x2 = 190f,
                    y2 = 185f,
                    style = stroked(0.1f, 0.1f, 0.1f, width = 3f, dash = persistentListOf(6f, 4f)),
                )
                // Nested groups: the outer <g> rotates its subtree
                // 45° and pushes it 20 units along the rotated X axis — the
                // issue's canonical `rotate(45) translate(20, 0)`. The unset
                // child fills inherit the group's indigo through the cascade,
                // and the half-opacity GROUP composites its overlapping
                // children as one layer: the circle/circle/rect overlaps do
                // not double-darken.
                g(
                    transform = Affine.rotate(DEMO_GROUP_ANGLE) * Affine.translate(20f, 0f),
                    style =
                        Style(
                            fill = Paint.Solid(Color.Resolved(0.25f, 0.3f, 0.8f, 1f)),
                            opacity = 0.5f,
                        ),
                ) {
                    circle(cx = 60f, cy = 0f, r = 14f)
                    circle(cx = 78f, cy = 0f, r = 14f)
                    // Inner group: its translate composes onto the outer CTM.
                    g(transform = Affine.translate(0f, 22f)) {
                        rect(x = 50f, y = -8f, width = 40f, height = 16f)
                    }
                }
                circleNodeId =
                    circle(
                        cx = VIEWBOX_SIZE / 2f,
                        cy = VIEWBOX_SIZE / 2f,
                        r = INITIAL_R,
                        style = solid(0.2f, 0.7f, 0.3f),
                    ).nodeId
                // A <rect> the slotResolver REPLACES with a Compose Button
                // (issues 14/15): the rect never paints — Vektor overlays a
                // real Material button sized and clipped to these bounds, and
                // pointer input flows through to it. Placed here only to
                // reserve the slot's geometry.
                rect(
                    x = 55f,
                    y = 64f,
                    width = 90f,
                    height = 26f,
                    style = solid(0.5f, 0.5f, 0.5f),
                    id = SLOT_BUTTON_ID,
                )
                // A rect masked to a circular window: the
                // clipPath is definitional (renders nothing itself); the
                // amber rect under clip-path renders only inside the disc.
                clipPath(id = "portholeClip") {
                    circle(cx = 168f, cy = 168f, r = 22f)
                }
                rect(
                    x = 140f,
                    y = 140f,
                    width = 56f,
                    height = 56f,
                    style = solid(0.95f, 0.6f, 0.05f).copy(clipPath = ClipPathValue.Ref("portholeClip")),
                )
                // A <path> heart via the context-parameter command DSL:
                // two semicircular arc lobes, straight edges to
                // the tip. Drawn last so it rides above the slider circle.
                path(style = solid(0.9f, 0.2f, 0.4f)) {
                    moveTo(120f, 134f)
                    arcTo(rx = 7f, ry = 7f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 134f, y = 134f)
                    arcTo(rx = 7f, ry = 7f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 148f, y = 134f)
                    lineTo(134f, 152f)
                    close()
                }
                // One star definition, three placements: the
                // <symbol> renders nothing by itself; each <use> inlines a
                // fitted, restyled clone at its own position/transform.
                defs {
                    symbol(id = "star", viewBox = Rect(0f, 0f, 10f, 10f)) {
                        path {
                            moveTo(5f, 0.5f)
                            lineTo(6.2f, 3.6f)
                            lineTo(9.5f, 3.8f)
                            lineTo(6.9f, 5.9f)
                            lineTo(7.8f, 9.1f)
                            lineTo(5f, 7.3f)
                            lineTo(2.2f, 9.1f)
                            lineTo(3.1f, 5.9f)
                            lineTo(0.5f, 3.8f)
                            lineTo(3.8f, 3.6f)
                            close()
                        }
                    }
                    // Gradient paint servers: referenced from
                    // the shapes below via fill = Paint.Ref(id). Both use
                    // the default objectBoundingBox units, so the geometry
                    // adapts to whatever shape references them.
                    linearGradient(id = "demoLinear") {
                        stop(0f, Color.Resolved(0.1f, 0.7f, 0.7f, 1f))
                        stop(1f, Color.Resolved(0.25f, 0.2f, 0.75f, 1f))
                    }
                    radialGradient(
                        id = "demoRadial",
                        fx = Length(0.35f, LengthUnit.USER),
                        fy = Length(0.35f, LengthUnit.USER),
                    ) {
                        stop(0f, Color.Resolved(1f, 0.95f, 0.75f, 1f))
                        stop(1f, Color.Resolved(0.85f, 0.35f, 0.05f, 1f))
                    }
                }
                // A linear-gradient circle and a focal-radial rect (the
                // off-center hotspot is the fx/fy focal point — rendered
                // as an exact two-point conical on Skiko targets).
                circle(
                    cx = 81f,
                    cy = 27f,
                    r = 16f,
                    style = Style(fill = Paint.Ref("demoLinear")),
                )
                rect(
                    x = 102f,
                    y = 11f,
                    width = 32f,
                    height = 32f,
                    rx = 5f,
                    style = Style(fill = Paint.Ref("demoRadial")),
                )
                // An embedded raster: an 8x8 PNG data: URI
                // scaled up — visibly pixelated, proving raster content
                // rides inside the vector scene.
                image(
                    href = DEMO_IMAGE_DATA_URI,
                    x = 8f,
                    y = 50f,
                    width = 16f,
                    height = 16f,
                )
                // Text: a middle-anchored caption at the bottom,
                // a mid-text tspan style change, and a tilted label whose
                // <g> transform composes onto the glyph CTM.
                text(
                    x = 100f,
                    y = 198f,
                    style = Style(fontSize = 11f, textAnchor = TextAnchor.MIDDLE),
                ) {
                    +"Hello "
                    tspan(style = Style(fontStyle = FontStyle.ITALIC, fill = Paint.CurrentColor)) {
                        +"VeKTor"
                    }
                }
                g(transform = Affine.rotate(-DEMO_STAR_ANGLE, cx = 12f, cy = 122f)) {
                    text(x = 10f, y = 124f, style = Style(fontSize = 8f)) { +"tilted" }
                }
                use(href = "#star", x = 8f, y = 130f, width = 16f, height = 16f, style = solid(0.95f, 0.75f, 0.1f))
                use(href = "#star", x = 28f, y = 138f, width = 11f, height = 11f, style = solid(0.85f, 0.45f, 0.1f))
                use(
                    href = "#star",
                    x = 44f,
                    y = 130f,
                    width = 16f,
                    height = 16f,
                    style = solid(0.6f, 0.2f, 0.7f),
                    transform = Affine.rotate(DEMO_STAR_ANGLE, cx = 52f, cy = 138f),
                )
            }
        }
    return InitialDocument(
        doc = doc,
        circleId = requireNotNull(circleNodeId) { "DSL block did not register a circle" },
    )
}

private const val VIEWBOX_SIZE: Float = 200f

/** The `<rect>` id the demo's slotResolver matches and replaces with a Button. */
private const val SLOT_BUTTON_ID: String = "slotButton"

/** 45° in radians — the demo group's rotation (`rotate(45) translate(20, 0)`). */
private val DEMO_GROUP_ANGLE: Float = (PI / 4).toFloat()

/** ~20° in radians — the third demo star's tilt around its own center. */
private val DEMO_STAR_ANGLE: Float = (PI / 9).toFloat()

/** An 8×8 PNG (top half red, bottom half blue) as a `data:` URI. */
private const val DEMO_IMAGE_DATA_URI: String =
    "data:image/png;base64," +
        "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="
private const val MIN_R: Float = 5f
private const val MAX_R: Float = 95f
private const val INITIAL_R: Float = 40f
