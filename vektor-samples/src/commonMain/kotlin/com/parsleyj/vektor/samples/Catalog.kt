package com.parsleyj.vektor.samples

import com.parsleyj.vektor.samples.slots.SLOTS_EXAMPLE_GROUP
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
internal data class ExampleGroup(
    val name: String,
    val entries: ImmutableList<Example>,
)

/**
 * The single registry of catalog content. Later catalog tasks extend the
 * app by appending [ExampleGroup]s (or entries) to [groups] — no screen or
 * navigation changes are needed.
 *
 * Seeded with:
 *  - **Getting started** — one [SvgExample] proving the inline-SVG → parse →
 *    render pipeline end to end;
 *  - **Interactive** — the live demos folded out of the old `App()`, each a
 *    [CustomExample] that owns its own Compose state (see [InteractiveDemos]).
 */
internal object Catalog {
    public val groups: ImmutableList<ExampleGroup> =
        persistentListOf(
            ExampleGroup(
                name = "Getting started",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Welcome",
                            description =
                                "A tiny static SVG (rounded rect, circle, and a text label) rendered " +
                                    "through the Vektor string overload — the source → parse → render " +
                                    "pipeline end to end.",
                            svg = WELCOME_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Shapes & paths",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Rectangles",
                            description =
                                "<rect> with sharp and rounded (rx/ry) corners, plus fill and " +
                                    "stroke: a plain filled rect, a rounded one, and an outlined one.",
                            svg = SHAPES_RECT_SVG,
                        ),
                        SvgExample(
                            title = "Circle, ellipse & lines",
                            description =
                                "<circle>, <ellipse>, <line>, <polyline> and <polygon> together — " +
                                    "one of each, laid out so every primitive reads clearly.",
                            svg = SHAPES_BASIC_SVG,
                        ),
                        SvgExample(
                            title = "Path commands",
                            description =
                                "A single <path> exercising line, cubic and quadratic Béziers and an " +
                                    "elliptical arc (M L C Q A Z), filled and stroked.",
                            svg = SHAPES_PATH_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Paint & color",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Fill colors & currentColor",
                            description =
                                "Solid fills via hex, rgb(), hsl() and named colors; currentColor " +
                                    "inheriting a parent's color.",
                            svg = PAINT_FILL_SVG,
                        ),
                        SvgExample(
                            title = "Fill rule",
                            description =
                                "The same self-intersecting star with fill-rule=\"nonzero\" vs " +
                                    "\"evenodd\" — note the center hole.",
                            svg = PAINT_FILLRULE_SVG,
                        ),
                        SvgExample(
                            title = "Paint order",
                            description =
                                "A thick-stroked shape painted default (fill then stroke) vs " +
                                    "paint-order: stroke (fill on top).",
                            svg = PAINT_PAINTORDER_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Gradients & patterns",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Linear gradient",
                            description =
                                "<linearGradient> with multiple color stops; a second tile shows " +
                                    "spreadMethod=\"reflect\" on a gradient that doesn't span the shape.",
                            svg = GRADIENT_LINEAR_SVG,
                        ),
                        SvgExample(
                            title = "Radial gradient",
                            description =
                                "<radialGradient> with an off-center focal point (fx/fy) so the fill " +
                                    "reads as a lit sphere.",
                            svg = GRADIENT_RADIAL_SVG,
                        ),
                        SvgExample(
                            title = "Pattern fill",
                            description =
                                "A repeating <pattern> tile filling a shape " +
                                    "(patternUnits=\"userSpaceOnUse\").",
                            svg = PATTERN_TILE_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Stroke",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Stroke width & line caps",
                            description =
                                "stroke-width plus the three stroke-linecap values: butt, round, " +
                                    "square. A thin reference line through the ends shows the " +
                                    "butt-vs-square overhang.",
                            svg = STROKE_CAPS_SVG,
                        ),
                        SvgExample(
                            title = "Line joins & miter limit",
                            description =
                                "stroke-linejoin miter / round / bevel, plus a low " +
                                    "stroke-miterlimit clipping a sharp corner from a miter back " +
                                    "to a bevel.",
                            svg = STROKE_JOINS_SVG,
                        ),
                        SvgExample(
                            title = "Dash array & offset",
                            description =
                                "stroke-dasharray patterns (8 4, 2 6, 12 4 2 4) and a final line " +
                                    "shifted by a non-zero stroke-dashoffset.",
                            svg = STROKE_DASH_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Text",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Text & tspan",
                            description =
                                "text-anchor start/middle/end against a common reference x, and a " +
                                    "tspan with its own dx/dy offset and fill.",
                            svg = TEXT_BASIC_SVG,
                        ),
                        SvgExample(
                            title = "Text on a path",
                            description =
                                "A textPath laying text along a curved path (href points to a " +
                                    "<path> in defs, shown faintly stroked).",
                            svg = TEXT_TEXTPATH_SVG,
                        ),
                        SvgExample(
                            title = "Decoration & spacing",
                            description =
                                "text-decoration underline/overline/line-through, plus increased " +
                                    "letter-spacing and word-spacing.",
                            svg = TEXT_DECORATION_SVG,
                        ),
                        SvgExample(
                            title = "Direction & bidi",
                            description =
                                "direction rtl and unicode-bidi reordering right-to-left text " +
                                    "against an ltr reference line.",
                            svg = TEXT_DIRECTION_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Fonts",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Font family, size, weight, style",
                            description =
                                "font-family serif/sans-serif/monospace, font-size, font-weight, " +
                                    "font-style italic, plus font-stretch, font-variant small-caps " +
                                    "and font-kerning.",
                            svg = FONT_PROPERTIES_SVG,
                        ),
                        SvgExample(
                            title = "Baseline shift",
                            description =
                                "baseline-shift super and sub for exponents and subscripts.",
                            svg = FONT_BASELINE_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Opacity & blend",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Opacity",
                            description =
                                "fill-opacity and stroke-opacity per channel, versus opacity on the " +
                                    "whole element: a semi-transparent fill with an opaque stroke, a " +
                                    "faded stroke over a solid fill, and a group whose opacity fades " +
                                    "fill and stroke together, all overlapping a colored backdrop.",
                            svg = OPACITY_SVG,
                        ),
                        SvgExample(
                            title = "Blend modes & isolation",
                            description =
                                "mix-blend-mode multiply/screen/overlay over a gradient backdrop, and " +
                                    "isolation:isolate creating a fresh backdrop so the same circles " +
                                    "blend against each other instead of the background.",
                            svg = BLEND_MODE_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Clip & mask",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Clip path",
                            description =
                                "clipPath hard-clipping a shape; clipPathUnits userSpaceOnUse vs " +
                                    "objectBoundingBox. Two gradient rects clipped to a circle — the " +
                                    "first in user-space coordinates, the second in 0..1 fractional " +
                                    "coordinates of the rect's bounding box.",
                            svg = CLIP_PATH_SVG,
                        ),
                        SvgExample(
                            title = "Mask (luminance)",
                            description =
                                "A luminance mask: white reveals, black hides, gray partially — using " +
                                    "a white-to-black gradient. The blue rect fades from opaque on the " +
                                    "left to transparent on the right.",
                            svg = MASK_LUMINANCE_SVG,
                        ),
                        SvgExample(
                            title = "Mask (alpha)",
                            description =
                                "An alpha mask using mask-type alpha: the mask's alpha channel drives " +
                                    "coverage, ignoring color. Three black bands at fill-opacity 1, " +
                                    "0.5 and 0.15 let through full, half and faint slices of the fill.",
                            svg = MASK_ALPHA_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Markers",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Markers",
                            description =
                                "marker-start, marker-mid and marker-end on a path, with orient=auto " +
                                    "rotating the arrowheads to follow each segment's direction, plus " +
                                    "dots on the interior vertices. A second row contrasts markerUnits: " +
                                    "the default strokeWidth scales the arrow with the stroke, while " +
                                    "userSpaceOnUse keeps it a fixed size.",
                            svg = MARKERS_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Filters",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Gaussian blur",
                            description =
                                "feGaussianBlur softens a shape (works on all platforms): a sharp " +
                                    "circle beside a blurred copy of the same circle.",
                            svg = FILTER_BLUR_SVG,
                        ),
                        SvgExample(
                            title = "Drop shadow",
                            description =
                                "feDropShadow casts a blurred offset shadow (works on all " +
                                    "platforms): a plain rounded rect beside one lifted off the background " +
                                    "by dx/dy, stdDeviation and a tinted flood-color.",
                            svg = FILTER_DROPSHADOW_SVG,
                        ),
                        SvgExample(
                            title = "Color matrix",
                            description =
                                "feColorMatrix saturate and hueRotate recolor a shape: a colorful " +
                                    "original, a desaturated copy (saturate 0.2) and a hue-rotated copy " +
                                    "(hueRotate 120). Note: no-op on Android.",
                            svg = FILTER_COLORMATRIX_SVG,
                        ),
                        SvgExample(
                            title = "Component transfer & offset",
                            description =
                                "feComponentTransfer remaps the R/G/B channels through tables " +
                                    "(no-op on Android); feOffset shifts the graphic by dx/dy " +
                                    "(all platforms), shown over a faint original.",
                            svg = FILTER_COMPONENT_OFFSET_SVG,
                        ),
                        SvgExample(
                            title = "Morphology & convolve",
                            description =
                                "feMorphology dilate thickens a thin stroked star; feConvolveMatrix " +
                                    "applies an edge-detect kernel to a filled circle. Both no-op on " +
                                    "Android.",
                            svg = FILTER_MORPH_CONVOLVE_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Structure & viewport",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "Use, symbol & defs",
                            description =
                                "A symbol defined once in defs, instantiated several times with use " +
                                    "at different positions and sizes, plus a plain defs shape reused " +
                                    "through use.",
                            svg = STRUCT_USE_SYMBOL_SVG,
                        ),
                        SvgExample(
                            title = "viewBox & preserveAspectRatio",
                            description =
                                "preserveAspectRatio meet vs slice and alignment, fitting one symbol " +
                                    "into three non-square boxes: xMidYMid meet letterboxes the whole " +
                                    "picture, xMidYMid slice fills and crops, and xMinYMin meet pins it " +
                                    "to the top-left.",
                            svg = STRUCT_VIEWBOX_SVG,
                        ),
                        SvgExample(
                            title = "Transforms",
                            description =
                                "translate, scale, rotate, skewX, skewY and matrix applied to copies " +
                                    "of one shape on groups. rotate names its centre.",
                            svg = STRUCT_TRANSFORM_SVG,
                        ),
                        SvgExample(
                            title = "Display vs visibility",
                            description =
                                "display none removes an element so its neighbours close up, while " +
                                    "visibility hidden makes the element invisible yet it still occupies " +
                                    "its place, leaving a gap. Two parallel rows make the difference " +
                                    "obvious.",
                            svg = STRUCT_DISPLAY_VISIBILITY_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "CSS & conditional",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "CSS style cascade",
                            description =
                                "An embedded style element with type, class and id selectors, " +
                                    "showing the cascade and inheritance: a rect matched by type, " +
                                    "then class (class wins over type), then id (id wins over class), " +
                                    "plus text inheriting fill from its parent group.",
                            svg = CSS_STYLE_SVG,
                        ),
                        SvgExample(
                            title = "Conditional switch",
                            description =
                                "A switch renders the first child whose test passes; here an " +
                                    "unsupported requiredExtensions is skipped and the fallback child " +
                                    "renders, and a second switch picks the systemLanguage \"en\" branch.",
                            svg = SWITCH_SVG,
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Tiny 1.2 & misc",
                entries =
                    persistentListOf(
                        SvgExample(
                            title = "solidColor, viewport-fill & non-scaling-stroke",
                            description =
                                "SVG Tiny 1.2 solidColor paint server and viewport-fill background, " +
                                    "plus vector-effect non-scaling-stroke keeping stroke width " +
                                    "constant under scale.",
                            svg = TINY_PAINT_SVG,
                        ),
                        SvgExample(
                            title = "Embedded image",
                            description =
                                "A raster image element from a data URI, fitted with " +
                                    "preserveAspectRatio: the same 8x8 PNG shown letterboxed " +
                                    "(xMidYMid meet) and stretched (none) in non-square boxes.",
                            svg = IMAGE_SVG,
                        ),
                        SvgExample(
                            title = "Title, desc & metadata",
                            description =
                                "title, desc and metadata are parsed for accessibility (surfaced " +
                                    "as the content description), not painted. The visible shape " +
                                    "carries them while the source shows the accessibility wiring.",
                            svg = A11Y_SVG,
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
                            title = "Shader tint",
                            description = "An app-registered shader tints an SVG shape using a draw-time slider value.",
                            content = { ShaderEffectDemo() },
                        ),
                        CustomExample(
                            title = "Glass lens",
                            description =
                                "Drag magnifying, blur, mosaic, and ripple shader tools over a layered scene. Each reads what its " +
                                    "enable-background backdrop root drew below it (Android requires API 33 and a hardware canvas).",
                            content = { GlassLensDemo() },
                        ),
                        CustomExample(
                            title = "Slot dispatch",
                            description =
                                "An id=\"slotButton\" <rect> replaced by a real Material Button via " +
                                    "a Vektor Slot; clicking it increments the counter below.",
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
            ExampleGroup(
                name = "Animated",
                entries =
                    persistentListOf(
                        CustomExample(
                            title = "Spinner loader",
                            description =
                                "A dashed arc ring rotated by a group transform while its " +
                                    "stroke-dashoffset crawls, plus a centre dot whose radius pulses: " +
                                    "per-frame set() on transform, style and geometry.",
                            content = { SpinnerDemo() },
                        ),
                        CustomExample(
                            title = "Morphing blob",
                            description =
                                "A closed path whose control points wobble on their own phases, " +
                                    "filled with a linear gradient whose stop colours shift: the path " +
                                    "data and the gradient node are replaced each frame.",
                            content = { MorphingBlobDemo() },
                        ),
                        CustomExample(
                            title = "Orbit & hierarchy",
                            description =
                                "Earth orbits the sun and carries its own moon group; mars orbits " +
                                    "separately. Each body moves only through its parent's rotation, " +
                                    "so moving a parent moves its children. A slider sets the speed.",
                            content = { OrbitHierarchyDemo() },
                        ),
                        CustomExample(
                            title = "Animated drop shadow",
                            description =
                                "A drop-shadowed circle bobs up and down while its shadow offset and " +
                                    "blur follow its height: mutating a filter primitive re-renders the " +
                                    "effect from the live document.",
                            content = { AnimatedFilterDemo() },
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Reactive model",
                entries =
                    persistentListOf(
                        CustomExample(
                            title = "Style playground",
                            description =
                                "Swatches and sliders edit fill, stroke, stroke-width, opacity and rx of " +
                                    "one rect through SvgDocument.set. The readout counts the nodes that kept " +
                                    "their instance across the last edit: the untouched circle always does.",
                            content = { StylePlaygroundDemo() },
                        ),
                        CustomExample(
                            title = "Live attribute inspector",
                            description =
                                "Pick a shape and edit its attributes as text. Each valid number is written " +
                                    "with set() as you type, so the render follows the document immediately.",
                            content = { AttributeInspectorDemo() },
                        ),
                        CustomExample(
                            title = "Dynamic structure",
                            description =
                                "Add, remove and bring-to-front circles in a group with append, remove and " +
                                    "remove-then-append. Bring-to-front reuses the same node instance, and the " +
                                    "readout shows which nodes survived each edit.",
                            content = { DynamicStructureDemo() },
                        ),
                        CustomExample(
                            title = "Data-driven chart",
                            description =
                                "A bar chart built from a list of numbers. Steppers and randomise change the " +
                                    "values, and an animated transition moves only the bars whose heights change, " +
                                    "each through set() rather than a rebuilt document.",
                            content = { DataChartDemo() },
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Editable surface",
                entries =
                    persistentListOf(
                        CustomExample(
                            title = "Drag and drop",
                            description =
                                "Press a shape to select it and raise it with bringToFront, then drag it. Each " +
                                    "move writes one translate to the node with set(), and the selected shape " +
                                    "keeps its instance while the others are left untouched.",
                            content = { DragDropDemo() },
                        ),
                        CustomExample(
                            title = "Transform handles",
                            description =
                                "Select a shape to get eight resize handles and a rotate handle drawn by a " +
                                    "Compose overlay in screen space, outside the document. Corners scale about " +
                                    "the opposite corner (shift keeps the aspect), " +
                                    "edges stretch one axis, the round handle rotates about the centre, and the body " +
                                    "moves the shape; each gesture writes one transform matrix.",
                            content = { TransformHandlesDemo() },
                        ),
                        CustomExample(
                            title = "Mini editor",
                            description =
                                "Drag, transform handles, add, delete, duplicate and colour swatches on one canvas. " +
                                    "Each gesture, add, delete, duplicate or fill is one undo step, recorded as an " +
                                    "immutable document snapshot, so undo and redo restore the scene.",
                            content = { MiniEditorDemo() },
                        ),
                        CustomExample(
                            title = "Pan and zoom viewer",
                            description =
                                "Drag to pan, scroll to zoom about the pointer, and pinch two pointers about their " +
                                    "midpoint. Each change rewrites only the root viewBox with set(), so the scene " +
                                    "nodes keep their instances while the view moves.",
                            content = { PanZoomDemo() },
                        ),
                    ),
            ),
            ExampleGroup(
                name = "Performance",
                entries =
                    persistentListOf(
                        CustomExample(
                            title = "Long drawing list",
                            description =
                                "A LazyColumn of 200 fixed-height rows, each drawing one of 20 " +
                                    "deterministic SVG documents built in code — a few dozen shapes, " +
                                    "a gradient, a clip path and text — repeated in order so a renderer " +
                                    "cache can hit across rows. Used to time scrolling before and after " +
                                    "a renderer cache change; the screen itself configures no cache.",
                            content = { LongDrawingListDemo() },
                        ),
                    ),
            ),
            SLOTS_EXAMPLE_GROUP,
        )

    /**
     * Stable identity of [example] within [group], used both as the
     * navigation route argument for the detail screen and as the catalog
     * row key. Group name + title is unique across the catalog.
     */
    public fun exampleId(
        group: ExampleGroup,
        example: Example,
    ): String = "${group.name}:${example.title}"

    /**
     * Resolves an id minted by [exampleId] back to its [Example], or null
     * when [id] matches no current entry (e.g. a back stack restored from
     * a build whose catalog no longer contains it).
     */
    public fun findExample(id: String): Example? =
        groups.firstNotNullOfOrNull { group ->
            group.entries.firstOrNull { exampleId(group = group, example = it) == id }
        }
}
