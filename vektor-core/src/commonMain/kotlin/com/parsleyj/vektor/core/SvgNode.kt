package com.parsleyj.vektor.core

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
         * [com.parsleyj.vektor.core.PreserveAspectRatio.DEFAULT] (`xMidYMid meet`).
         *
         * The lens name shadows the [com.parsleyj.vektor.core.PreserveAspectRatio]
         * type name within this companion; reference the type by its full qualifier
         * when both are needed in the same scope.
         */
        val PreserveAspectRatio: Attribute<SvgSvg, com.parsleyj.vektor.core.PreserveAspectRatio> =
            attribute(
                get = { it.preserveAspectRatio },
                set = { node, value -> node.copy(preserveAspectRatio = value) },
            )

        /** The presentation-attribute bundle (`style` + presentation attributes). */
        val Style: Attribute<SvgSvg, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** The node-local `transform` attribute. */
        val Transform: Attribute<SvgSvg, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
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
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The presentation-attribute bundle (`style` + presentation attributes). */
        val Style: Attribute<SvgG, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** The node-local `transform` attribute. */
        val Transform: Attribute<SvgG, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}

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
        /** The presentation-attribute bundle (`style` + presentation attributes). */
        val Style: Attribute<SvgClipPath, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** The node-local `transform` attribute. */
        val Transform: Attribute<SvgClipPath, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )

        /** The `clipPathUnits` attribute. */
        val Units: Attribute<SvgClipPath, ClipPathUnits> =
            attribute(
                get = { it.clipPathUnits },
                set = { node, value -> node.copy(clipPathUnits = value) },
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
) : SvgContainer {
    /** Typed [Attribute] lenses over this node's fields, used by the mutation API. */
    companion object {
        /** The presentation-attribute bundle (`style` + presentation attributes). */
        val Style: Attribute<SvgDefs, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** The node-local `transform` attribute. */
        val Transform: Attribute<SvgDefs, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}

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

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgUse, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgUse, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
}

/**
 * The `<symbol>` element: a DEFINITIONAL container rendered only when
 * referenced via `<use>`. On expansion, a non-null [viewBox] fits into
 * the use's declared `width`/`height` box via [viewBoxFit] with
 * [preserveAspectRatio]; the symbol establishes a viewport, so content
 * is clipped to that box unless `overflow="visible"`
 * ([overflowVisible]). The symbol's own `transform` attribute is
 * IGNORED on expansion (SVG 1.1 semantics, pinned by the resvg
 * oracle's structure/symbol/with-transform fixture).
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
    val overflowVisible: Boolean = false,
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

        /** The presentation-attribute bundle (`style` + presentation attributes). */
        val Style: Attribute<SvgSymbol, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** The node-local `transform` attribute. */
        val Transform: Attribute<SvgSymbol, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
            )
    }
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

        /** Fill paint (`fill`); `null` = unset, inherits via the cascade. */
        val Fill: Attribute<SvgCircle, Paint?> =
            attribute(
                get = { it.style.fill },
                set = { node, value -> node.copy(style = node.style.copy(fill = value)) },
            )

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgCircle, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgCircle, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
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

        /** The presentation-attribute bundle. */
        val Style: Attribute<SvgImage, Style> =
            attribute(
                get = { it.style },
                set = { node, value -> node.copy(style = value) },
            )

        /** Node-local affine (`transform`). */
        val Transform: Attribute<SvgImage, Affine> =
            attribute(
                get = { it.transform },
                set = { node, value -> node.copy(transform = value) },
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
    }
