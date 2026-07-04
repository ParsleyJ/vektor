package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * The sealed root of the in-memory SVG node hierarchy.
 *
 * Every node carries an opaque [nodeId] (distinct from SVG's optional
 * `id=` string attribute) and a node-local [transform] that composes
 * with ancestors' CTM during projection. Both are required so the
 * projection pipeline and the mutation API can iterate the tree
 * uniformly without per-subtype branching.
 */
sealed interface SvgNode {
    /** Stable, process-unique identity used by the mutation API. */
    val nodeId: NodeId

    /**
     * The SVG `id=` string attribute, or `null` when the element has
     * none. Distinct from [nodeId]: this is the author-visible
     * reference surface (`url(#id)`, `href="#id"`), resolved through
     * [SvgDocument.getElementById] with first-occurrence-wins
     * semantics for duplicate ids.
     */
    val id: String?

    /** The node-local affine transform applied before the parent's CTM. */
    val transform: Affine
}

/**
 * A node that carries presentation attributes ([Style]) and so
 * participates in the inheritance cascade — every shape plus the
 * containers (`<svg>`, later `<g>`). The a11y nodes (`<title>`,
 * `<desc>`, `<metadata>`) are *not* stylable: they never render.
 */
sealed interface SvgStylable : SvgNode {
    /** Presentation attributes as written on this element; unset fields inherit. */
    val style: Style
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
sealed interface SvgGraphic : SvgStylable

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
sealed interface SvgContainer : SvgStylable {
    /** Direct children, in document order. */
    val children: ImmutableList<SvgNode>
}

/**
 * The root `<svg>` element. Carries an optional [viewBox], a
 * [preserveAspectRatio] fit policy, an immutable [children] list, and a
 * node-local [transform].
 *
 * When [viewBox] is non-null, callers pass it together with
 * [preserveAspectRatio] to [viewBoxFit] to obtain the canvas-mapping affine
 * for [List.toCanvas]. When [viewBox] is null, [List.toCanvas] should receive
 * [Affine.identity].
 *
 * The primary constructor is `internal`; consumers mint instances via
 * [Build.svg] or the `Build.document { svg { ... } }` DSL so [nodeId] is
 * always freshly allocated.
 */
@ConsistentCopyVisibility
data class SvgSvg internal constructor(
    override val nodeId: NodeId,
    val viewBox: Rect?,
    override val children: ImmutableList<SvgNode>,
    val preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio(),
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
    /** Authored root `width`, or `null` — the SVG-in-image intrinsic size (issue #184). */
    val width: Length? = null,
    /** Authored root `height`, or `null`. */
    val height: Length? = null,
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The `viewBox` attribute — `null` means "no viewBox declared". */
        val ViewBox: Attribute<SvgSvg, Rect?> =
            attribute(
                get = { it.viewBox },
                set = { node, value -> node.copy(viewBox = value) },
            )

        /**
         * The `preserveAspectRatio` attribute lens — defaults to
         * [com.parsleyj.vektor.core.geometry.PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
         *
         * The lens name shadows the [com.parsleyj.vektor.core.geometry.PreserveAspectRatio]
         * type name within this companion; reference the type by its full qualifier
         * when both are needed in the same scope.
         */
        val PreserveAspectRatio: Attribute<SvgSvg, com.parsleyj.vektor.core.geometry.PreserveAspectRatio> =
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
 * The primary constructor is `internal`; consumers mint instances via
 * [Build.g] or the `g { ... }` DSL block so [nodeId] is always freshly
 * allocated.
 */
@ConsistentCopyVisibility
data class SvgG internal constructor(
    override val nodeId: NodeId,
    override val children: ImmutableList<SvgNode>,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgContainer

/**
 * Coordinate-system choice for `<clipPath>` child geometry
 * (`clipPathUnits`).
 */
enum class ClipPathUnits {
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
data class SvgClipPath internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    override val children: ImmutableList<SvgNode>,
    val clipPathUnits: ClipPathUnits = ClipPathUnits.USER_SPACE_ON_USE,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The `clipPathUnits` attribute. */
        val Units: Attribute<SvgClipPath, ClipPathUnits> =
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
 * on the `<mask>` element, all four region attrs default to the
 * `−10%..120%` outset regardless of which unit mode is in effect
 * (see [MaskProjection.resolve]).
 */
enum class MaskUnits {
    /**
     * Region rect is in the user coordinate system in place when the
     * mask is referenced. Coordinate values are absolute user-space
     * lengths; `%` resolves against the masked element's bounding-box
     * axis lengths.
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
enum class MaskContentUnits {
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
enum class MaskType {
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
 * dimension means "use the SVG default −10%..120% outset of the masked
 * element's bounding box" (applied by the projection regardless of which
 * [maskUnits] mode is active).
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
 * @see com.parsleyj.vektor.core.projection.internal.MaskProjection
 * @see com.parsleyj.vektor.core.projection.MaskSpec
 * @see SvgDocument.maskById
 */
@ConsistentCopyVisibility
data class SvgMask internal constructor(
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
) : SvgContainer {
    /**
     * Typed [Attribute] lenses over this node's fields, used by the
     * mutation API (`SvgDocument.set`).
     */
    companion object {
        /**
         * The `maskUnits` attribute — selects the coordinate system for
         * the region rect ([SvgMask.x]/[SvgMask.y]/[SvgMask.width]/
         * [SvgMask.height]). Default: [MaskUnits.OBJECT_BOUNDING_BOX].
         */
        val Units: Attribute<SvgMask, MaskUnits> =
            attribute(
                get = { it.maskUnits },
                set = { node, value -> node.copy(maskUnits = value) },
            )

        /**
         * The `maskContentUnits` attribute — selects the coordinate system
         * for the mask children's geometry. Default:
         * [MaskContentUnits.USER_SPACE_ON_USE].
         */
        val ContentUnits: Attribute<SvgMask, MaskContentUnits> =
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
data class SvgDefs internal constructor(
    override val nodeId: NodeId,
    override val children: ImmutableList<SvgNode>,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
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
data class SvgUse internal constructor(
    override val nodeId: NodeId,
    val href: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val width: Float? = null,
    val height: Float? = null,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgStylable {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The referenced SVG id (`href`/`xlink:href`, without `#`). */
        val Href: Attribute<SvgUse, String> =
            attribute(
                get = { it.href },
                set = { node, value -> node.copy(href = value) },
            )

        /** Additional X translate (`x`). */
        val X: Attribute<SvgUse, Float> =
            attribute(
                get = { it.x },
                set = { node, value -> node.copy(x = value) },
            )

        /** Additional Y translate (`y`). */
        val Y: Attribute<SvgUse, Float> =
            attribute(
                get = { it.y },
                set = { node, value -> node.copy(y = value) },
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
 * [com.parsleyj.vektor.core.style.Overflow]). `auto`/`scroll`/unset all
 * clip. The symbol's own `transform` attribute is IGNORED on expansion
 * (SVG 1.1 semantics, pinned by the resvg oracle's
 * structure/symbol/with-transform fixture).
 *
 * The primary constructor is `internal`; mint via [Build.symbol] or
 * the `symbol(id) { ... }` DSL block.
 */
@ConsistentCopyVisibility
data class SvgSymbol internal constructor(
    override val nodeId: NodeId,
    override val children: ImmutableList<SvgNode>,
    val viewBox: Rect? = null,
    val preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The `viewBox` attribute — `null` means "no viewBox declared". */
        val ViewBox: Attribute<SvgSymbol, Rect?> =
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
enum class MarkerUnits {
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
 * placement stage (GREEN #185) consumes them.
 *
 * **Gotcha:** the SVG §11.6.2 lacuna for an absent or unparseable `orient`
 * attribute is a fixed `0°` rotation — encoded here as `Angle(0f)`, NOT a
 * dedicated variant.
 */
sealed interface MarkerOrient {
    /**
     * `orient="auto"`: the marker is rotated so its positive x-axis points
     * along the direction of the path at the vertex (the bisector of the
     * incoming/outgoing tangents at interior vertices).
     */
    data object Auto : MarkerOrient

    /**
     * `orient="auto-start-reverse"` (SVG2): identical to [Auto] at every vertex
     * EXCEPT the path's start vertex, where the marker is rotated an additional
     * 180° — the convention that makes a single arrowhead marker usable as both
     * a start and end cap.
     */
    data object AutoStartReverse : MarkerOrient

    /**
     * `orient="<angle>"`: a fixed rotation of [degrees] applied at every vertex,
     * independent of path direction. The absent/unparseable lacuna is `Angle(0f)`.
     */
    data class Angle(
        /** The fixed rotation in degrees (the resolved form of any `deg`/`rad`/`grad`/`turn` unit). */
        val degrees: Float,
    ) : MarkerOrient
}

/**
 * The `<marker>` element: a DEFINITIONAL container — its children describe a
 * symbol painted at the vertices of a referencing element, and are never
 * rendered directly. Definitional like [SvgMask] / [SvgSymbol]: it projects to
 * nothing and is reached only when a shape references it via
 * `marker-start`/`marker-mid`/`marker-end` ([com.parsleyj.vektor.core.style.Style.markerStart]
 * etc.); the marker-placement stage (GREEN #185) resolves the reference through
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
 * @see com.parsleyj.vektor.core.style.Style.markerStart
 */
@ConsistentCopyVisibility
data class SvgMarker internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    override val children: ImmutableList<SvgNode>,
    val refX: Length = Length(0f, LengthUnit.USER),
    val refY: Length = Length(0f, LengthUnit.USER),
    val markerWidth: Length = Length(3f, LengthUnit.USER),
    val markerHeight: Length = Length(3f, LengthUnit.USER),
    val markerUnits: MarkerUnits = MarkerUnits.STROKE_WIDTH,
    val orient: MarkerOrient = MarkerOrient.Angle(0f),
    val viewBox: Rect? = null,
    val preserveAspectRatio: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The `refX` attribute — the marker-content x aligned onto the vertex. */
        val RefX: Attribute<SvgMarker, Length> =
            attribute(
                get = { it.refX },
                set = { node, value -> node.copy(refX = value) },
            )

        /** The `refY` attribute — the marker-content y aligned onto the vertex. */
        val RefY: Attribute<SvgMarker, Length> =
            attribute(
                get = { it.refY },
                set = { node, value -> node.copy(refY = value) },
            )

        /** The `markerWidth` attribute — the viewport box width. */
        val MarkerWidth: Attribute<SvgMarker, Length> =
            attribute(
                get = { it.markerWidth },
                set = { node, value -> node.copy(markerWidth = value) },
            )

        /** The `markerHeight` attribute — the viewport box height. */
        val MarkerHeight: Attribute<SvgMarker, Length> =
            attribute(
                get = { it.markerHeight },
                set = { node, value -> node.copy(markerHeight = value) },
            )

        /** The `markerUnits` attribute. Default: [MarkerUnits.STROKE_WIDTH]. */
        val Units: Attribute<SvgMarker, MarkerUnits> =
            attribute(
                get = { it.markerUnits },
                set = { node, value -> node.copy(markerUnits = value) },
            )

        /** The `orient` attribute. Default: [MarkerOrient.Angle] of `0f`. */
        val Orient: Attribute<SvgMarker, MarkerOrient> =
            attribute(
                get = { it.orient },
                set = { node, value -> node.copy(orient = value) },
            )

        /** The `viewBox` attribute — `null` means "no viewBox declared". */
        val ViewBox: Attribute<SvgMarker, Rect?> =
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
 * ([Style.filter]); the projection resolves the reference through
 * [SvgDocument.getElementById] and attaches a [RenderEffectSpec] to the
 * referencing element's [Renderable.Container].
 *
 * Modeled as a leaf-ish [SvgNode] (NOT an [SvgContainer]): its children
 * are TYPED [FilterPrimitive] values, not general [SvgNode]s, so it does
 * not participate in the container children machinery (`withChildren`,
 * `asContainerOrNull`, `walk` recursion). It is also NOT [SvgStylable] —
 * a `<filter>` carries no rendered style.
 *
 * Issue #70 scope: only `feGaussianBlur`, the `feDropShadow` shorthand,
 * (issue #197) `feColorMatrix`, (issue #198) `feComponentTransfer`,
 * (issue #199) `feOffset`, (issue #202) `feFlood`, (issue #203) `feMorphology`,
 * and (issue #204) `feConvolveMatrix` are modeled; every other `fe*` primitive
 * is silently dropped at parse time (an Info [SvgIssue]) and never becomes a
 * [FilterPrimitive] here.
 *
 * **Filter-region attributes ignored:** the SVG `x`, `y`, `width`,
 * `height`, `filterUnits`, and `primitiveUnits` attributes on `<filter>`
 * are not parsed and have no effect. The rendered spread is approximated
 * from the [primitives] alone — see [RenderEffectSpec] for the exact
 * approximation.
 *
 * The primary constructor is `internal`; mint via [Build.filter].
 */
@ConsistentCopyVisibility
data class SvgFilter internal constructor(
    override val nodeId: NodeId,
    override val id: String?,
    val primitives: ImmutableList<FilterPrimitive>,
    override val transform: Affine = Affine.identity(),
    /** Filter-region `x` ([Length]); `null` = the −10% default (issue #196 F3). */
    val x: Length? = null,
    /** Filter-region `y`; `null` = the −10% default. */
    val y: Length? = null,
    /** Filter-region `width`; `null` = the 120% default. */
    val width: Length? = null,
    /** Filter-region `height`; `null` = the 120% default. */
    val height: Length? = null,
    /** Unit space of the region lengths; OBJECT_BOUNDING_BOX lacuna (SVG §15.7.2). */
    val filterUnits: FilterUnits = FilterUnits.OBJECT_BOUNDING_BOX,
    /** Unit space of primitive lengths/subregions; USER_SPACE_ON_USE lacuna (§15.7.4). */
    val primitiveUnits: FilterUnits = FilterUnits.USER_SPACE_ON_USE,
    /**
     * `color-interpolation-filters` (issue #196 F5): `true` = the linearRGB
     * SVG default working space; `false` = authored `sRGB`. Read on the
     * `<filter>` element; per-primitive overrides are a documented
     * limitation (ADR-0018).
     */
    val colorInterpolationLinear: Boolean = true,
) : SvgNode {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The primitive list — replaced whole by the asset pass (raster `feImage`, issue #214). */
        val Primitives: Attribute<SvgFilter, ImmutableList<FilterPrimitive>> =
            attribute(
                get = { it.primitives },
                set = { node, value -> node.copy(primitives = value) },
            )
    }
}

/**
 * The `filterUnits` / `primitiveUnits` keyword of a `<filter>` (SVG §15.7.2/§15.7.4):
 * whether region and primitive lengths resolve in user space or as fractions of
 * the filtered element's bounding box.
 */
enum class FilterUnits {
    /** Lengths are user-space coordinates (`%` against the viewport). */
    USER_SPACE_ON_USE,

    /** Lengths are fractions of the filtered element's bounding box. */
    OBJECT_BOUNDING_BOX,
}

/**
 * The optional per-primitive subregion (`x`/`y`/`width`/`height` on an `fe*`
 * element, SVG §15.7.5): the rect the primitive's result is clipped to.
 * Components are independent — an unset component falls back to the
 * corresponding filter-region edge at resolution time.
 */
data class FilterSubregion(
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
 * One supported `<filter>` primitive in the issue #70 subset.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`). Only the
 * members the subset supports exist; all other `fe*` elements are
 * dropped at parse time (an Info [SvgIssue]) and never become a
 * [FilterPrimitive].
 */
sealed interface FilterPrimitive {
    /**
     * The primitive's `in` attribute verbatim (issue #196): the name of the
     * input this primitive consumes — a well-known keyword (`SourceGraphic`,
     * `SourceAlpha`, `BackgroundImage`, `BackgroundAlpha`, `FillPaint`,
     * `StrokePaint`) or the `result` name of an EARLIER primitive in the same
     * filter. `null` = unset, which per Filter Effects §9.4 defaults to the
     * previous primitive's output (or `SourceGraphic` for the first
     * primitive). Name→node resolution happens at projection time in
     * `FilterProjection`; the model carries the raw string.
     */
    val input: String?

    /**
     * The primitive's `result` attribute verbatim (issue #196): the name under
     * which this primitive's output can be referenced by a LATER primitive's
     * `in`/`in2`. `null` = unnamed (only implicitly consumable as "previous
     * output"). Scoping is last-definition-wins, resolved at projection time.
     */
    val result: String?

    /**
     * The primitive's authored subregion (`x`/`y`/`width`/`height`, SVG
     * §15.7.5), or `null` when none of the four attributes are present.
     * Resolved against `primitiveUnits` at projection time (issue #215/#235,
     * the F3 region wave); unset components fall back to the filter region.
     */
    val subregion: FilterSubregion?

    /**
     * `feGaussianBlur`: a symmetric Gaussian blur with standard deviation
     * [stdDeviation] in user units (the SVG σ).
     *
     * **Gotcha:** the optional second (y-axis) σ value in `stdDeviation`
     * is ignored — x and y always use the same value in this subset.
     */
    data class GaussianBlur(
        /** Gaussian σ in user units — the blur radius as defined by SVG. */
        val stdDeviation: Float,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feDropShadow` shorthand: a blurred, offset, flood-coloured copy
     * rendered behind the source graphic.
     *
     * [dx]/[dy] is the shadow offset in user units. [stdDeviation] is the
     * blur σ (same unit, same single-axis simplification as [GaussianBlur]).
     * [floodColor] is the resolved shadow colour; [floodOpacity] is the
     * `flood-opacity` alpha multiplier (0..1). The projection pre-multiplies
     * [floodOpacity] into the colour before storing it in
     * [RenderEffectSpec.DropShadow.color], so renderers receive a single
     * pre-multiplied [Color.Resolved] and need not apply [floodOpacity]
     * separately.
     */
    data class DropShadow(
        /** Shadow X offset in user units. */
        val dx: Float,
        /** Shadow Y offset in user units. */
        val dy: Float,
        /** Blur σ in user units — see [GaussianBlur.stdDeviation]. */
        val stdDeviation: Float,
        /** Resolved shadow colour (before opacity multiplication). */
        val floodColor: Color.Resolved,
        /** Shadow alpha multiplier (`flood-opacity`), 0..1. */
        val floodOpacity: Float,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feFlood` (issue #202): fills the SVG default filter region with a single
     * constant colour and REPLACES the source graphic — no source input is consumed.
     *
     * This is the FIRST GENERATOR primitive in this subset. Unlike every other
     * modeled primitive (which transforms the source — a blur, colour op, offset,
     * morphology, or convolution), `feFlood` produces its output independently;
     * the source graphic is ignored and not drawn.
     *
     * [floodColor] is the resolved fill colour; [floodOpacity] is the
     * `flood-opacity` alpha multiplier (0..1), stored SEPARATELY from [floodColor]
     * as authored. The projection pre-multiplies [floodOpacity] into the colour's
     * alpha before populating [com.parsleyj.vektor.core.projection.RenderEffectSpec.Flood.color],
     * so renderers receive a single pre-multiplied [Color.Resolved] and need not
     * apply [floodOpacity] again.
     *
     * The filter region flooded is the SVG default (bbox −10%/+10%), computed at
     * projection time in `outsetBounds`. The region is a plain FILL with no Skia
     * `ImageFilter` involved — the render seam paints the bounds directly and
     * returns, never calling [drawChildren].
     *
     * **Gotcha:** `flood-color="currentColor"` and `flood-color="inherit"` are
     * unsupported at filter-primitive scope — both resolve to opaque black.
     * Mirrors [DropShadow].
     *
     * **Gotcha:** explicit filter-primitive subregion attributes (`x`, `y`,
     * `width`, `height` on the `<feFlood>` element) are NOT currently honored —
     * feFlood always fills the default filter region.
     */
    data class Flood(
        /** Resolved flood colour (before opacity multiplication). */
        val floodColor: Color.Resolved,
        /** Flood alpha multiplier (`flood-opacity`), 0..1. */
        val floodOpacity: Float,
        override val subregion: FilterSubregion? = null,
        /** Carried for uniformity; a GENERATOR ignores its input per §15.14. */
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feColorMatrix`: a per-pixel colour transform that adjusts colour
     * channels according to [type].
     *
     * The model stores author intent — the four `type` variants
     * (`matrix`, `saturate`, `hueRotate`, `luminanceToAlpha`) as a
     * [ColorMatrixType] sum — and the projection lowers each to the
     * single expanded 20-float RGBA matrix in [RenderEffectSpec.ColorMatrix].
     * This two-stage design lets FLT-8 (CSS filter-functions, issue #206)
     * lower directly to [ColorMatrixType] without re-parsing SVG attributes,
     * and it means renderers never need to inspect `type`.
     *
     * **Gotcha:** an unknown or absent `type` keyword at parse time falls
     * back to `matrix` (the SVG spec lacuna value — §15.10); a malformed or
     * non-20-element `values` attribute further degrades to the identity
     * matrix. Both are silent (no issue emitted).
     */
    data class ColorMatrix(
        /** The `type`-selected colour transform (see [ColorMatrixType]). */
        val type: ColorMatrixType,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feComponentTransfer`: a per-pixel, per-channel transfer that remaps
     * each of the R, G, B, A channels independently through its own
     * [TransferFunction] (the child `feFuncR`/`feFuncG`/`feFuncB`/`feFuncA`
     * elements).
     *
     * The model stores author intent — one [TransferFunction] per channel —
     * and the projection lowers each function to a 256-entry 0..255 LUT in
     * [RenderEffectSpec.ComponentTransfer] (see `lutFor` in
     * `FilterProjection.kt`); renderers apply the four LUTs verbatim and need
     * not inspect the [TransferFunction] sum.
     *
     * **Gotcha:** a channel whose `feFunc*` child is absent (or whose `type`
     * is missing/unknown) defaults to [TransferFunction.Identity] — the
     * channel passes through unchanged. This differs from [ColorMatrix], whose
     * unknown/absent `type` falls back to the SVG spec §15.10 lacuna value
     * (`matrix`); for `feFunc*` the SVG spec §15.11 lacuna IS `identity`, so
     * the two primitives degrade differently on a missing `type`.
     */
    data class ComponentTransfer(
        /** Transfer function for the red channel (`feFuncR`). */
        val r: TransferFunction,
        /** Transfer function for the green channel (`feFuncG`). */
        val g: TransferFunction,
        /** Transfer function for the blue channel (`feFuncB`). */
        val b: TransferFunction,
        /** Transfer function for the alpha channel (`feFuncA`). */
        val a: TransferFunction,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feOffset` (issue #199): translate the source graphic by ([dx], [dy])
     * user units, displacing it within the filter region.
     *
     * Unlike [ColorMatrix] and [ComponentTransfer] (per-pixel colour ops that
     * leave geometry in place), an offset is the first GEOMETRIC primitive in
     * this subset — the source content moves outside its original bounds, so the
     * projection must outset [com.parsleyj.vektor.core.projection.Renderable.Container.bounds]
     * accordingly. See [com.parsleyj.vektor.core.projection.RenderEffectSpec.Offset]
     * for the renderer-facing contract and the outset rule.
     *
     * Both [dx] and [dy] default to `0` (SVG §15.25 lacuna) when absent or
     * unparseable.
     *
     * **Gotcha:** [dx] and [dy] are user-coordinate units. Percentage values and
     * `primitiveUnits=objectBoundingBox` scaling are NOT currently applied — the
     * parser treats `%` as unparseable (→ 0) and the `primitiveUnits` attribute
     * is silently ignored. Content authored in fractional OBB units will render
     * with the wrong offset until this gap is closed.
     */
    data class Offset(
        /** X offset in user units. */
        val dx: Float,
        /** Y offset in user units. */
        val dy: Float,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feMorphology` (issue #203): applies a per-channel min (`erode`) or max
     * (`dilate`) over a rectangular kernel of half-extent ([radiusX], [radiusY])
     * user units, thinning or fattening the source graphic.
     *
     * Unlike [ColorMatrix] and [ComponentTransfer] (per-pixel colour ops that
     * leave geometry in place), `dilate` is a GEOMETRIC primitive — it grows
     * content beyond its original bounds, so the projection must outset
     * [com.parsleyj.vektor.core.projection.Renderable.Container.bounds]
     * accordingly; `erode` shrinks inward and needs no outset. See
     * [com.parsleyj.vektor.core.projection.RenderEffectSpec.Morphology] for the
     * renderer-facing contract and the outset rule. The operation is a monotonic
     * min/max (not colour-mixing), so there is no sRGB/linearRGB colour-space gap.
     *
     * Both [radiusX] and [radiusY] default to `0` (SVG §15.21 lacuna) when
     * absent or unparseable.
     *
     * **Gotcha:** a zero or negative [radiusX] OR [radiusY] disables the effect
     * per SVG §15.21 ("a negative or zero value in either direction disables the
     * effect") — the source passes through unchanged. A radius pair such as
     * `radius="10 0"` (degenerate zero-height kernel) therefore disables the
     * filter entirely, even though the other axis is non-zero.
     *
     * **Gotcha:** [radiusX]/[radiusY] are user-coordinate units; the
     * `primitiveUnits=objectBoundingBox` scaling is NOT currently applied.
     *
     * **Gotcha:** an absent or unknown `operator` keyword falls back to
     * `erode` (SVG §15.21 lacuna).
     */
    data class Morphology(
        /** Erode vs. dilate (the SVG `operator` keyword). */
        val operator: MorphologyOperator,
        /** Kernel half-extent on the X axis, in user units. */
        val radiusX: Float,
        /** Kernel half-extent on the Y axis, in user units. */
        val radiusY: Float,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feConvolveMatrix` (issue #204): a spatial convolution that replaces each
     * output pixel with `Σ kernel[i] · source[neighbourhood[i]] / divisor + bias`
     * over the [orderX] × [orderY] kernel, anchored at ([targetX], [targetY]).
     *
     * Like [Morphology] — and unlike [ColorMatrix]/[ComponentTransfer] (per-pixel
     * colour ops that leave geometry in place) — this is a GEOMETRIC primitive:
     * the kernel samples beyond the source bounds, so the projection outsets
     * [com.parsleyj.vektor.core.projection.Renderable.Container.bounds] by the
     * kernel extent. See [com.parsleyj.vektor.core.projection.RenderEffectSpec.ConvolveMatrix]
     * for the renderer-facing contract and the outset rule.
     *
     * Because the kernel can mix channel values arbitrarily, the sRGB-vs-linearRGB
     * colour-space gap applies — see [com.parsleyj.vektor.core.projection.RenderEffectSpec]
     * Known limitations (the same category as [ColorMatrix]).
     *
     * [inError] flags an in-error primitive per SVG §15.18 (e.g. `order ≤ 0`,
     * `kernelMatrix` length ≠ `orderX × orderY`, explicit `divisor=0`, or
     * `targetX`/`targetY` out of range). An in-error primitive suppresses the
     * element entirely — it renders as TRANSPARENT (RGBA 0,0,0,0).
     *
     * **Gotcha:** in-error → transparent BLACK is DISTINCT from
     * [Blur]/[Morphology]'s "disable = pass through the source unchanged".
     * An in-error `feConvolveMatrix` does NOT pass through the source; the
     * whole element vanishes.
     *
     * **Gotcha:** [divisor] defaults to the kernel sum when absent, or 1 when
     * the sum is zero. [targetX]/[targetY] default to `floor(order / 2)` (integer
     * division). Absent/unrecognised `edgeMode` → [ConvolveEdgeMode.Duplicate]
     * (§15.18 lacuna).
     *
     * **Gotcha:** `kernelUnitLength` and `primitiveUnits=objectBoundingBox` scaling
     * are NOT currently applied — a documented gap.
     */
    data class ConvolveMatrix(
        /** Kernel width in cells (`order` X component). */
        val orderX: Int,
        /** Kernel height in cells (`order` Y component). */
        val orderY: Int,
        /** The `orderX × orderY` kernel coefficients, row-major (`kernelMatrix`). */
        val kernel: ImmutableList<Float>,
        /**
         * The kernel normalisation divisor (`divisor` attribute).
         * Absent → kernel sum (or 1 when sum is zero). Explicit 0 → [inError].
         */
        val divisor: Float,
        /** The additive `bias` applied post-normalisation. */
        val bias: Float,
        /**
         * Kernel anchor X in cells (`targetX`).
         * Absent → `floor(orderX / 2)`. Out of `[0, orderX-1]` → [inError].
         */
        val targetX: Int,
        /**
         * Kernel anchor Y in cells (`targetY`).
         * Absent → `floor(orderY / 2)`. Out of `[0, orderY-1]` → [inError].
         */
        val targetY: Int,
        /** Edge handling for samples outside the source image (`edgeMode`). */
        val edgeMode: ConvolveEdgeMode,
        /**
         * When `true`, the alpha channel is left unconvolved (`preserveAlpha`);
         * only RGB channels receive the kernel.
         */
        val preserveAlpha: Boolean,
        /**
         * `true` when the primitive is in-error per SVG §15.18; the element
         * renders as transparent (RGBA 0,0,0,0). Distinct from the pass-through
         * disable used by [Blur] / [Morphology].
         */
        val inError: Boolean,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feBlend` (issue #207): blend the [input] image over the [input2]
     * backdrop with a CSS blend [mode] — the legacy SVG 1.1 set
     * (normal/multiply/screen/darken/lighten) plus the full CSS
     * Compositing-and-Blending set (Filter Effects L1 §9.7). The
     * two-input primitive requires the #196 graph.
     *
     * **Gotcha:** an absent or unrecognised `mode` keyword falls back to
     * `normal` (§15.12 lacuna). The mode enum is the shared
     * [com.parsleyj.vektor.core.style.BlendMode] (same keyword set as
     * `mix-blend-mode`, ADR-0009).
     */
    data class Blend(
        /** The blend operator (`mode`); [com.parsleyj.vektor.core.style.BlendMode.Normal] lacuna. */
        val mode: com.parsleyj.vektor.core.style.BlendMode,
        /** The backdrop input (`in2` attribute verbatim; same resolution rules as [input]). */
        val input2: String? = null,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feComposite` (issue #208): combine [input] with [input2] via a
     * Porter-Duff [operator], or — for [CompositeOperator.Arithmetic] — the
     * per-channel formula `k1·i1·i2 + k2·i1 + k3·i2 + k4` on premultiplied
     * values, clamped to [0, 1] (SVG §15.13). Two-input; requires #196.
     */
    data class Composite(
        /** The compositing operator; [CompositeOperator.Over] lacuna. */
        val operator: CompositeOperator,
        /** Arithmetic coefficient k1 (ignored for Porter-Duff operators). */
        val k1: Float = 0f,
        /** Arithmetic coefficient k2. */
        val k2: Float = 0f,
        /** Arithmetic coefficient k3. */
        val k3: Float = 0f,
        /** Arithmetic coefficient k4. */
        val k4: Float = 0f,
        /** The second input (`in2` attribute verbatim). */
        val input2: String? = null,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feMerge` (issue #209): stack N inputs — one per `feMergeNode` child —
     * compositing each `over` the previous in document order (the FIRST node
     * is the bottom layer, SVG §15.20). The canonical N-input graph consumer;
     * requires #196.
     *
     * [nodeInputs] carries each `feMergeNode`'s `in` attribute verbatim, in
     * document order; a `null` entry follows the standard unset-`in`
     * resolution rules of the enclosing merge primitive.
     */
    data class Merge(
        /** Each `feMergeNode`'s `in` reference, bottom-to-top document order. */
        val nodeInputs: ImmutableList<String?>,
        override val subregion: FilterSubregion? = null,
        /** Carried for uniformity; `feMerge` itself has no `in` attribute effect. */
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feDisplacementMap` (issue #211): displace each pixel of [input] by an
     * offset read from [input2]'s colour channels —
     * `P'(x,y) = P(x + scale·(XC(x,y) − 0.5), y + scale·(YC(x,y) − 0.5))`
     * where XC/YC are the [xChannelSelector]/[yChannelSelector] channels of
     * the displacement map (SVG §15.15). Two-input; requires #196.
     *
     * **Gotcha:** the channel-selector lacuna is [DisplacementChannel.A]
     * (alpha), and the `scale` lacuna is `0` (identity displacement).
     */
    data class DisplacementMap(
        /** Displacement magnitude in user units (`scale`); 0 = identity. */
        val scale: Float,
        /** Channel of [input2] driving the X offset; [DisplacementChannel.A] lacuna. */
        val xChannelSelector: DisplacementChannel,
        /** Channel of [input2] driving the Y offset; [DisplacementChannel.A] lacuna. */
        val yChannelSelector: DisplacementChannel,
        /** The displacement-map input (`in2` attribute verbatim). */
        val input2: String? = null,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feTile` (issue #215): fill this primitive's subregion by tiling the
     * INPUT's primitive subregion (SVG §15.16). The one primitive whose
     * correctness depends entirely on subregion support (the F3 region wave):
     * the source tile is the input node's resolved subregion, the destination
     * is this node's own resolved subregion (each falling back to the filter
     * region when unset).
     */
    data class Tile(
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feDiffuseLighting` (issue #212): light [input]'s alpha channel as a
     * bump map with the Phong diffuse term `kd · N·L · lightColor`
     * (SVG §15.14). Carries exactly one [light] source child; a missing or
     * unrecognised light source disables the primitive (renders nothing —
     * matching resvg).
     */
    data class DiffuseLighting(
        /** Bump-map height scale (`surfaceScale`, lacuna 1). */
        val surfaceScale: Float,
        /** Diffuse reflection constant kd (`diffuseConstant`, lacuna 1). */
        val diffuseConstant: Float,
        /** Resolved `lighting-color` (lacuna white). */
        val lightingColor: Color.Resolved,
        /** The single light-source child; `null` = none parsed (disabled). */
        val light: LightSource?,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feSpecularLighting` (issue #212): the Phong specular term
     * `ks · (N·H)^specularExponent · lightColor` over [input]'s alpha bump
     * map (SVG §15.25). Same light-source rules as [DiffuseLighting].
     */
    data class SpecularLighting(
        /** Bump-map height scale (`surfaceScale`, lacuna 1). */
        val surfaceScale: Float,
        /** Specular reflection constant ks (`specularConstant`, lacuna 1). */
        val specularConstant: Float,
        /** Phong shininess exponent (`specularExponent`, lacuna 1, clamped 1..128). */
        val specularExponent: Float,
        /** Resolved `lighting-color` (lacuna white). */
        val lightingColor: Color.Resolved,
        /** The single light-source child; `null` = none parsed (disabled). */
        val light: LightSource?,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feTurbulence` (issue #213): a Perlin turbulence / fractal-noise
     * GENERATOR filling the primitive's subregion (SVG §15.24). Like
     * [Flood], it consumes no input.
     */
    data class Turbulence(
        /** X base frequency (`baseFrequency` first value, lacuna 0). */
        val baseFrequencyX: Float,
        /** Y base frequency (second value; mirrors X when single-valued). */
        val baseFrequencyY: Float,
        /** Octave count (`numOctaves`, lacuna 1). */
        val numOctaves: Int,
        /** Noise seed (`seed`, lacuna 0). */
        val seed: Float,
        /** `stitchTiles="stitch"` — tile-seam stitching. */
        val stitchTiles: Boolean,
        /** `type="fractalNoise"` vs the `turbulence` lacuna. */
        val fractalNoise: Boolean,
        /** Carried for uniformity; a GENERATOR ignores its input. */
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive

    /**
     * `feImage` (issue #214): a GENERATOR that draws an external raster
     * (`href` to a decodable image) or a document fragment (`href="#id"`)
     * into the primitive's subregion (SVG §15.17).
     *
     * [href] is carried verbatim; resolution happens downstream — raster
     * hrefs load through the same [com.parsleyj.vektor.core.ImageRef]
     * pipeline as `<image>` (the [image] slot is populated by the asset
     * pass), fragment hrefs re-enter projection with a recursion guard.
     */
    data class Image(
        /** The `href`/`xlink:href` attribute verbatim. */
        val href: String,
        /** The `preserveAspectRatio` fit policy for raster hrefs. */
        val preserveAspectRatio: PreserveAspectRatio,
        /** Decoded raster bytes reference; [com.parsleyj.vektor.core.ImageRef.Unresolved] until the asset pass runs. */
        val image: com.parsleyj.vektor.core.ImageRef,
        override val subregion: FilterSubregion? = null,
        /** Carried for uniformity; a GENERATOR ignores its input. */
        override val input: String? = null,
        override val result: String? = null,
    ) : FilterPrimitive
}

/**
 * The light source of a lighting primitive (issue #212): exactly one of
 * `feDistantLight` / `fePointLight` / `feSpotLight` (SVG §15.8.2).
 */
sealed interface LightSource {
    /** `feDistantLight`: parallel light from ([azimuth], [elevation]) degrees. */
    data class Distant(
        /** Direction angle in the XY plane, degrees clockwise from +x. */
        val azimuth: Float,
        /** Direction angle from the XY plane towards +z, degrees. */
        val elevation: Float,
    ) : LightSource

    /** `fePointLight`: an omnidirectional light at ([x], [y], [z]) user units. */
    data class Point(
        /** Light X position in user units. */
        val x: Float,
        /** Light Y position in user units. */
        val y: Float,
        /** Light Z position in user units (towards the viewer). */
        val z: Float,
    ) : LightSource

    /** `feSpotLight`: a cone light at ([x], [y], [z]) aimed at the pointsAt target. */
    data class Spot(
        /** Light X position in user units. */
        val x: Float,
        /** Light Y position in user units. */
        val y: Float,
        /** Light Z position in user units. */
        val z: Float,
        /** Cone target X (`pointsAtX`, lacuna 0). */
        val pointsAtX: Float,
        /** Cone target Y (`pointsAtY`, lacuna 0). */
        val pointsAtY: Float,
        /** Cone target Z (`pointsAtZ`, lacuna 0). */
        val pointsAtZ: Float,
        /** Cone falloff exponent (`specularExponent`, lacuna 1). */
        val specularExponent: Float,
        /** Hard cone cutoff angle in degrees; `null` = no cutoff (90° effective). */
        val limitingConeAngle: Float?,
    ) : LightSource
}

/**
 * The `operator` keyword of an `feComposite` primitive (SVG §15.13): the five
 * Porter-Duff operators plus `arithmetic`.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`).
 *
 * **Gotcha:** the §15.13 lacuna for an absent or unrecognised `operator` is
 * [Over].
 */
sealed interface CompositeOperator {
    /** `operator="over"` (the lacuna): source over destination. */
    data object Over : CompositeOperator

    /** `operator="in"`: source where the destination has coverage. */
    data object In : CompositeOperator

    /** `operator="out"`: source where the destination has NO coverage. */
    data object Out : CompositeOperator

    /** `operator="atop"`: source atop the destination's coverage. */
    data object Atop : CompositeOperator

    /** `operator="xor"`: coverage where exactly one input covers. */
    data object Xor : CompositeOperator

    /** `operator="arithmetic"`: `k1·i1·i2 + k2·i1 + k3·i2 + k4` per channel. */
    data object Arithmetic : CompositeOperator
}

/**
 * The `xChannelSelector`/`yChannelSelector` keyword of an `feDisplacementMap`
 * primitive (SVG §15.15): which channel of the displacement map drives an
 * axis offset.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`).
 *
 * **Gotcha:** the §15.15 lacuna is [A] (alpha), not [R].
 */
sealed interface DisplacementChannel {
    /** The red channel. */
    data object R : DisplacementChannel

    /** The green channel. */
    data object G : DisplacementChannel

    /** The blue channel. */
    data object B : DisplacementChannel

    /** The alpha channel (also the §15.15 lacuna). */
    data object A : DisplacementChannel
}

/**
 * The `operator` keyword of an `feMorphology` primitive (SVG §15.21): selects
 * whether each pixel's output is the per-channel MIN (`erode`, shrinks/thins)
 * or per-channel MAX (`dilate`, grows/fattens) over the kernel neighbourhood.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`); a new keyword
 * addition breaks every branch site at compile time.
 *
 * **Gotcha:** the SVG §15.21 lacuna for an absent or unrecognised `operator`
 * attribute is `erode` (not `dilate`).
 */
sealed interface MorphologyOperator {
    /**
     * `operator="erode"` (also the §15.21 lacuna): the per-channel MIN over
     * the kernel — shrinks/thins the source graphic.
     */
    data object Erode : MorphologyOperator

    /**
     * `operator="dilate"`: the per-channel MAX over the kernel — grows/fattens
     * the source graphic and expands its bounds.
     */
    data object Dilate : MorphologyOperator
}

/**
 * The `edgeMode` keyword of an `feConvolveMatrix` primitive (SVG §15.18): selects
 * how the convolution handles samples that fall outside the source image boundary.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`); a new keyword
 * addition breaks every branch site at compile time.
 *
 * **Gotcha:** the §15.18 lacuna for an absent or unrecognised `edgeMode` attribute
 * is [Duplicate] (not [None]).
 */
sealed interface ConvolveEdgeMode {
    /**
     * `edgeMode="duplicate"` (also the §15.18 lacuna): out-of-bounds samples
     * clamp to the nearest source-image edge pixel.
     */
    data object Duplicate : ConvolveEdgeMode

    /**
     * `edgeMode="wrap"`: out-of-bounds samples tile (wrap) to the opposite edge.
     */
    data object Wrap : ConvolveEdgeMode

    /**
     * `edgeMode="none"`: out-of-bounds samples are treated as transparent black
     * (RGBA 0,0,0,0).
     */
    data object None : ConvolveEdgeMode
}

/**
 * The authored per-channel transfer intent of an `feComponentTransfer`
 * primitive, mirroring the SVG `feFunc*` `type` keyword values
 * (§15.11). One [TransferFunction] applies to a single colour channel.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`). The
 * projection lowers every variant to a 256-entry 0..255 lookup table
 * carried by [RenderEffectSpec.ComponentTransfer] (see `lutFor` in
 * `FilterProjection.kt`); the model layer stays Compose-free and
 * value-comparable.
 *
 * **Gotcha:** an absent `feFunc*` child or a missing/unknown `type`
 * keyword degrades to [Identity] (the channel passes through unchanged);
 * a malformed `tableValues` likewise degrades to [Identity].
 */
sealed interface TransferFunction {
    /**
     * `type="identity"` (also the lacuna / absent-child default): the
     * channel passes through unchanged — output equals input.
     */
    data object Identity : TransferFunction

    /**
     * `type="table"`: piecewise-linear interpolation across the
     * [values] table (SVG §15.11). With n table entries the input
     * `[0,1]` domain is split into `n-1` equal segments and the output is
     * linearly interpolated between adjacent entries; a single-entry table
     * is the constant function.
     *
     * `ImmutableList<Float>` (not `FloatArray`) gives structural
     * `equals`/`hashCode`, keeping the owning [FilterPrimitive.ComponentTransfer]
     * value-comparable.
     */
    data class Table(
        /** The `tableValues` interpolation knots, in author order (each 0..1). */
        val values: ImmutableList<Float>,
    ) : TransferFunction

    /**
     * `type="discrete"`: a step function across the [values] table (SVG
     * §15.11). With n table entries the input `[0,1]` domain is split into
     * `n` equal bins and the output is the table entry for the bin
     * containing the input (no interpolation).
     */
    data class Discrete(
        /** The `tableValues` step levels, in author order (each 0..1). */
        val values: ImmutableList<Float>,
    ) : TransferFunction

    /**
     * `type="linear"`: an affine remap `output = slope·input + intercept`
     * (SVG §15.11). Defaults are `slope=1`, `intercept=0` (the identity).
     */
    data class Linear(
        /** The `slope` coefficient (default 1). */
        val slope: Float,
        /** The `intercept` bias (default 0). */
        val intercept: Float,
    ) : TransferFunction

    /**
     * `type="gamma"`: a gamma remap `output = amplitude·input^exponent + offset`
     * (SVG §15.11). Defaults are `amplitude=1`, `exponent=1`, `offset=0`
     * (the identity).
     */
    data class Gamma(
        /** The `amplitude` coefficient (default 1). */
        val amplitude: Float,
        /** The `exponent` power (default 1). */
        val exponent: Float,
        /** The `offset` bias (default 0). */
        val offset: Float,
    ) : TransferFunction
}

/**
 * The authored colour-transform intent of an `feColorMatrix` primitive,
 * mirroring the four SVG `type` keyword values.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`). The
 * projection lowers every variant to the single expanded 20-float RGBA
 * matrix carried by [RenderEffectSpec.ColorMatrix] (see `colorMatrixFor`
 * in `FilterProjection.kt`); the model layer stays Compose-free and
 * re-usable (FLT-8/issue #206 lowers CSS filter-functions to these same
 * variants without touching SVG attribute parsing).
 *
 * **Gotcha:** `saturate` and `hueRotate` operate on sRGB channel values,
 * not the SVG-default linearRGB `color-interpolation-filters`. Colours
 * near channel-mixing boundaries will differ from a spec-compliant or
 * resvg reference (a known limitation; see [com.parsleyj.vektor.core.projection.RenderEffectSpec]
 * limitations note).
 */
sealed interface ColorMatrixType {
    /**
     * `type="matrix"`: an explicit 5×4 RGBA colour matrix supplied by the
     * author, passed through to [RenderEffectSpec.ColorMatrix.matrix] without
     * further expansion.
     *
     * [values] holds exactly 20 coefficients in row-major order: four rows
     * (R, G, B, A output), each with five elements (R, G, B, A input
     * weight, bias). `ImmutableList<Float>` (not `FloatArray`) gives
     * structural `equals`/`hashCode`, keeping [SvgFilter.primitives]
     * value-comparable.
     *
     * **Gotcha:** [values] MUST have exactly 20 elements; the parser
     * substitutes the identity matrix when the author supplies fewer or
     * more values, or when any token is non-numeric. Renderers receive the
     * already-validated list and may assume size == 20.
     */
    data class Matrix(
        /** The 20 RGBA matrix coefficients, row-major (R/G/B/A rows × R/G/B/A/bias cols). */
        val values: ImmutableList<Float>,
    ) : ColorMatrixType

    /**
     * `type="saturate"`: a saturation adjustment that scales colour
     * intensity around the achromatic axis.
     *
     * [s] = `0` desaturates to greyscale; [s] = `1` is the identity;
     * values outside 0..1 are permitted by the spec (>1 over-saturates,
     * <0 inverts hue). The projection expands [s] to the 20-float SVG
     * spec §15.10 saturate matrix.
     */
    data class Saturate(
        /** Saturation factor; `0` = greyscale, `1` = identity. */
        val s: Float,
    ) : ColorMatrixType

    /**
     * `type="hueRotate"`: a hue rotation by [degrees] around the colour
     * wheel, leaving luminance approximately unchanged.
     *
     * The projection expands [degrees] to the 20-float SVG spec §15.10
     * hueRotate matrix using the pre-computed coefficient tables
     * (`hueRotateC0/C1/C2` in `FilterProjection.kt`). Any real-valued
     * [degrees] is valid; 360° returns a matrix numerically close to
     * identity (floating-point rounding may introduce tiny deviations).
     */
    data class HueRotate(
        /** Hue rotation angle in degrees; any real value accepted. */
        val degrees: Float,
    ) : ColorMatrixType

    /**
     * `type="luminanceToAlpha"`: converts the source to a luminance mask —
     * the output alpha channel is the perceived luminance of the input colour,
     * and the RGB channels are zeroed.
     *
     * The projection maps this to the fixed 20-float matrix whose A row is
     * `[0.2125, 0.7154, 0.0721, 0, 0]` (ITU-R BT.709 luma weights as
     * specified in SVG §15.10). The `values` attribute is ignored by the
     * SVG spec and is not parsed.
     */
    data object LuminanceToAlpha : ColorMatrixType
}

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
data class SvgCircle internal constructor(
    override val nodeId: NodeId,
    val cx: Float,
    val cy: Float,
    val r: Float,
    override val style: Style = Style(),
    override val transform: Affine = Affine.identity(),
    override val id: String? = null,
) : SvgGraphic {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** Center X (`cx`). */
        val Cx: Attribute<SvgCircle, Float> =
            attribute(
                get = { it.cx },
                set = { node, value -> node.copy(cx = value) },
            )

        /** Center Y (`cy`). */
        val Cy: Attribute<SvgCircle, Float> =
            attribute(
                get = { it.cy },
                set = { node, value -> node.copy(cy = value) },
            )

        /** Radius (`r`). */
        val R: Attribute<SvgCircle, Float> =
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
data class SvgImage internal constructor(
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
) : SvgGraphic {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The image reference — [loadAssets] writes [ImageRef.Resolved] through this. */
        val Href: Attribute<SvgImage, ImageRef> =
            attribute(
                get = { it.href },
                set = { node, value -> node.copy(href = value) },
            )

        /** Viewport rect X (`x`). */
        val X: Attribute<SvgImage, Float> =
            attribute(
                get = { it.x },
                set = { node, value -> node.copy(x = value) },
            )

        /** Viewport rect Y (`y`). */
        val Y: Attribute<SvgImage, Float> =
            attribute(
                get = { it.y },
                set = { node, value -> node.copy(y = value) },
            )
    }
}

/**
 * Convenience: an empty children list as an [ImmutableList] of
 * [SvgNode]. Useful for `SvgSvg(viewBox = ..., children = emptyChildren())`
 * test fixtures.
 */
internal fun emptyChildren(): ImmutableList<SvgNode> = persistentListOf()

/**
 * Return a copy of [this] node carrying [nodeId] in place of its own —
 * the polymorphic identity rewrite the `<use>` deep-clone builds on
 * (one definition used twice must not produce colliding identities).
 * Pairs with [SvgContainer.withChildren] for whole-subtree re-minting.
 * The exhaustive `when` flags every newly-added node subtype at compile
 * time.
 */
internal fun SvgNode.withNodeId(nodeId: NodeId): SvgNode =
    when (this) {
        is SvgSvg -> copy(nodeId = nodeId)
        is SvgG -> copy(nodeId = nodeId)
        is SvgDefs -> copy(nodeId = nodeId)
        is SvgSymbol -> copy(nodeId = nodeId)
        is SvgClipPath -> copy(nodeId = nodeId)
        is SvgMask -> copy(nodeId = nodeId)
        is SvgMarker -> copy(nodeId = nodeId)
        is SvgFilter -> copy(nodeId = nodeId)
        is SvgUse -> copy(nodeId = nodeId)
        is SvgCircle -> copy(nodeId = nodeId)
        is SvgRect -> copy(nodeId = nodeId)
        is SvgEllipse -> copy(nodeId = nodeId)
        is SvgLine -> copy(nodeId = nodeId)
        is SvgPolygon -> copy(nodeId = nodeId)
        is SvgPolyline -> copy(nodeId = nodeId)
        is SvgPath -> copy(nodeId = nodeId)
        is SvgImage -> copy(nodeId = nodeId)
        is SvgText -> copy(nodeId = nodeId)
        is SvgTitle -> copy(nodeId = nodeId)
        is SvgDesc -> copy(nodeId = nodeId)
        is SvgMetadata -> copy(nodeId = nodeId)
        is SvgLinearGradient -> copy(nodeId = nodeId)
        is SvgRadialGradient -> copy(nodeId = nodeId)
        is SvgPattern -> copy(nodeId = nodeId)
        is SvgSolidColor -> copy(nodeId = nodeId)
        is SvgView -> copy(nodeId = nodeId)
    }

/**
 * Return a copy of [this] stylable node carrying [style] in place of its
 * own. The cross-cutting `style` rewriter — one member of the rewriter
 * family alongside [withNodeId], [SvgContainer.withChildren], and
 * [withTransform] — backing [Attributes.Style]'s set side. The exhaustive
 * `when` flags every newly-added stylable subtype at compile time.
 */
internal fun SvgStylable.withStyle(style: Style): SvgStylable =
    when (this) {
        is SvgSvg -> copy(style = style)
        is SvgG -> copy(style = style)
        is SvgDefs -> copy(style = style)
        is SvgSymbol -> copy(style = style)
        is SvgClipPath -> copy(style = style)
        is SvgMask -> copy(style = style)
        is SvgMarker -> copy(style = style)
        is SvgUse -> copy(style = style)
        is SvgCircle -> copy(style = style)
        is SvgRect -> copy(style = style)
        is SvgEllipse -> copy(style = style)
        is SvgLine -> copy(style = style)
        is SvgPolygon -> copy(style = style)
        is SvgPolyline -> copy(style = style)
        is SvgPath -> copy(style = style)
        is SvgImage -> copy(style = style)
        is SvgText -> copy(style = style)
    }

/**
 * Return a copy of [this] node carrying [transform] in place of its own.
 * The cross-cutting `transform` rewriter — one member of the rewriter
 * family alongside [withNodeId], [SvgContainer.withChildren], and
 * [withStyle] — backing [Attributes.Transform]'s set side. The exhaustive
 * `when` flags every newly-added node subtype at compile time — the same
 * set [withNodeId] lists, including the gradient and a11y nodes whose
 * `transform` is present but meaningless.
 */
internal fun SvgNode.withTransform(transform: Affine): SvgNode =
    when (this) {
        is SvgSvg -> copy(transform = transform)
        is SvgG -> copy(transform = transform)
        is SvgDefs -> copy(transform = transform)
        is SvgSymbol -> copy(transform = transform)
        is SvgClipPath -> copy(transform = transform)
        is SvgMask -> copy(transform = transform)
        is SvgMarker -> copy(transform = transform)
        is SvgFilter -> copy(transform = transform)
        is SvgUse -> copy(transform = transform)
        is SvgCircle -> copy(transform = transform)
        is SvgRect -> copy(transform = transform)
        is SvgEllipse -> copy(transform = transform)
        is SvgLine -> copy(transform = transform)
        is SvgPolygon -> copy(transform = transform)
        is SvgPolyline -> copy(transform = transform)
        is SvgPath -> copy(transform = transform)
        is SvgImage -> copy(transform = transform)
        is SvgText -> copy(transform = transform)
        is SvgTitle -> copy(transform = transform)
        is SvgDesc -> copy(transform = transform)
        is SvgMetadata -> copy(transform = transform)
        is SvgLinearGradient -> copy(transform = transform)
        is SvgRadialGradient -> copy(transform = transform)
        is SvgPattern -> copy(transform = transform)
        is SvgSolidColor -> copy(transform = transform)
        is SvgView -> copy(transform = transform)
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
object Attributes {
    /**
     * The presentation-attribute bundle (`style`) on any stylable node.
     *
     * Typed against [SvgStylable], so `SvgDocument.set(id, Style, …)`
     * throws when [id] resolves to a non-stylable node (a `<title>`,
     * `<desc>`, `<metadata>`, or gradient) — the same "wrong type"
     * contract every typed lens carries.
     */
    val Style: Attribute<SvgStylable, Style> =
        attribute(
            get = { it.style },
            set = { node, value -> node.withStyle(value) },
        )

    /**
     * The node-local affine (`transform`) on any node.
     *
     * Typed against [SvgNode], so it accepts every subtype — including
     * the gradient and a11y nodes (`<title>`, `<desc>`, `<metadata>`),
     * whose `transform` is present but never rendered: setting it
     * succeeds and round-trips but has no visible effect.
     */
    val Transform: Attribute<SvgNode, Affine> =
        attribute(
            get = { it.transform },
            set = { node, value -> node.withTransform(value) },
        )
}
