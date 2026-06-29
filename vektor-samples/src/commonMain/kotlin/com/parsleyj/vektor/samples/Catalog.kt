package com.parsleyj.vektor.samples

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * A named cluster of catalog [entries], rendered as one section in
 * [CatalogScreen]. Groups have no behaviour of their own — they only label
 * and order their entries.
 *
 * @property name the section heading shown above the group's rows.
 * @property entries the ordered [Example]s in this group.
 */
data class ExampleGroup(
    val name: String,
    val entries: ImmutableList<Example>,
)

/**
 * The single registry of catalog content. Later catalog tasks extend the
 * app by appending [ExampleGroup]s (or entries) to [groups] — no screen or
 * navigation changes are needed.
 *
 * Seeded with:
 *  - **Getting started** — one [FileExample] proving the
 *    file → Compose-resources → parse → render pipeline end to end;
 *  - **Interactive** — the live demos folded out of the old `App()`, each a
 *    [CustomExample] that owns its own Compose state (see [InteractiveDemos]).
 */
object Catalog {
    val groups: ImmutableList<ExampleGroup> =
        persistentListOf(
            ExampleGroup(
                name = "Getting started",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Welcome",
                            description =
                                "A tiny static SVG (rounded rect, circle, and a text label) loaded " +
                                    "from a Compose resource and rendered through the Vektor string " +
                                    "overload — the file → Res → parse → render pipeline end to end.",
                            path = "files/examples/welcome.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Shapes & paths",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Rectangles",
                            description =
                                "<rect> with sharp and rounded (rx/ry) corners, plus fill and " +
                                    "stroke: a plain filled rect, a rounded one, and an outlined one.",
                            path = "files/examples/shapes-rect.svg",
                        ),
                        FileExample(
                            title = "Circle, ellipse & lines",
                            description =
                                "<circle>, <ellipse>, <line>, <polyline> and <polygon> together — " +
                                    "one of each, laid out so every primitive reads clearly.",
                            path = "files/examples/shapes-basic.svg",
                        ),
                        FileExample(
                            title = "Path commands",
                            description =
                                "A single <path> exercising line, cubic and quadratic Béziers and an " +
                                    "elliptical arc (M L C Q A Z), filled and stroked.",
                            path = "files/examples/shapes-path.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Paint & color",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Fill colors & currentColor",
                            description =
                                "Solid fills via hex, rgb(), hsl() and named colors; currentColor " +
                                    "inheriting a parent's color.",
                            path = "files/examples/paint-fill.svg",
                        ),
                        FileExample(
                            title = "Fill rule",
                            description =
                                "The same self-intersecting star with fill-rule=\"nonzero\" vs " +
                                    "\"evenodd\" — note the center hole.",
                            path = "files/examples/paint-fillrule.svg",
                        ),
                        FileExample(
                            title = "Paint order",
                            description =
                                "A thick-stroked shape painted default (fill then stroke) vs " +
                                    "paint-order: stroke (fill on top).",
                            path = "files/examples/paint-paintorder.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Gradients & patterns",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Linear gradient",
                            description =
                                "<linearGradient> with multiple color stops; a second tile shows " +
                                    "spreadMethod=\"reflect\" on a gradient that doesn't span the shape.",
                            path = "files/examples/gradient-linear.svg",
                        ),
                        FileExample(
                            title = "Radial gradient",
                            description =
                                "<radialGradient> with an off-center focal point (fx/fy) so the fill " +
                                    "reads as a lit sphere.",
                            path = "files/examples/gradient-radial.svg",
                        ),
                        FileExample(
                            title = "Pattern fill",
                            description =
                                "A repeating <pattern> tile filling a shape " +
                                    "(patternUnits=\"userSpaceOnUse\").",
                            path = "files/examples/pattern-tile.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Stroke",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Stroke width & line caps",
                            description =
                                "stroke-width plus the three stroke-linecap values: butt, round, " +
                                    "square. A thin reference line through the ends shows the " +
                                    "butt-vs-square overhang.",
                            path = "files/examples/stroke-caps.svg",
                        ),
                        FileExample(
                            title = "Line joins & miter limit",
                            description =
                                "stroke-linejoin miter / round / bevel, plus a low " +
                                    "stroke-miterlimit clipping a sharp corner from a miter back " +
                                    "to a bevel.",
                            path = "files/examples/stroke-joins.svg",
                        ),
                        FileExample(
                            title = "Dash array & offset",
                            description =
                                "stroke-dasharray patterns (8 4, 2 6, 12 4 2 4) and a final line " +
                                    "shifted by a non-zero stroke-dashoffset.",
                            path = "files/examples/stroke-dash.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Text",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Text & tspan",
                            description =
                                "text-anchor start/middle/end against a common reference x, and a " +
                                    "tspan with its own dx/dy offset and fill.",
                            path = "files/examples/text-basic.svg",
                        ),
                        FileExample(
                            title = "Text on a path",
                            description =
                                "A textPath laying text along a curved path (href points to a " +
                                    "<path> in defs, shown faintly stroked).",
                            path = "files/examples/text-textpath.svg",
                        ),
                        FileExample(
                            title = "Decoration & spacing",
                            description =
                                "text-decoration underline/overline/line-through, plus increased " +
                                    "letter-spacing and word-spacing.",
                            path = "files/examples/text-decoration.svg",
                        ),
                        FileExample(
                            title = "Direction & bidi",
                            description =
                                "direction rtl and unicode-bidi reordering right-to-left text " +
                                    "against an ltr reference line.",
                            path = "files/examples/text-direction.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Fonts",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Font family, size, weight, style",
                            description =
                                "font-family serif/sans-serif/monospace, font-size, font-weight, " +
                                    "font-style italic, plus font-stretch, font-variant small-caps " +
                                    "and font-kerning.",
                            path = "files/examples/font-properties.svg",
                        ),
                        FileExample(
                            title = "Baseline shift",
                            description =
                                "baseline-shift super and sub for exponents and subscripts.",
                            path = "files/examples/font-baseline.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Opacity & blend",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Opacity",
                            description =
                                "fill-opacity and stroke-opacity per channel, versus opacity on the " +
                                    "whole element: a semi-transparent fill with an opaque stroke, a " +
                                    "faded stroke over a solid fill, and a group whose opacity fades " +
                                    "fill and stroke together, all overlapping a colored backdrop.",
                            path = "files/examples/opacity.svg",
                        ),
                        FileExample(
                            title = "Blend modes & isolation",
                            description =
                                "mix-blend-mode multiply/screen/overlay over a gradient backdrop, and " +
                                    "isolation=\"isolate\" creating a fresh backdrop so the same circles " +
                                    "blend against each other instead of the page.",
                            path = "files/examples/blend-mode.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Clip & mask",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Clip path",
                            description =
                                "clipPath hard-clipping a shape; clipPathUnits userSpaceOnUse vs " +
                                    "objectBoundingBox. Two gradient rects clipped to a circle — the " +
                                    "first in user-space coordinates, the second in 0..1 fractional " +
                                    "coordinates of the rect's bounding box.",
                            path = "files/examples/clip-path.svg",
                        ),
                        FileExample(
                            title = "Mask (luminance)",
                            description =
                                "A luminance mask: white reveals, black hides, gray partially — using " +
                                    "a white-to-black gradient. The blue rect fades from opaque on the " +
                                    "left to transparent on the right.",
                            path = "files/examples/mask-luminance.svg",
                        ),
                        FileExample(
                            title = "Mask (alpha)",
                            description =
                                "An alpha mask using mask-type alpha: the mask's alpha channel drives " +
                                    "coverage, ignoring color. Three black bands at fill-opacity 1, " +
                                    "0.5 and 0.15 let through full, half and faint slices of the fill.",
                            path = "files/examples/mask-alpha.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Markers",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Markers",
                            description =
                                "marker-start, marker-mid and marker-end on a path, with orient=auto " +
                                    "rotating the arrowheads to follow each segment's direction, plus " +
                                    "dots on the interior vertices. A second row contrasts markerUnits: " +
                                    "the default strokeWidth scales the arrow with the stroke, while " +
                                    "userSpaceOnUse keeps it a fixed size.",
                            path = "files/examples/markers.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Filters",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Gaussian blur",
                            description =
                                "feGaussianBlur softens a shape (works on all platforms): a sharp " +
                                    "circle beside a blurred copy of the same circle.",
                            path = "files/examples/filter-blur.svg",
                        ),
                        FileExample(
                            title = "Drop shadow",
                            description =
                                "feDropShadow casts a blurred offset shadow (works on all " +
                                    "platforms): a plain rounded rect beside one lifted off the page " +
                                    "by dx/dy, stdDeviation and a tinted flood-color.",
                            path = "files/examples/filter-dropshadow.svg",
                        ),
                        FileExample(
                            title = "Color matrix",
                            description =
                                "feColorMatrix saturate and hueRotate recolor a shape: a colorful " +
                                    "original, a desaturated copy (saturate 0.2) and a hue-rotated copy " +
                                    "(hueRotate 120). Note: no-op on Android.",
                            path = "files/examples/filter-colormatrix.svg",
                        ),
                        FileExample(
                            title = "Component transfer & offset",
                            description =
                                "feComponentTransfer remaps the R/G/B channels through tables " +
                                    "(no-op on Android); feOffset shifts the graphic by dx/dy " +
                                    "(all platforms), shown over a faint original.",
                            path = "files/examples/filter-component-offset.svg",
                        ),
                        FileExample(
                            title = "Morphology & convolve",
                            description =
                                "feMorphology dilate thickens a thin stroked star; feConvolveMatrix " +
                                    "applies an edge-detect kernel to a filled circle. Both no-op on " +
                                    "Android.",
                            path = "files/examples/filter-morph-convolve.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Structure & viewport",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "Use, symbol & defs",
                            description =
                                "A symbol defined once in defs, instantiated several times with use " +
                                    "at different positions and sizes, plus a plain defs shape reused " +
                                    "through use.",
                            path = "files/examples/struct-use-symbol.svg",
                        ),
                        FileExample(
                            title = "viewBox & preserveAspectRatio",
                            description =
                                "preserveAspectRatio meet vs slice and alignment, fitting one symbol " +
                                    "into three non-square boxes: xMidYMid meet letterboxes the whole " +
                                    "picture, xMidYMid slice fills and crops, and xMinYMin meet pins it " +
                                    "to the top-left.",
                            path = "files/examples/struct-viewbox.svg",
                        ),
                        FileExample(
                            title = "Transforms",
                            description =
                                "translate, scale, rotate, skewX, skewY and matrix applied to copies " +
                                    "of one shape on groups. rotate uses an explicit centre because " +
                                    "transform-origin is modelled but not yet honoured in rendering.",
                            path = "files/examples/struct-transform.svg",
                        ),
                        FileExample(
                            title = "Display vs visibility",
                            description =
                                "display none removes an element so its neighbours close up, while " +
                                    "visibility hidden makes the element invisible yet it still occupies " +
                                    "its place, leaving a gap. Two parallel rows make the difference " +
                                    "obvious.",
                            path = "files/examples/struct-display-visibility.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "CSS & conditional",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "CSS style cascade",
                            description =
                                "An embedded style element with type, class and id selectors, " +
                                    "showing the cascade and inheritance: a rect matched by type, " +
                                    "then class (class wins over type), then id (id wins over class), " +
                                    "plus text inheriting fill from its parent group.",
                            path = "files/examples/css-style.svg",
                        ),
                        FileExample(
                            title = "Conditional switch",
                            description =
                                "A switch renders the first child whose test passes; here an " +
                                    "unsupported requiredExtensions is skipped and the fallback child " +
                                    "renders, and a second switch picks the systemLanguage \"en\" branch.",
                            path = "files/examples/switch.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Tiny 1.2 & misc",
                entries =
                    persistentListOf(
                        FileExample(
                            title = "solidColor, viewport-fill & non-scaling-stroke",
                            description =
                                "SVG Tiny 1.2 solidColor paint server and viewport-fill background, " +
                                    "plus vector-effect non-scaling-stroke keeping stroke width " +
                                    "constant under scale.",
                            path = "files/examples/tiny-paint.svg",
                        ),
                        FileExample(
                            title = "Embedded image",
                            description =
                                "A raster image element from a data URI, fitted with " +
                                    "preserveAspectRatio: the same 8x8 PNG shown letterboxed " +
                                    "(xMidYMid meet) and stretched (none) in non-square boxes.",
                            path = "files/examples/image.svg",
                        ),
                        FileExample(
                            title = "Title, desc & metadata",
                            description =
                                "title, desc and metadata are parsed for accessibility (surfaced " +
                                    "as the content description), not painted. The visible shape " +
                                    "carries them while the source shows the accessibility wiring.",
                            path = "files/examples/a11y.svg",
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Interactive",
                entries =
                    persistentListOf(
                        CustomExample(
                            title = "Content scale",
                            description =
                                "The same document rendered into a non-square frame four ways " +
                                    "(Fit / Crop / FillBounds / None) via the ContentScale switcher.",
                            content = { ContentScaleDemo() },
                        ),
                        CustomExample(
                            title = "Painter API",
                            description =
                                "The same document consumed as a Compose Painter: rememberSvgPainter " +
                                    "feeds an Image exactly like any other painter (no slot support).",
                            content = { PainterApiDemo() },
                        ),
                        CustomExample(
                            title = "Slot dispatch",
                            description =
                                "An id=\"slotButton\" <rect> replaced by a real Material Button via " +
                                    "Vektor's slotResolver; clicking it increments the counter below.",
                            content = { SlotDispatchDemo() },
                        ),
                        CustomExample(
                            title = "Reactive mutation",
                            description =
                                "A slider drives the centre circle's radius through SvgDocument.set; " +
                                    "the constant sibling below does not recompose during drags " +
                                    "(structural-sharing invariant).",
                            content = { ReactiveMutationDemo() },
                        ),
                        CustomExample(
                            title = "Dash-reveal animation",
                            description =
                                "A stroked path self-draws each loop by animating strokeDashOffset " +
                                    "from pathLength down to 0.",
                            content = { DashRevealSample() },
                        ),
                        CustomExample(
                            title = "Debug overlay",
                            description =
                                "The same document with Vektor's debug overlay enabled: node bounds, " +
                                    "ids, and a recomposition flash drawn on top of the rendered scene.",
                            content = { DebugOverlayDemo() },
                        ),
                    ),
            ),
        )
}
