package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.Build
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
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TextAnchor
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.PI
import com.parsleyj.vektor.build.document

/**
 * Initial-document fixture: every shape arranged in a 200x200 viewBox around
 * the slider-driven green circle — sharp and rounded rects up top, an
 * ellipse and a triangle mid-way, a filled polyline zig-zag at the bottom,
 * and a dashed stroked `<line>` (its stroke is rendered). The top-left rect
 * inherits its fill from the root `<svg>` `color` via `currentColor`,
 * exercising the paint-inheritance cascade.
 */
internal data class InitialDocument(
    val doc: SvgDocument,
    val circleId: NodeId,
)

/** A fill-only style: a solid fill of [r], [g], [b] at full opacity. */
private fun solid(
    r: Float,
    g: Float,
    b: Float,
): Style = Style(fill = Paint.Solid(color = Color.Resolved(r = r, g = g, b = b, a = 1f)))

/**
 * A stroke-only style: no fill, a solid stroke of [r], [g], [b] at [width]
 * user units, optionally dashed by [dash] (interval lengths). Used for the
 * `<line>`, which has no fillable area.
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
        stroke = Paint.Solid(color = Color.Resolved(r = r, g = g, b = b, a = 1f)),
        strokeWidth = width,
        strokeDashArray = dash,
    )

/**
 * Builds the [InitialDocument] fixture shared by the interactive demos (see
 * [InitialDocument] for the scene layout), returning the document together
 * with the [NodeId] of the slider-driven centre circle.
 */
internal fun buildInitialDocument(): InitialDocument {
    var circleNodeId: NodeId? = null
    val doc =
        Build.document {
            // The root <svg> sets `color` to a deep crimson; the top-left
            // rect below inherits it via `fill=currentColor`, showcasing the
            // paint-inheritance cascade.
            svg(
                viewBox = Rect(x = 0f, y = 0f, width = VIEWBOX_SIZE, height = VIEWBOX_SIZE),
                style = Style(color = Color.Resolved(r = 0.8f, g = 0.1f, b = 0.25f, a = 1f)),
            ) {
                title(text = "VeKTor basic-shapes sample")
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
                    style = solid(r = 0.2f, g = 0.45f, b = 0.85f),
                )
                ellipse(cx = 35f, cy = 100f, rx = 25f, ry = 14f, style = solid(r = 0.95f, g = 0.7f, b = 0.1f))
                polygon(
                    points =
                        persistentListOf(
                            Point(x = 140f, y = 115f),
                            Point(x = 165f, y = 75f),
                            Point(x = 190f, y = 115f),
                        ),
                    style = solid(r = 0.55f, g = 0.25f, b = 0.7f),
                )
                polyline(
                    points =
                        persistentListOf(
                            Point(x = 10f, y = 185f),
                            Point(x = 35f, y = 160f),
                            Point(x = 60f, y = 185f),
                            Point(x = 85f, y = 160f),
                            Point(x = 110f, y = 185f),
                        ),
                    style = solid(r = 0.2f, g = 0.6f, b = 0.5f),
                )
                // A dashed stroked line; exercises the stroke path.
                line(
                    x1 = 120f,
                    y1 = 160f,
                    x2 = 190f,
                    y2 = 185f,
                    style = stroked(r = 0.1f, g = 0.1f, b = 0.1f, width = 3f, dash = persistentListOf(6f, 4f)),
                )
                // Nested groups: the outer <g> rotates its subtree
                // 45° and pushes it 20 units along the rotated X axis — the
                // issue's canonical `rotate(45) translate(20, 0)`. The unset
                // child fills inherit the group's indigo through the cascade,
                // and the half-opacity GROUP composites its overlapping
                // children as one layer: the circle/circle/rect overlaps do
                // not double-darken.
                g(
                    transform = Affine.rotate(radians = DEMO_GROUP_ANGLE) * Affine.translate(tx = 20f, ty = 0f),
                    style =
                        Style(
                            fill = Paint.Solid(color = Color.Resolved(r = 0.25f, g = 0.3f, b = 0.8f, a = 1f)),
                            opacity = 0.5f,
                        ),
                ) {
                    circle(cx = 60f, cy = 0f, r = 14f)
                    circle(cx = 78f, cy = 0f, r = 14f)
                    // Inner group: its translate composes onto the outer CTM.
                    g(transform = Affine.translate(tx = 0f, ty = 22f)) {
                        rect(x = 50f, y = -8f, width = 40f, height = 16f)
                    }
                }
                circleNodeId =
                    circle(
                        cx = VIEWBOX_SIZE / 2f,
                        cy = VIEWBOX_SIZE / 2f,
                        r = INITIAL_R,
                        style = solid(r = 0.2f, g = 0.7f, b = 0.3f),
                    ).nodeId
                // A <rect> a Vektor Slot replaces with a Compose Button: the
                // rect never paints; the button paints at its place in the
                // template, sized and clipped to these bounds, and pointer
                // input flows through to it. Placed here only to reserve the
                // slot's geometry.
                rect(
                    x = 55f,
                    y = 64f,
                    width = 90f,
                    height = 26f,
                    style = solid(r = 0.5f, g = 0.5f, b = 0.5f),
                    id = SLOT_BUTTON_ID,
                )
                // A rect masked to a circular window: the
                // clipPath is definitional (renders nothing itself); the
                // amber rect under clip-path renders only inside the disc.
                clipPath(id = PORTHOLE_CLIP_ID) {
                    circle(cx = 168f, cy = 168f, r = 22f)
                }
                rect(
                    x = 140f,
                    y = 140f,
                    width = 56f,
                    height = 56f,
                    style =
                        solid(
                            r = 0.95f,
                            g = 0.6f,
                            b = 0.05f,
                        ).copy(clipPath = ClipPathValue.Ref(id = PORTHOLE_CLIP_ID)),
                )
                // A <path> heart via the context-parameter command DSL:
                // two semicircular arc lobes, straight edges to
                // the tip. Drawn last so it rides above the slider circle.
                path(style = solid(r = 0.9f, g = 0.2f, b = 0.4f)) {
                    moveTo(x = 120f, y = 134f)
                    arcTo(rx = 7f, ry = 7f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 134f, y = 134f)
                    arcTo(rx = 7f, ry = 7f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 148f, y = 134f)
                    lineTo(x = 134f, y = 152f)
                    close()
                }
                // One star definition, three placements: the
                // <symbol> renders nothing by itself; each <use> inlines a
                // fitted, restyled clone at its own position/transform.
                defs {
                    symbol(id = STAR_SYMBOL_ID, viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                        path {
                            moveTo(x = 5f, y = 0.5f)
                            lineTo(x = 6.2f, y = 3.6f)
                            lineTo(x = 9.5f, y = 3.8f)
                            lineTo(x = 6.9f, y = 5.9f)
                            lineTo(x = 7.8f, y = 9.1f)
                            lineTo(x = 5f, y = 7.3f)
                            lineTo(x = 2.2f, y = 9.1f)
                            lineTo(x = 3.1f, y = 5.9f)
                            lineTo(x = 0.5f, y = 3.8f)
                            lineTo(x = 3.8f, y = 3.6f)
                            close()
                        }
                    }
                    // Gradient paint servers: referenced from
                    // the shapes below via fill = Paint.Ref(id). Both use
                    // the default objectBoundingBox units, so the geometry
                    // adapts to whatever shape references them.
                    linearGradient(id = LINEAR_GRADIENT_ID) {
                        stop(offset = 0f, color = Color.Resolved(r = 0.1f, g = 0.7f, b = 0.7f, a = 1f))
                        stop(offset = 1f, color = Color.Resolved(r = 0.25f, g = 0.2f, b = 0.75f, a = 1f))
                    }
                    radialGradient(
                        id = RADIAL_GRADIENT_ID,
                        fx = Length(value = 0.35f, unit = LengthUnit.USER),
                        fy = Length(value = 0.35f, unit = LengthUnit.USER),
                    ) {
                        stop(offset = 0f, color = Color.Resolved(r = 1f, g = 0.95f, b = 0.75f, a = 1f))
                        stop(offset = 1f, color = Color.Resolved(r = 0.85f, g = 0.35f, b = 0.05f, a = 1f))
                    }
                }
                // A linear-gradient circle and a focal-radial rect (the
                // off-center hotspot is the fx/fy focal point — rendered
                // as an exact two-point conical on Skiko targets).
                circle(
                    cx = 81f,
                    cy = 27f,
                    r = 16f,
                    style = Style(fill = Paint.Ref(id = LINEAR_GRADIENT_ID)),
                )
                rect(
                    x = 102f,
                    y = 11f,
                    width = 32f,
                    height = 32f,
                    rx = 5f,
                    style = Style(fill = Paint.Ref(id = RADIAL_GRADIENT_ID)),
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
                g(transform = Affine.rotate(radians = -DEMO_STAR_ANGLE, cx = 12f, cy = 122f)) {
                    text(x = 10f, y = 124f, style = Style(fontSize = 8f)) { +"tilted" }
                }
                use(
                    href = STAR_SYMBOL_HREF,
                    x = 8f,
                    y = 130f,
                    width = 16f,
                    height = 16f,
                    style = solid(r = 0.95f, g = 0.75f, b = 0.1f),
                )
                use(
                    href = STAR_SYMBOL_HREF,
                    x = 28f,
                    y = 138f,
                    width = 11f,
                    height = 11f,
                    style = solid(r = 0.85f, g = 0.45f, b = 0.1f),
                )
                use(
                    href = STAR_SYMBOL_HREF,
                    x = 44f,
                    y = 130f,
                    width = 16f,
                    height = 16f,
                    style = solid(r = 0.6f, g = 0.2f, b = 0.7f),
                    transform = Affine.rotate(radians = DEMO_STAR_ANGLE, cx = 52f, cy = 138f),
                )
            }
        }
    return InitialDocument(
        doc = doc,
        circleId = requireNotNull(value = circleNodeId) { "DSL block did not register a circle" },
    )
}

/** Side length of the fixture's square viewBox, in user units. */
private const val VIEWBOX_SIZE: Float = 200f

/** The `<rect>` id the demo's Slot replaces with a Button. */
internal const val SLOT_BUTTON_ID: String = "slotButton"

private const val PORTHOLE_CLIP_ID = "portholeClip"
private const val STAR_SYMBOL_ID = "star"
private const val STAR_SYMBOL_HREF = "#$STAR_SYMBOL_ID"
private const val LINEAR_GRADIENT_ID = "demoLinear"
private const val RADIAL_GRADIENT_ID = "demoRadial"
private const val DEMO_GROUP_ANGLE_PI_DIVISOR = 4
private const val DEMO_STAR_ANGLE_PI_DIVISOR = 9

/** 45° in radians — the demo group's rotation (`rotate(45) translate(20, 0)`). */
private val DEMO_GROUP_ANGLE: Float = (PI / DEMO_GROUP_ANGLE_PI_DIVISOR).toFloat()

/** ~20° in radians — the third demo star's tilt around its own center. */
private val DEMO_STAR_ANGLE: Float = (PI / DEMO_STAR_ANGLE_PI_DIVISOR).toFloat()

/** An 8×8 PNG (top half red, bottom half blue) as a `data:` URI. */
private const val DEMO_IMAGE_DATA_URI: String =
    "data:image/png;base64," +
        "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="

/** Smallest radius the reactive-mutation slider can set on the centre circle. */
internal const val MIN_R: Float = 5f

/** Largest radius the reactive-mutation slider can set on the centre circle. */
internal const val MAX_R: Float = 95f

/** The centre circle's radius as built — the slider's starting value. */
private const val INITIAL_R: Float = 40f
