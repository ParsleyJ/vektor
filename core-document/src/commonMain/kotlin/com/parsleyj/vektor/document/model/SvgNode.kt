package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.internal.domain.asContainerOrNull
import com.parsleyj.vektor.document.model.internal.domain.attribute
import com.parsleyj.vektor.document.model.internal.domain.withData
import com.parsleyj.vektor.document.model.internal.domain.withEffect
import com.parsleyj.vektor.document.model.internal.domain.withStyle
import com.parsleyj.vektor.document.model.internal.domain.withTransform
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap

/** SVG default `markerWidth` and `markerHeight` in user units, per the SVG 1.1 marker defaults. */
private const val SVG_DEFAULT_MARKER_SIZE: Float = 3f

/**
 * The sealed root of the in-memory SVG node hierarchy.
 *
 * Every node carries an opaque [nodeId] (distinct from SVG's optional
 * `id=` string attribute) and a node-local [transform] that composes
 * with ancestors' CTM during projection. Both are required so the
 * projection pipeline and the mutation API can iterate the tree
 * uniformly without per-subtype branching.
 */
public sealed interface SvgNode {
    /** Stable, process-unique identity used by the mutation API. */
    public val nodeId: NodeId

    /**
     * The SVG `id=` string attribute, or `null` when the element has
     * none. Distinct from [nodeId]: this is the author-visible
     * reference surface (`url(#id)`, `href="#id"`), resolved through
     * [SvgDocument.getElementById] with first-occurrence-wins
     * semantics for duplicate ids.
     */
    public val id: String?

    /** The node-local affine transform applied before the parent's CTM. */
    public val transform: Affine

    /**
     * The `data-*` attributes written on this element, keyed without the
     * `data-` prefix and case-preserved (`data-slotHint` is `"slotHint"`).
     * Values are the raw attribute strings, untrimmed. Empty when the
     * element has none.
     *
     * CSS `[data-x]` selectors were already applied at parse time (ADR-0011),
     * so editing this map does not restyle the node.
     */
    public val data: ImmutableMap<String, String>
}

/**
 * The direct children of this node in document order, or an empty list when
 * this node is a leaf. Typed read access, so callers never need a sealed `when`
 * to walk children. Delegates to the exhaustive container narrowing in
 * `ContainerNarrowing.kt`, so a new container subtype is still a compile-time decision.
 */
public val SvgNode.childNodes: List<SvgNode>
    get() = asContainerOrNull()?.children ?: emptyList()

/**
 * A node that carries presentation attributes ([Style]) and so
 * participates in the inheritance cascade — every shape plus the
 * containers (`<svg>`, later `<g>`). The a11y nodes (`<title>`,
 * `<desc>`, `<metadata>`) are *not* stylable: they never render.
 */
public sealed interface SvgStylable : SvgNode {
    /** Presentation attributes as written on this element; unset fields inherit. */
    public val style: Style

    /**
     * Name of the app-registered shader effect (`vk:effect`, ADR-0037), or
     * `null` when none is specified. A drawing names effects; the app
     * registers the programs, so this is a name, never source.
     */
    public val effect: String?
}

/**
 * A drawable graphics leaf — an element that projects to exactly one
 * [Renderable] (a shape, an `<image>`, or a `<text>` block) rather than
 * a container or a definition. The set is `<circle>`, `<rect>`,
 * `<ellipse>`, `<line>`, `<polygon>`, `<polyline>`, `<path>`,
 * `<image>`, and `<text>`.
 *
 * The marker lets passes that treat every drawable leaf uniformly —
 * `<use>` inlining, the projection dispatch — narrow with a single
 * `is SvgGraphic` arm instead of re-listing all nine concrete types,
 * while an exhaustive `when` over the closed set still breaks at
 * compile time when a new graphics leaf is introduced.
 */
public sealed interface SvgGraphic : SvgStylable

/**
 * A node that holds zero or more child nodes — `<svg>` and `<g>`.
 *
 * Every container is also [SvgStylable]: SVG's grouping elements all
 * carry presentation attributes and participate in the cascade, so the
 * projection can read `style` off any container without narrowing.
 *
 * The [children] type is the read-only [ImmutableList] interface;
 * the runtime instance is always a `PersistentList` so the mutation
 * API can apply structural-sharing edits. Consumers see only read
 * operations.
 *
 * Named `SvgContainer` (not the plain `Container` from the issue
 * spec) so it does not collide with [Renderable.Container] in the
 * projection hierarchy.
 */
public sealed interface SvgContainer : SvgStylable {
    /** Direct children, in document order. */
    public val children: ImmutableList<SvgNode>
}

/**
 * The root `<svg>` element. Carries an optional [viewBox], a
 * [preserveAspectRatio] fit policy, an immutable [children] list, and a
 * node-local [transform].
 *
 * When [viewBox] is non-null, callers pass it together with
 * [preserveAspectRatio] to [viewBoxFit] to obtain the canvas-mapping affine
 * for [com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline.toCanvas]. When [viewBox] is null, [com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline.toCanvas] should receive
 * [Affine.identity].
 *
 * The primary constructor is `internal`; consumers mint instances via
 * [Build.svg] or the `Build.document { svg { ... } }` DSL so [nodeId] is
 * always freshly allocated.
 */
@ConsistentCopyVisibility
public data class SvgSvg internal constructor(
    override val nodeId: NodeId,
    val viewBox: Rect?,
    override val children: ImmutableList<SvgNode>,
    val preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio(),
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    /** Authored root `width`, or `null` — the SVG-in-image intrinsic size. */
    val width: Length? = null,
    /** Authored root `height`, or `null`. */
    val height: Length? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The `viewBox` attribute — `null` means "no viewBox declared". */
        public val ViewBox: Attribute<SvgSvg, Rect?> =
            attribute(
                get = { it.viewBox },
                set = { node, value -> node.copy(viewBox = value) },
            )

        /**
         * The `preserveAspectRatio` attribute lens — defaults to
         * [com.parsleyj.vektor.document.geometry.PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
         *
         * The lens name shadows the [com.parsleyj.vektor.document.geometry.PreserveAspectRatio]
         * type name within this companion; reference the type by its full qualifier
         * when both are needed in the same scope.
         */
        public val PreserveAspectRatio: Attribute<SvgSvg, com.parsleyj.vektor.document.geometry.PreserveAspectRatio> =
            attribute(
                get = { it.preserveAspectRatio },
                set = { node, value -> node.copy(preserveAspectRatio = value) },
            )
    }
}

/**
 * The `<g>` grouping element: a [transform]ed, [style]-carrying
 * container with no geometry of its own. Children inherit unset style
 * fields from it through the cascade; its node-local [transform]
 * composes onto every descendant during rendering (the projection
 * keeps CTMs node-local — the renderer nests them).
 *
 * [href] carries a `<a>` hyperlink's target when this [SvgG] models a
 * container anchor: `<a>` parses as a transparent [SvgG]
 * rather than a dedicated node, so the hyperlink target
 * rides as an optional field instead of a new sealed variant. `null`
 * for an ordinary `<g>` (and, until the parser is updated,
 * for `<a>` too: [href] is a model-side carrier that nothing
 * currently populates from parsed markup).
 *
 * The primary constructor is `internal`; consumers mint instances via
 * [Build.g] or the `g { ... }` DSL block so [nodeId] is always freshly
 * allocated.
 */
@ConsistentCopyVisibility
public data class SvgG internal constructor(
    override val nodeId: NodeId,
    override val children: ImmutableList<SvgNode>,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    /** The `<a>` hyperlink target (`href`, after `xlink:href` fallback), or `null`. */
    val href: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
    /**
     * The frame of a nested `<svg>` with a resolvable size, else `null`.
     * Its children are the element's authored children.
     */
    val viewport: NestedSvgViewport? = null,
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The `<a>` hyperlink target this group carries, or `null` for an ordinary `<g>`. */
        public val Href: Attribute<SvgG, String?> =
            attribute(
                get = { it.href },
                set = { node, value -> node.copy(href = value) },
            )

        /** The frame of a nested `<svg>`, or `null` for an ordinary group. */
        public val Viewport: Attribute<SvgG, NestedSvgViewport?> =
            attribute(
                get = { it.viewport },
                set = { node, value -> node.copy(viewport = value) },
            )
    }
}

/**
 * Coordinate-system choice for `<clipPath>` child geometry
 * (`clipPathUnits`).
 */
public enum class ClipPathUnits {
    /** Children are in the user coordinate system in place when the clip is referenced. Default. */
    USER_SPACE_ON_USE,

    /** Children are in fractions of the CLIPPED element's geometry bounding box. */
    OBJECT_BOUNDING_BOX,
}

/**
 * The `<clipPath>` element: a DEFINITIONAL container — its children
 * describe a clip region and are never rendered directly. Elements
 * reference it via `clip-path="url(#id)"` ([Style.clipPath]); the
 * projection resolves the reference through
 * [SvgDocument.getElementById] and attaches a `ClipDefinition` to the
 * clipped renderable.
 *
 * [id] is the SVG `id=` string attribute — the first string-id surface
 * in the model (distinct from [nodeId], the process identity).
 * Children still participate in the cascade (their `clip-rule` and
 * transforms matter); [clipPathUnits] selects user space (default) or
 * the clipped element's bounding-box fractions.
 *
 * The primary constructor is `internal`; mint via [Build.clipPath] or
 * the `clipPath(id) { ... }` DSL block.
 */
@ConsistentCopyVisibility
public data class SvgClipPath internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    override val children: ImmutableList<SvgNode>,
    val clipPathUnits: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The `clipPathUnits` attribute. */
        public val Units: Attribute<SvgClipPath, ClipPathUnits> =
            attribute(
                get = { it.clipPathUnits },
                set = { node, value -> node.copy(clipPathUnits = value) },
            )
    }
}

/**
 * Coordinate-system choice for the `<mask>` element's REGION
 * (`maskUnits`) — the `x`/`y`/`width`/`height` clipping rectangle.
 *
 * [OBJECT_BOUNDING_BOX] is the SVG default: region coordinates are
 * fractions of the masked element's geometry bounding box. When absent
 * on the `<mask>` element, `x` and `y` stand for `−10%` and `width` and
 * `height` for `120%` of what percentages measure in the unit mode in effect
 * (see [MaskProjection.project]).
 */
public enum class MaskUnits {
    /**
     * Region rect is in the user coordinate system in place when the
     * mask is referenced. Coordinate values are absolute user-space
     * lengths; `%` measures the viewport the `<mask>` stands in.
     */
    USER_SPACE_ON_USE,

    /**
     * Region rect is in fractions of the MASKED element's geometry
     * bounding box. `1.0` = full bbox extent on that axis. The SVG
     * default.
     */
    OBJECT_BOUNDING_BOX,
}

/**
 * Coordinate-system choice for the `<mask>` element's CHILD content
 * (`maskContentUnits`) — the coordinate system the mask children's
 * geometry is expressed in.
 *
 * [USER_SPACE_ON_USE] is the SVG default: children use the same user
 * coordinate system that was in place when the mask was referenced.
 * [OBJECT_BOUNDING_BOX] pre-multiplies a `translate(bx,by)·scale(bw,bh)`
 * CTM into each child's node-local transform so that `(0,0)` maps to the
 * masked element's bbox origin and `(1,1)` maps to its far corner.
 */
public enum class MaskContentUnits {
    /**
     * Mask children are in the user coordinate system in place when the
     * mask is referenced. The SVG default.
     */
    USER_SPACE_ON_USE,

    /**
     * Mask children are in fractions of the MASKED element's geometry
     * bounding box. A `translate(bx,by)·scale(bw,bh)` CTM is composed
     * into each child's node-local transform before projection.
     */
    OBJECT_BOUNDING_BOX,
}

/**
 * How a `<mask>`'s rendered content is converted into the per-pixel
 * coverage value that multiplies the masked element's alpha (`mask-type`
 * attribute or `style="mask-type:..."` on the `<mask>` element itself).
 *
 * [LUMINANCE] is the SVG default. [ALPHA] produces `clip-path`-like
 * hard coverage when the mask content is opaque.
 *
 * **Gotcha:** `mask-type` is read from the **`<mask>` element's own
 * resolved style**, not from the referencing element. A
 * `style="mask-type:alpha"` on the masked shape has no effect.
 */
public enum class MaskType {
    /**
     * Coverage = `luma(color) × alpha` of the mask content (SVG
     * §16.6.3, ITU-R BT.709 coefficients: 0.2125R + 0.7154G + 0.0721B).
     * The SVG default.
     */
    LUMINANCE,

    /** Coverage = the raw alpha channel of the mask content. */
    ALPHA,
}

/**
 * The `<mask>` element: a DEFINITIONAL container whose children describe
 * a soft (per-pixel) coverage map applied to a referencing element's
 * rendered output.
 *
 * Elements reference it via `mask="url(#id)"` ([Style.mask]); the
 * projection resolves the reference through [SvgDocument.maskById] and
 * attaches the lowered mask sub-tree to the masked element's
 * [Renderable.Container] as a [MaskSpec]. Distinct from [SvgClipPath],
 * which carries a hard 1-bit clip; a mask allows partial (anti-aliased)
 * coverage and luminance-based transparency.
 *
 * **Region** ([x]/[y]/[width]/[height]): the mask's clipping rectangle,
 * interpreted in the [maskUnits] coordinate system. `null` on any
 * dimension means "use the SVG default": `−10%` for a position and `120%`
 * for a size, applied by the projection in either [maskUnits] mode.
 *
 * **Content coordinate system** ([maskContentUnits]): selects whether
 * child geometry is in user space (default) or in fractions of the masked
 * element's bounding box. When [MaskContentUnits.OBJECT_BOUNDING_BOX], a
 * `translate(bx,by)·scale(bw,bh)` CTM is composed into each child's
 * transform during projection. The mask element's own `transform`
 * attribute is IGNORED per SVG spec.
 *
 * **Coverage mode** ([Style.maskType] on this node's [style]): a
 * `mask-type` presentation attribute or `style="mask-type:alpha"` on the
 * `<mask>` element itself selects alpha vs luminance (default) coverage.
 * The cascaded value is read from this node's [style] by the projection.
 *
 * **Children** still participate in the cascade; their presentation
 * attributes are honored when projecting the coverage renderables.
 *
 * The primary constructor is `internal`; mint via [Build.mask].
 *
 * @see com.parsleyj.vektor.shared.project.domain.MaskProjection
 * @see com.parsleyj.vektor.scene.projection.MaskSpec
 * @see SvgDocument.maskById
 */
@ConsistentCopyVisibility
public data class SvgMask internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    override val children: ImmutableList<SvgNode>,
    val maskUnits: MaskUnits = MaskUnits.OBJECT_BOUNDING_BOX,
    val maskContentUnits: MaskContentUnits = MaskContentUnits.USER_SPACE_ON_USE,
    val x: Length? = null,
    val y: Length? = null,
    val width: Length? = null,
    val height: Length? = null,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgContainer {
    /**
     * Typed [Attribute] lenses over this node's fields, used by the
     * mutation API (`SvgDocument.set`).
     */
    public companion object {
        /**
         * The `maskUnits` attribute — selects the coordinate system for
         * the region rect ([SvgMask.x]/[SvgMask.y]/[SvgMask.width]/
         * [SvgMask.height]). Default: [MaskUnits.OBJECT_BOUNDING_BOX].
         */
        public val Units: Attribute<SvgMask, MaskUnits> =
            attribute(
                get = { it.maskUnits },
                set = { node, value -> node.copy(maskUnits = value) },
            )

        /**
         * The `maskContentUnits` attribute — selects the coordinate system
         * for the mask children's geometry. Default:
         * [MaskContentUnits.USER_SPACE_ON_USE].
         */
        public val ContentUnits: Attribute<SvgMask, MaskContentUnits> =
            attribute(
                get = { it.maskContentUnits },
                set = { node, value -> node.copy(maskContentUnits = value) },
            )
    }
}

/**
 * The `<defs>` element: a DEFINITIONAL container. Its children live
 * in the document tree — walkable, id-indexable, and style-cascaded —
 * but are never rendered directly; the projection emits nothing for
 * the whole subtree. Referenced content (use targets, gradients,
 * clip paths) resolves out of it via [SvgDocument.getElementById].
 *
 * The primary constructor is `internal`; mint via [Build.defs] or the
 * `defs { ... }` DSL block.
 */
@ConsistentCopyVisibility
public data class SvgDefs internal constructor(
    override val nodeId: NodeId,
    override val children: ImmutableList<SvgNode>,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgContainer

/**
 * The `<use>` element: a by-reference inclusion of another node.
 *
 * [href] is the target's SVG string id WITHOUT the leading `#`
 * (the parser strips it). [x]/[y] translate the included content
 * (appended AFTER [transform] per SVG2); [width]/[height] only apply
 * when the target is a `<symbol>` with a viewBox (they give the fit
 * box) — `null` falls back to the root viewport's size.
 *
 * `SvgUse` exists only between parsing and the `expandUses` pipeline
 * stage, which replaces it with an inlined clone of its referent;
 * an unexpanded `SvgUse` reaching projection renders nothing.
 *
 * The primary constructor is `internal`; mint via [Build.use] or the
 * `use(href = ...)` DSL call.
 */
@ConsistentCopyVisibility
public data class SvgUse internal constructor(
    override val nodeId: NodeId,
    val href: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val width: Float? = null,
    val height: Float? = null,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgStylable {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The referenced SVG id (`href`/`xlink:href`, without `#`). */
        public val Href: Attribute<SvgUse, String> =
            attribute(
                get = { it.href },
                set = { node, value -> node.copy(href = value) },
            )

        /** Additional X translate (`x`). */
        public val X: Attribute<SvgUse, Float> =
            attribute(
                get = { it.x },
                set = { node, value -> node.copy(x = value) },
            )

        /** Additional Y translate (`y`). */
        public val Y: Attribute<SvgUse, Float> =
            attribute(
                get = { it.y },
                set = { node, value -> node.copy(y = value) },
            )

        /** Viewport width of the referenced content (`width`); `null` = not given. */
        public val Width: Attribute<SvgUse, Float?> =
            attribute(
                get = { it.width },
                set = { node, value -> node.copy(width = value) },
            )

        /** Viewport height of the referenced content (`height`); `null` = not given. */
        public val Height: Attribute<SvgUse, Float?> =
            attribute(
                get = { it.height },
                set = { node, value -> node.copy(height = value) },
            )
    }
}

/**
 * The `<symbol>` element: a DEFINITIONAL container rendered only when
 * referenced via `<use>`. On expansion, a non-null [viewBox] fits into
 * the use's declared `width`/`height` box via [viewBoxFit] with
 * [preserveAspectRatio]; the symbol establishes a viewport, so content
 * is clipped to that box unless the symbol's own `overflow` opts out
 * with `overflow:visible` (read from [style] — `style.overflow`; see
 * [com.parsleyj.vektor.document.style.Overflow]). `auto`/`scroll`/unset all
 * clip. The symbol's own `transform` attribute is IGNORED on expansion
 * (SVG 1.1 semantics, pinned by the resvg oracle's
 * structure/symbol/with-transform fixture).
 *
 * The primary constructor is `internal`; mint via [Build.symbol] or
 * the `symbol(id = ...) { ... }` DSL block.
 */
@ConsistentCopyVisibility
public data class SvgSymbol internal constructor(
    override val nodeId: NodeId,
    override val children: ImmutableList<SvgNode>,
    val viewBox: Rect? = null,
    val preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The `viewBox` attribute — `null` means "no viewBox declared". */
        public val ViewBox: Attribute<SvgSymbol, Rect?> =
            attribute(
                get = { it.viewBox },
                set = { node, value -> node.copy(viewBox = value) },
            )
    }
}

/**
 * Coordinate-system choice for a `<marker>`'s content and stroke scaling
 * (`markerUnits`).
 *
 * Selects whether the marker's [SvgMarker.markerWidth]/[SvgMarker.markerHeight]
 * viewport and its drawn content scale with the referencing element's
 * `stroke-width` ([STROKE_WIDTH], the SVG default) or are interpreted as plain
 * user-space lengths ([USER_SPACE_ON_USE]).
 *
 * Sealed-free `enum` (matches [MaskUnits] / [ClipPathUnits]): callers branch with
 * an exhaustive `when` (no `else`) so a new member breaks every site at compile
 * time.
 *
 * **Gotcha:** the SVG default is [STROKE_WIDTH], NOT user space — the opposite
 * default from [MaskUnits] (whose default is object-bounding-box). A marker on a
 * zero-width stroke under [STROKE_WIDTH] therefore collapses to nothing.
 */
public enum class MarkerUnits {
    /**
     * Marker content and viewport scale by the referencing element's
     * `stroke-width`. The SVG default.
     */
    STROKE_WIDTH,

    /** Marker content and viewport are plain user-space lengths (no stroke scaling). */
    USER_SPACE_ON_USE,
}

/**
 * The resolved `orient` intent of a `<marker>` — how the marker symbol is
 * rotated at each vertex it is placed on.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`); adding a variant
 * breaks every branch site at compile time. The parser ([parseSvgOrient]) lowers
 * the `orient` attribute keyword/angle to one of these variants; the marker
 * placement stage consumes them.
 *
 * **Gotcha:** the SVG §11.6.2 lacuna for an absent or unparseable `orient`
 * attribute is a fixed `0°` rotation — encoded here as `Angle(0f)`, NOT a
 * dedicated variant.
 */
public sealed interface MarkerOrient {
    /**
     * `orient="auto"`: the marker is rotated so its positive x-axis points
     * along the direction of the path at the vertex (the bisector of the
     * incoming/outgoing tangents at interior vertices).
     */
    public data object Auto : MarkerOrient

    /**
     * `orient="auto-start-reverse"` (SVG2): identical to [Auto] at every vertex
     * EXCEPT the path's start vertex, where the marker is rotated an additional
     * 180° — the convention that makes a single arrowhead marker usable as both
     * a start and end cap.
     */
    public data object AutoStartReverse : MarkerOrient

    /**
     * `orient="<angle>"`: a fixed rotation of [degrees] applied at every vertex,
     * independent of path direction. The absent/unparseable lacuna is `Angle(0f)`.
     */
    public data class Angle(
        /** The fixed rotation in degrees (the resolved form of any `deg`/`rad`/`grad`/`turn` unit). */
        val degrees: Float,
    ) : MarkerOrient
}

/**
 * The `<marker>` element: a DEFINITIONAL container — its children describe a
 * symbol painted at the vertices of a referencing element, and are never
 * rendered directly. Definitional like [SvgMask] / [SvgSymbol]: it projects to
 * nothing and is reached only when a shape references it via
 * `marker-start`/`marker-mid`/`marker-end` ([com.parsleyj.vektor.document.style.Style.markerStart]
 * etc.); the marker-placement stage resolves the reference through
 * [SvgDocument.markerById].
 *
 * **Viewport** ([refX]/[refY]/[markerWidth]/[markerHeight]/[viewBox]/
 * [preserveAspectRatio]): the marker establishes a viewport whose content is
 * fitted from [viewBox] (when present) into the [markerWidth] × [markerHeight]
 * box via [preserveAspectRatio]; ([refX], [refY]) is the point of the marker
 * content aligned onto the vertex. [markerUnits] selects whether the viewport and
 * content scale with the referencing element's stroke width (default) or are
 * plain user-space lengths.
 *
 * **Orientation** ([orient]): how the symbol is rotated at each vertex — a fixed
 * angle, `auto` (along the path), or `auto-start-reverse` (SVG2). See
 * [MarkerOrient]. The default is a fixed `0°` ([MarkerOrient.Angle]).
 *
 * **Children** still participate in the cascade; their presentation attributes
 * are honored when the symbol is projected. The marker's own `transform`
 * attribute is carried for model uniformity.
 *
 * The primary constructor is `internal`; mint via [Build.marker].
 *
 * @see SvgDocument.markerById
 * @see com.parsleyj.vektor.document.style.Style.markerStart
 */
@ConsistentCopyVisibility
public data class SvgMarker internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    override val children: ImmutableList<SvgNode>,
    val refX: Length = Length(value = 0f, unit = LengthUnit.USER),
    val refY: Length = Length(value = 0f, unit = LengthUnit.USER),
    val markerWidth: Length = Length(value = SVG_DEFAULT_MARKER_SIZE, unit = LengthUnit.USER),
    val markerHeight: Length = Length(value = SVG_DEFAULT_MARKER_SIZE, unit = LengthUnit.USER),
    val markerUnits: MarkerUnits = MarkerUnits.STROKE_WIDTH,
    val orient: MarkerOrient = MarkerOrient.Angle(degrees = 0f),
    val viewBox: Rect? = null,
    val preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The `refX` attribute — the marker-content x aligned onto the vertex. */
        public val RefX: Attribute<SvgMarker, Length> =
            attribute(
                get = { it.refX },
                set = { node, value -> node.copy(refX = value) },
            )

        /** The `refY` attribute — the marker-content y aligned onto the vertex. */
        public val RefY: Attribute<SvgMarker, Length> =
            attribute(
                get = { it.refY },
                set = { node, value -> node.copy(refY = value) },
            )

        /** The `markerWidth` attribute — the viewport box width. */
        public val MarkerWidth: Attribute<SvgMarker, Length> =
            attribute(
                get = { it.markerWidth },
                set = { node, value -> node.copy(markerWidth = value) },
            )

        /** The `markerHeight` attribute — the viewport box height. */
        public val MarkerHeight: Attribute<SvgMarker, Length> =
            attribute(
                get = { it.markerHeight },
                set = { node, value -> node.copy(markerHeight = value) },
            )

        /** The `markerUnits` attribute. Default: [MarkerUnits.STROKE_WIDTH]. */
        public val Units: Attribute<SvgMarker, MarkerUnits> =
            attribute(
                get = { it.markerUnits },
                set = { node, value -> node.copy(markerUnits = value) },
            )

        /** The `orient` attribute. Default: [MarkerOrient.Angle] of `0f`. */
        public val Orient: Attribute<SvgMarker, MarkerOrient> =
            attribute(
                get = { it.orient },
                set = { node, value -> node.copy(orient = value) },
            )

        /** The `viewBox` attribute — `null` means "no viewBox declared". */
        public val ViewBox: Attribute<SvgMarker, Rect?> =
            attribute(
                get = { it.viewBox },
                set = { node, value -> node.copy(viewBox = value) },
            )
    }
}

/**
 * The `<filter>` element: a DEFINITIONAL node carrying the supported
 * filter [primitives]. It is *definitional* like [SvgClipPath] / [SvgDefs]
 * — it projects to nothing and is reached only via `filter="url(#id)"`
 * ([Style.filter]); projection attaches the lowered filter graph to the
 * referencing element.
 *
 * Modeled as a leaf-ish [SvgNode] (NOT an [SvgContainer]): its children
 * are TYPED [FilterPrimitive] values, not general [SvgNode]s, so it does
 * not participate in the container children machinery (`withChildren`,
 * `asContainerOrNull`, `walk` recursion). It carries a working colour
 * space for its primitives and does not have a general [SvgStylable] style.
 *
 * An `fe*` element without a [FilterPrimitive] is dropped at parse time, with
 * an Info [SvgIssue]. [RenderEffectSpec] lists the known limits.
 *
 * The primary constructor is `internal`; mint via [Build.filter].
 */
@ConsistentCopyVisibility
public data class SvgFilter internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    val primitives: ImmutableList<FilterPrimitive>,
    override val transform: Affine = Affine.identity(),
    /** Filter-region `x` ([Length]); `null` = the −10% default. */
    val x: Length? = null,
    /** Filter-region `y`; `null` = the −10% default. */
    val y: Length? = null,
    /** Filter-region `width`; `null` = the 120% default. */
    val width: Length? = null,
    /** Filter-region `height`; `null` = the 120% default. */
    val height: Length? = null,
    /** Unit space of the region lengths; OBJECT_BOUNDING_BOX lacuna (SVG §15.5). */
    val filterUnits: FilterUnits = FilterUnits.OBJECT_BOUNDING_BOX,
    /** Unit space of primitive lengths/subregions; USER_SPACE_ON_USE lacuna (§15.3). */
    val primitiveUnits: FilterUnits = FilterUnits.USER_SPACE_ON_USE,
    internal val colorInterpolationOverride: Boolean? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
) : SvgNode {
    /**
     * The filter's working space (`true` for linearRGB, `false` for sRGB).
     * An unset value inherits from the definition's parent during the cascade,
     * with linearRGB as the initial value. Individual primitives may override it.
     */
    public val colorInterpolationLinear: Boolean get() = colorInterpolationOverride ?: true

    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The primitive list — replaced whole by the asset pass (raster `feImage`). */
        public val Primitives: Attribute<SvgFilter, ImmutableList<FilterPrimitive>> =
            attribute(
                get = { it.primitives },
                set = { node, value -> node.copy(primitives = value) },
            )
    }
}

/**
 * The `filterUnits` / `primitiveUnits` keyword of a `<filter>` (SVG §15.5/§15.3):
 * whether region and primitive lengths resolve in user space or as fractions of
 * the filtered element's bounding box.
 */
public enum class FilterUnits {
    /** Lengths are user-space coordinates (`%` against the viewport). */
    USER_SPACE_ON_USE,

    /** Lengths are fractions of the filtered element's bounding box. */
    OBJECT_BOUNDING_BOX,
}

/**
 * The optional per-primitive subregion (`x`/`y`/`width`/`height` on an `fe*`
 * element, SVG §15.7.3): the rect the primitive's result is clipped to.
 * Components are independent — an unset component falls back to the
 * corresponding filter-region edge at resolution time.
 */
public data class FilterSubregion(
    /** Subregion `x`, or `null` (falls back to the filter region's x). */
    val x: Length? = null,
    /** Subregion `y`, or `null`. */
    val y: Length? = null,
    /** Subregion `width`, or `null`. */
    val width: Length? = null,
    /** Subregion `height`, or `null`. */
    val height: Length? = null,
)

/**
 * A `<circle>` shape with center ([cx], [cy]), radius [r], its
 * presentation attributes ([style]), and a node-local [transform].
 *
 * The primary constructor is `internal`; consumers mint instances via
 * `Build.circle(...)` (which mints a fresh [nodeId]) or via
 * `SvgDocument.set(id, SvgCircle.X, v)` which preserves [nodeId]
 * across the rebuild.
 */
@ConsistentCopyVisibility
public data class SvgCircle internal constructor(
    override val nodeId: NodeId,
    val cx: Float,
    val cy: Float,
    val r: Float,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** Center X (`cx`). */
        public val Cx: Attribute<SvgCircle, Float> =
            attribute(
                get = { it.cx },
                set = { node, value -> node.copy(cx = value) },
            )

        /** Center Y (`cy`). */
        public val Cy: Attribute<SvgCircle, Float> =
            attribute(
                get = { it.cy },
                set = { node, value -> node.copy(cy = value) },
            )

        /** Radius (`r`). */
        public val R: Attribute<SvgCircle, Float> =
            attribute(
                get = { it.r },
                set = { node, value -> node.copy(r = value) },
            )
    }
}

/**
 * An `<image>` element placing raster content into the [x], [y],
 * [width] × [height] viewport rect, fitted per [preserveAspectRatio].
 *
 * [href] starts [ImageRef.Unresolved] out of the parser; the
 * [loadAssets] pass swaps in [ImageRef.Resolved]. A `null` [width] /
 * [height] is the SVG2 `auto` value — the intrinsic size of the
 * resolved image (an unresolved auto-sized image cannot render).
 *
 * The primary constructor is `internal`; mint via `Build.image(...)`.
 */
@ConsistentCopyVisibility
public data class SvgImage internal constructor(
    override val nodeId: NodeId,
    val href: ImageRef,
    val x: Float = 0f,
    val y: Float = 0f,
    val width: Float? = null,
    val height: Float? = null,
    val preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    override val data: ImmutableMap<String, String> = persistentMapOf(),
    override val effect: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    public companion object {
        /** The image reference — [loadAssets] writes [ImageRef.Resolved] through this. */
        public val Href: Attribute<SvgImage, ImageRef> =
            attribute(
                get = { it.href },
                set = { node, value -> node.copy(href = value) },
            )

        /** Viewport rect X (`x`). */
        public val X: Attribute<SvgImage, Float> =
            attribute(
                get = { it.x },
                set = { node, value -> node.copy(x = value) },
            )

        /** Viewport rect Y (`y`). */
        public val Y: Attribute<SvgImage, Float> =
            attribute(
                get = { it.y },
                set = { node, value -> node.copy(y = value) },
            )

        /** Viewport rect width (`width`); `null` = not given. */
        public val Width: Attribute<SvgImage, Float?> =
            attribute(
                get = { it.width },
                set = { node, value -> node.copy(width = value) },
            )

        /** Viewport rect height (`height`); `null` = not given. */
        public val Height: Attribute<SvgImage, Float?> =
            attribute(
                get = { it.height },
                set = { node, value -> node.copy(height = value) },
            )
    }
}

/**
 * The cross-cutting [Attribute] lenses — `style` and `transform` —
 * that apply across the node hierarchy rather than to one shape, so
 * they live here once instead of being re-minted on every companion.
 *
 * The set side routes through the [withStyle] / [withTransform]
 * rewriters, so adding a node subtype is flagged at compile time in a
 * single place. Per-shape geometry lenses (`Cx`, `ViewBox`, `Fill`, …)
 * still live on their own companions.
 */
public object Attributes {
    /** The app-registered shader effect name on a stylable node, or null to remove it. */
    public val Effect: Attribute<SvgStylable, String?> =
        attribute(
            get = { it.effect },
            set = { node, value -> node.withEffect(effect = value) },
        )

    /**
     * The presentation-attribute bundle (`style`) on any stylable node.
     *
     * Typed against [SvgStylable], so `SvgDocument.set(id, Style, …)`
     * throws when [id] resolves to a non-stylable node (a `<title>`,
     * `<desc>`, `<metadata>`, or gradient) — the same "wrong type"
     * contract every typed lens carries.
     */
    public val Style: Attribute<SvgStylable, Style> =
        attribute(
            get = { it.style },
            set = { node, value -> node.withStyle(style = value) },
        )

    /**
     * The node-local affine (`transform`) on any node.
     *
     * Typed against [SvgNode], so it accepts every subtype — including
     * the gradient and a11y nodes (`<title>`, `<desc>`, `<metadata>`),
     * whose `transform` is present but never rendered: setting it
     * succeeds and round-trips but has no visible effect.
     */
    public val Transform: Attribute<SvgNode, Affine> =
        attribute(
            get = { it.transform },
            set = { node, value -> node.withTransform(transform = value) },
        )

    /**
     * The whole `data-*` map of any node, keyed without the `data-` prefix.
     * Replaces the map as one value. A post-parse edit does not restyle the
     * node: CSS `[data-x]` rules were applied at parse time (ADR-0011).
     */
    public val Data: Attribute<SvgNode, ImmutableMap<String, String>> =
        attribute(
            get = { it.data },
            set = { node, value -> node.withData(data = value) },
        )

    /**
     * One `data-<name>` entry of any node. [name] is the suffix only, so
     * `data("page")` addresses `data-page`. `get` returns the value, or `null`
     * when absent. `set(null)` removes the entry; setting the value already
     * present, or removing an absent key, returns the same node instance.
     *
     * A post-parse edit does not restyle the node: CSS `[data-x]` rules were
     * applied at parse time (ADR-0011).
     *
     * @throws IllegalArgumentException when [name] is empty.
     */
    public fun data(name: String): Attribute<SvgNode, String?> {
        require(value = name.isNotEmpty()) { "data attribute name must not be empty" }
        return attribute(
            get = { it.data[name] },
            set = { node, value -> withDataEntry(node = node, name = name, value = value) },
        )
    }
}

/**
 * Return [node] with the `data-*` entry [name] set to [value], or removed
 * when [value] is `null`. Returns [node] itself when the entry already holds
 * [value] (or is absent and [value] is `null`), so a no-op edit mints nothing.
 */
private fun withDataEntry(
    node: SvgNode,
    name: String,
    value: String?,
): SvgNode {
    if (node.data[name] == value) {
        return node
    }
    val old = node.data.toPersistentMap()
    val updated =
        if (value == null) {
            old.remove(key = name)
        } else {
            old.put(key = name, value = value)
        }
    return node.withData(data = updated)
}
